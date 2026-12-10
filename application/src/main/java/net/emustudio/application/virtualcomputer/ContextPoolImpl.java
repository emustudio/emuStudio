/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import net.emustudio.emulib.application.AmbiguousContextException;
import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongFunction;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class ContextPoolImpl implements ContextPool {
    private final static Logger LOGGER = LoggerFactory.getLogger(ContextPoolImpl.class);

    private final Map<Class<? extends Context>, List<Registration>> contexts = new HashMap<>();

    private final AtomicReference<PluginConnections> computer = new AtomicReference<>();
    private final long alwaysAllowedPluginId;
    private volatile StartupConnections startupConnections;

    public ContextPoolImpl(long alwaysAllowedPluginId) {
        this.alwaysAllowedPluginId = alwaysAllowedPluginId;
    }

    @Override
    public void register(long pluginID, String portID, Context context, Class<? extends Context> contextInterface) {
        String port = ContextPool.requirePortId(portID);
        verifyContextInterface(contextInterface);
        if (!contextInterface.isInstance(context)) {
            throw new IllegalArgumentException("Context does not implement context interface");
        }

        List<Registration> registrations = contexts.computeIfAbsent(contextInterface, key -> new ArrayList<>());
        if (registrations.stream().anyMatch(entry -> entry.owner == pluginID && entry.port.equals(port))) {
            throw new IllegalStateException("Plugin " + pluginID + " already registers "
                    + contextInterface.getName() + " on port " + port);
        }
        registrations.add(new Registration(pluginID, port, context));
    }

    @Override
    public boolean unregister(long pluginID, Class<? extends Context> contextInterface) {
        verifyContextInterface(contextInterface);
        List<Registration> registrations = contexts.get(contextInterface);
        if (registrations == null) {
            return false;
        }
        boolean removed = registrations.removeIf(entry -> entry.owner == pluginID);
        if (registrations.isEmpty()) {
            contexts.remove(contextInterface);
        }
        return removed;
    }

    @Override
    public <T extends Context> T get(long pluginID, Class<T> contextInterface) throws ContextNotFoundException {
        return get(pluginID, contextInterface, context -> { });
    }

    @Override
    public <T extends Context> T get(long pluginID, Class<T> contextInterface, String localPortID)
            throws ContextNotFoundException {
        verifyContextInterface(contextInterface);
        String port = ContextPool.requirePortId(localPortID);
        PluginConnections connections = computer.get();
        List<PluginConnections.Port> remotePorts = connections == null ? List.of() : connections.findConnectedPorts(pluginID, port);
        List<Registration> matches = contexts.getOrDefault(contextInterface, List.of()).stream()
                .filter(entry -> remotePorts.stream().anyMatch(remote -> remote.pluginId == entry.owner
                        && remote.portId.equals(entry.port)))
                .collect(Collectors.toList());

        StartupConnections startup = startupConnections;
        String lookup = "Plugin " + pluginName(pluginID, startup) + " requested " + contextInterface.getName() + " on port " + port;
        if (matches.isEmpty()) {
            throw new ContextNotFoundException(lookup + ", but no connected registration matches");
        }
        if (matches.size() != 1) {
            String candidates = matches.stream().map(entry -> pluginName(entry.owner, startup) + ":" + entry.port
                    + " (" + entry.context.getName() + ")").collect(Collectors.joining(", "));
            throw new AmbiguousContextException(lookup + ", which matches multiple registrations: " + candidates);
        }
        return resolve(pluginID, contextInterface, context -> { }, startup, matches.get(0));
    }

    @Override
    @SuppressWarnings("unchecked")
    public <C> MemoryContext<C> getMemory(long pluginID, Class<C> cellType) throws ContextNotFoundException {
        return get(pluginID, MemoryContext.class,
                memory -> checkDataType("memory cell", cellType, memory.getCellTypeClass()));
    }

    @Override
    @SuppressWarnings("unchecked")
    public <C> CompilerContext<C> getCompiler(long pluginID, Class<C> payloadClass) throws ContextNotFoundException {
        Objects.requireNonNull(payloadClass);
        CompilerContext<?> compiler = get(pluginID, CompilerContext.class,
                candidate -> candidate.getPayloadClass() == payloadClass, context -> { });
        return (CompilerContext<C>) compiler;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <R, W> DeviceContext<R, W> getDevice(long pluginID, Class<R> readType, Class<W> writeType)
            throws ContextNotFoundException {
        Objects.requireNonNull(readType);
        Objects.requireNonNull(writeType);
        return get(pluginID, DeviceContext.class, device -> {
            checkDataType("device read", readType, device.getReadType());
            checkDataType("device write", writeType, device.getWriteType());
        });
    }

    private <T extends Context> T get(long pluginID, Class<T> contextInterface, ContextCheck<T> check)
            throws ContextNotFoundException {
        return get(pluginID, contextInterface, context -> true, check);
    }

    private <T extends Context> T get(long pluginID, Class<T> contextInterface,
                                      Predicate<T> matches, ContextCheck<T> check)
            throws ContextNotFoundException {

        verifyContextInterface(contextInterface);
        StartupConnections startup = startupConnections;
        List<Registration> registrations = contexts.getOrDefault(contextInterface, List.of());
        boolean privileged = pluginID == alwaysAllowedPluginId;
        PluginConnections connections = computer.get();
        if (registrations.isEmpty()) {
            throw new ContextNotFoundException(
                    "Plugin " + pluginName(pluginID, startup) + " requested " + contextInterface.getName()
                            + ", but no provider registered it"
            );
        }
        LOGGER.debug("Matching context {} from {} option(s)", contextInterface, registrations.size());

        for (Registration entry : registrations) {
            if (DEFAULT_PORT.equals(entry.port)
                    && (privileged || (connections != null && connections.isConnected(pluginID, entry.owner)))
                    && matches.test(contextInterface.cast(entry.context))) {
                return resolve(pluginID, contextInterface, check, privileged ? null : startup, entry);
            }
        }
        for (Registration entry : registrations) {
            if (entry.owner == pluginID && DEFAULT_PORT.equals(entry.port)
                    && matches.test(contextInterface.cast(entry.context))) {
                return resolve(pluginID, contextInterface, check, startup, entry);
            }
        }
        throw new ContextNotFoundException(
                "Plugin " + pluginName(pluginID, startup) + " has no accessible registration of " + contextInterface.getName()
                        + " on the default port");
    }

    private <T extends Context> T resolve(long requester, Class<T> contextInterface, ContextCheck<T> check,
                                          StartupConnections startup, Registration registration)
            throws ContextNotFoundException {
        T resolved = contextInterface.cast(registration.context);
        check.validate(resolved);
        if (startup != null && registration.owner != requester) {
            startup.add(requester, registration.owner, contextInterface, resolved.getName());
        }
        return resolved;
    }

    private static void checkDataType(String kind, Class<?> expected, Class<?> actual) throws ContextNotFoundException {
        if (actual != expected) {
            throw new ContextNotFoundException("Unexpected " + kind + " type. Expected " + expected + " but was: " + actual);
        }
    }

    <T extends Context> Optional<T> findOwned(long ownerId, Class<T> contextInterface) {
        return ownedContexts(ownerId, contextInterface).findFirst();
    }

    <T extends Context> Stream<T> ownedContexts(long ownerId, Class<T> contextInterface) {
        verifyContextInterface(contextInterface);
        return contexts.getOrDefault(contextInterface, List.of()).stream()
                .filter(entry -> entry.owner == ownerId)
                .map(entry -> contextInterface.cast(entry.context));
    }

    /**
     * Set the plugin connections for the loaded virtual computer.
     * <p>
     * This method should be called only by the emuStudio.
     *
     * @param computer virtual computer, loaded by emuStudio
     * @throws NullPointerException if computer is null
     */
    public void setComputer(PluginConnections computer) {
        this.computer.set(Objects.requireNonNull(computer));
    }

    StartupConnections recordStartupConnections(LongFunction<String> pluginNames) {
        StartupConnections report = new StartupConnections(pluginNames);
        startupConnections = report;
        return report;
    }

    private static String pluginName(long pluginId, StartupConnections startup) {
        return startup == null ? Long.toString(pluginId) : startup.pluginNames.apply(pluginId);
    }

    private static final class Registration {
        private final long owner;
        private final String port;
        private final Context context;

        private Registration(long owner, String port, Context context) {
            this.owner = owner;
            this.port = port;
            this.context = context;
        }
    }

    private void verifyContextInterface(Class<? extends Context> contextInterface) {
        Objects.requireNonNull(contextInterface);

        if (!contextInterface.isInterface()) {
            throw new IllegalArgumentException("Given class is not an interface");
        }
    }

    final class StartupConnections implements AutoCloseable {
        private final LongFunction<String> pluginNames;
        private final Set<String> connections = new ConcurrentSkipListSet<>();

        private StartupConnections(LongFunction<String> pluginNames) {
            this.pluginNames = pluginNames;
        }

        private void add(long requester, long provider, Class<? extends Context> contextInterface, String contextName) {
            connections.add(pluginNames.apply(requester) + " -> " + pluginNames.apply(provider)
                    + " (" + contextInterface.getSimpleName() + ": " + contextName + ")");
        }

        String describe() {
            return connections.isEmpty() ? "none" : String.join(System.lineSeparator() + "  ", connections);
        }

        @Override
        public void close() {
            startupConnections = null;
        }
    }

    @FunctionalInterface
    private interface ContextCheck<T extends Context> {
        void validate(T context) throws ContextNotFoundException;
    }
}
