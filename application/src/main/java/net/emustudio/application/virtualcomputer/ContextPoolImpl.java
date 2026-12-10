/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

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
import java.util.stream.Stream;

public class ContextPoolImpl implements ContextPool {
    private final static Logger LOGGER = LoggerFactory.getLogger(ContextPoolImpl.class);

    private final Map<Class<? extends Context>, List<Context>> contexts = new HashMap<>();
    private final Map<Long, List<Context>> contextOwners = new HashMap<>();

    private final AtomicReference<PluginConnections> computer = new AtomicReference<>();
    private final long alwaysAllowedPluginId;
    private volatile StartupConnections startupConnections;

    public ContextPoolImpl(long alwaysAllowedPluginId) {
        this.alwaysAllowedPluginId = alwaysAllowedPluginId;
    }

    @Override
    public void register(long pluginID, Context context, Class<? extends Context> contextInterface) {
        verifyContextInterface(contextInterface);

        if (!contextInterface.isInstance(context)) {
            throw new IllegalArgumentException("Context does not implement context interface");
        }

        List<Context> contextsByInterface = contexts.computeIfAbsent(contextInterface, key -> new ArrayList<>());
        if (contextsByInterface.contains(context)) {
            throw new IllegalStateException("Context is already registered");
        }
        if (contextInterface == CompilerContext.class) {
            Class<?> payloadClass = ((CompilerContext<?>) context).getPayloadClass();
            if (ownedContexts(pluginID, CompilerContext.class).anyMatch(old -> old.getPayloadClass() == payloadClass)) {
                throw new IllegalStateException("Compiler context is already registered for " + payloadClass);
            }
        }

        contextOwners.computeIfAbsent(pluginID, key -> new ArrayList<>()).add(context);
        contextsByInterface.add(context);
    }

    @Override
    public boolean unregister(long pluginID, Class<? extends Context> contextInterface) {
        verifyContextInterface(contextInterface);

        List<Context> contextsByOwner = contextOwners.get(pluginID);
        List<Context> contextsByInterface = contexts.get(contextInterface);
        if (contextsByOwner == null || contextsByInterface == null) {
            return false;
        }

        boolean removed = false;
        Iterator<Context> contextIterator = contextsByInterface.iterator();
        while (contextIterator.hasNext()) {
            Context context = contextIterator.next();
            if (contextsByOwner.remove(context)) {
                contextIterator.remove();
                removed = true;
            }
        }
        if (contextsByInterface.isEmpty()) {
            contexts.remove(contextInterface);
        }
        return removed;
    }

    @Override
    public <T extends Context> T get(long pluginID, Class<T> contextInterface, int index)
            throws ContextNotFoundException {
        return get(pluginID, contextInterface, index, context -> { });
    }

    @Override
    @SuppressWarnings("unchecked")
    public <C> MemoryContext<C> getMemory(long pluginID, Class<C> cellType) throws ContextNotFoundException {
        return get(pluginID, MemoryContext.class, -1,
                memory -> checkDataType("memory cell", cellType, memory.getCellTypeClass()));
    }

    @Override
    @SuppressWarnings("unchecked")
    public <C> CompilerContext<C> getCompiler(long pluginID, Class<C> payloadClass) throws ContextNotFoundException {
        Objects.requireNonNull(payloadClass);
        CompilerContext<?> compiler = get(pluginID, CompilerContext.class, -1,
                candidate -> candidate.getPayloadClass() == payloadClass, context -> { });
        return (CompilerContext<C>) compiler;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <R, W> DeviceContext<R, W> getDevice(long pluginID, Class<R> readType, Class<W> writeType, int index)
            throws ContextNotFoundException {
        Objects.requireNonNull(readType);
        Objects.requireNonNull(writeType);
        return get(pluginID, DeviceContext.class, index, device -> {
            checkDataType("device read", readType, device.getReadType());
            checkDataType("device write", writeType, device.getWriteType());
        });
    }

    private <T extends Context> T get(long pluginID, Class<T> contextInterface, int index, ContextCheck<T> check)
            throws ContextNotFoundException {
        return get(pluginID, contextInterface, index, context -> true, check);
    }

    private <T extends Context> T get(long pluginID, Class<T> contextInterface, int index,
                                      Predicate<T> matches, ContextCheck<T> check)
            throws ContextNotFoundException {

        verifyContextInterface(contextInterface);
        StartupConnections startup = startupConnections;
        List<Context> contextsByInterface = contexts.getOrDefault(contextInterface, List.of());
        boolean privileged = pluginID == alwaysAllowedPluginId;
        PluginConnections connections = computer.get();
        if (!privileged && index >= 0 && connections != null) {
            var configured = connections.findContextTarget(pluginID, contextInterface.getName(), index);
            if (configured.isPresent()) {
                var target = configured.get();
                List<Context> owned = contextOwners.getOrDefault(target.providerId, List.of());
                Context context = contextsByInterface.stream().filter(owned::contains).skip(target.providedIndex)
                        .findFirst().orElseThrow(() -> new ContextNotFoundException(
                                "Context binding for " + pluginName(pluginID, startup) + " requesting "
                                        + contextInterface.getName() + " at index " + index + " selects "
                                        + pluginName(target.providerId, startup) + " at provider index "
                                        + target.providedIndex + ", which is not registered"));
                return resolve(pluginID, contextInterface, check, startup, context, Optional.of(target.providerId));
            }
        }
        if (contextsByInterface.isEmpty()) {
            throw new ContextNotFoundException(
                    "Plugin " + pluginName(pluginID, startup) + " requested " + contextInterface.getName()
                            + ", but no provider registered it"
            );
        }
        LOGGER.debug("Matching context {} from {} option(s)", contextInterface, contextsByInterface.size());

        for (int currentIndex = 0; currentIndex < contextsByInterface.size(); currentIndex++) {
            Context context = contextsByInterface.get(currentIndex);
            Optional<Long> owner = privileged ? Optional.empty() : findContextOwner(context);
            if ((!privileged && !hasPermission(pluginID, owner)) || (index != -1 && index != currentIndex)
                    || !matches.test(contextInterface.cast(context))) {
                continue;
            }
            LOGGER.debug("Found context with index {}", currentIndex);
            return resolve(pluginID, contextInterface, check, startup, context, owner);
        }
        if (index == -1) {
            Optional<T> owned = ownedContexts(pluginID, contextInterface).filter(matches).findFirst();
            if (owned.isPresent()) {
                T context = owned.get();
                check.validate(context);
                return context;
            }
        }
        throw new ContextNotFoundException(
                "Plugin " + pluginName(pluginID, startup) + " has either no permission to access context " + contextInterface.getName() +
                        " or index is out of bounds"
        );
    }

    private <T extends Context> T resolve(long requester, Class<T> contextInterface, ContextCheck<T> check,
                                          StartupConnections startup, Context context, Optional<Long> owner)
            throws ContextNotFoundException {
        T resolved = contextInterface.cast(context);
        check.validate(resolved);
        if (startup != null && owner.isPresent() && owner.get() != requester) {
            startup.add(requester, owner.get(), contextInterface, resolved.getName());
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
        List<Context> owned = contextOwners.getOrDefault(ownerId, List.of());
        return contexts.getOrDefault(contextInterface, List.of()).stream()
                .filter(owned::contains)
                .map(contextInterface::cast);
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

    private boolean hasPermission(long pluginID, Optional<Long> contextOwner) {
        PluginConnections connections = computer.get();
        return connections != null && contextOwner.filter(co -> connections.isConnected(pluginID, co)).isPresent();
    }

    private Optional<Long> findContextOwner(Context context) {
        for (Map.Entry<Long, List<Context>> owner : contextOwners.entrySet()) {
            if (owner.getValue().contains(context)) {
                return Optional.of(owner.getKey());
            }
        }
        return Optional.empty();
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
