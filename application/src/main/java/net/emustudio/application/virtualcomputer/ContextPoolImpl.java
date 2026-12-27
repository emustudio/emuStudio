/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.virtualcomputer;

import net.emustudio.emulib.application.plugins.AmbiguousContextException;
import net.emustudio.emulib.application.plugins.ContextNotFoundException;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.ContextDescriptor;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.jcip.annotations.ThreadSafe;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Contexts registered by plugins of one computer.
 * <p>
 * Each plugin gets its own {@link ContextPool} from {@link #forPlugin(long, PluginDescriptor)}. It can register contexts
 * only until {@link #closeRegistration(long)} is called after its constructor. Lookups follow the connections and their
 * context IDs as described in {@link Wiring}.
 */
@ThreadSafe
public class ContextPoolImpl {
    private final Wiring<Long> wiring;
    private final Map<Long, PluginContextPool> pools = new LinkedHashMap<>();

    /**
     * @param wiring connections between plugins, which are identified by their plugin IDs
     */
    public ContextPoolImpl(Wiring<Long> wiring) {
        this.wiring = Objects.requireNonNull(wiring);
    }

    /**
     * Creates the context pool of a plugin. Registration is open until {@link #closeRegistration(long)}.
     *
     * @param pluginId   plugin ID
     * @param descriptor plugin descriptor
     * @return context pool which the plugin gets in its {@link net.emustudio.emulib.application.ApplicationApi}
     */
    public synchronized ContextPool forPlugin(long pluginId, PluginDescriptor descriptor) {
        if (pools.containsKey(pluginId)) {
            throw new IllegalStateException("Plugin " + pluginId + " already has a context pool");
        }
        PluginContextPool pool = new PluginContextPool(pluginId, descriptor);
        pools.put(pluginId, pool);
        return pool;
    }

    public synchronized void closeRegistration(long pluginId) {
        Optional.ofNullable(pools.get(pluginId)).ifPresent(pool -> pool.registrationOpen = false);
    }

    /**
     * Finds a context which a plugin registered, for emuStudio itself.
     *
     * @param pluginId plugin ID
     * @param type     type of the context or its super-type
     * @param <T>      type of the context
     * @return the first registered context of the type
     */
    public synchronized <T> Optional<T> findRegistered(long pluginId, Class<T> type) {
        return Optional.ofNullable(pools.get(pluginId)).stream()
                .flatMap(pool -> pool.registrations.stream())
                .map(registration -> registration.context)
                .filter(type::isInstance)
                .map(type::cast)
                .findFirst();
    }

    private synchronized <T extends Context> List<T> lookup(PluginContextPool caller, Class<T> type, String id) {
        return wiring.resolve(caller.pluginId, id, (pluginId, contextId) -> registered(pluginId, type, contextId));
    }

    private <T extends Context> List<T> registered(long pluginId, Class<T> type, String id) {
        return Optional.ofNullable(pools.get(pluginId)).stream()
                .flatMap(pool -> pool.registrations.stream())
                .filter(registration -> registration.type == type && registration.id.equals(id))
                .map(registration -> type.cast(registration.context))
                .collect(Collectors.toList());
    }

    private static final class Registration {
        final Class<?> type;
        final String id;
        final Context context;

        Registration(Class<?> type, String id, Context context) {
            this.type = type;
            this.id = id;
            this.context = context;
        }
    }

    private class PluginContextPool implements ContextPool {
        final long pluginId;
        final PluginDescriptor descriptor;
        final List<Registration> registrations = new ArrayList<>();
        boolean registrationOpen = true;

        PluginContextPool(long pluginId, PluginDescriptor descriptor) {
            this.pluginId = pluginId;
            this.descriptor = Objects.requireNonNull(descriptor);
        }

        @Override
        public <T extends Context> void register(Class<T> type, T context) {
            register(type, ContextDescriptor.DEFAULT_ID, context);
        }

        @Override
        public <T extends Context> void register(Class<T> type, String id, T context) {
            Objects.requireNonNull(type);
            Objects.requireNonNull(id);
            Objects.requireNonNull(context);
            synchronized (ContextPoolImpl.this) {
                if (!registrationOpen) {
                    throw new IllegalStateException(
                            "Plugin " + descriptor.getTitle() + " can register contexts only in its constructor"
                    );
                }
                if (!type.isInterface()) {
                    throw new IllegalArgumentException("Context type " + type.getName() + " is not an interface");
                }
                if (!type.isInstance(context)) {
                    throw new IllegalArgumentException("Context does not implement " + type.getName());
                }
                ContextDescriptor provided = descriptor.getProvides().stream()
                        .filter(p -> p.getContext().equals(type.getName()) && p.getId().equals(id))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException(
                                "Plugin " + descriptor.getTitle() + " does not declare context " + type.getName()
                                        + " with ID '" + id + "' in 'provides' of its descriptor"
                        ));
                provided.getCellType().ifPresent(cellType -> checkCellType(type, context, cellType));
                if (registrations.stream().anyMatch(r -> r.type == type && r.id.equals(id))) {
                    throw new IllegalStateException(
                            "Plugin " + descriptor.getTitle() + " has already registered context " + type.getName()
                                    + " with ID '" + id + "'"
                    );
                }
                registrations.add(new Registration(type, id, context));
            }
        }

        @Override
        public <T extends Context> Optional<T> get(Class<T> type) throws AmbiguousContextException {
            return get(type, ContextDescriptor.DEFAULT_ID);
        }

        @Override
        public <T extends Context> Optional<T> get(Class<T> type, String id) throws AmbiguousContextException {
            List<T> found = lookup(this, Objects.requireNonNull(type), Objects.requireNonNull(id));
            if (found.size() > 1) {
                throw new AmbiguousContextException(
                        "Plugin " + descriptor.getTitle() + " is connected to " + found.size() + " contexts "
                                + type.getName() + " with ID '" + id + "'. Please give the connections distinct IDs."
                );
            }
            return found.stream().findFirst();
        }

        @Override
        public <T extends Context> T getOrThrow(Class<T> type) throws ContextNotFoundException, AmbiguousContextException {
            return getOrThrow(type, ContextDescriptor.DEFAULT_ID);
        }

        @Override
        public <T extends Context> T getOrThrow(Class<T> type, String id)
                throws ContextNotFoundException, AmbiguousContextException {
            return get(type, id).orElseThrow(() -> new ContextNotFoundException(
                    "Plugin " + descriptor.getTitle() + " is not connected to a plugin with context "
                            + type.getName() + " with ID '" + id + "'"
            ));
        }

        private void checkCellType(Class<?> type, Context context, String cellType) {
            Class<?> actual = null;
            if (context instanceof MemoryContext) {
                actual = ((MemoryContext<?>) context).getCellType();
            } else if (context instanceof DeviceContext) {
                actual = ((DeviceContext<?>) context).getDataType();
            }
            if (actual != null && !actual.getName().equals(cellType)) {
                throw new IllegalArgumentException(
                        "Context " + type.getName() + " of plugin " + descriptor.getTitle() + " has cell type "
                                + actual.getName() + ", but its descriptor declares " + cellType
                );
            }
        }
    }
}
