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
package net.emustudio.application.gui.schema;

import net.emustudio.application.virtualcomputer.Wiring;
import net.emustudio.emulib.plugin.ContextDescriptor;
import net.emustudio.emulib.plugin.PluginDescriptor;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Checks that each plugin is connected to the contexts which it requires.
 * <p>
 * The contexts are found by the same rule as at run time (see {@link Wiring}), but from the "provides" of the connected
 * plugins. A required context which is missing is reported unless it is optional. A context which is found more than
 * once is always reported, because the plugin would not get it. So is a cell type which differs from the required one.
 */
public final class WiringCheck {

    private WiringCheck() {
    }

    /**
     * Finds what is wrong with the connections of plugins.
     *
     * @param plugins      all plugins
     * @param descriptorOf descriptor of a plugin, or empty if it is not known
     * @param wiring       connections between the plugins
     * @param <K>          key of a plugin
     * @return problems of each plugin which has some, in the order of the plugins
     */
    public static <K> Map<K, List<String>> check(List<K> plugins, Function<K, Optional<PluginDescriptor>> descriptorOf,
                                                 Wiring<K> wiring) {
        Map<K, List<String>> problems = new LinkedHashMap<>();
        for (K plugin : plugins) {
            descriptorOf.apply(plugin).ifPresent(descriptor -> {
                boolean seesUnknownPlugin = plugins.stream()
                        .anyMatch(other -> wiring.sees(plugin, other) && descriptorOf.apply(other).isEmpty());
                List<String> found = new ArrayList<>();
                for (ContextDescriptor required : descriptor.getRequires()) {
                    check(plugin, required, descriptorOf, wiring, seesUnknownPlugin).ifPresent(found::add);
                }
                if (!found.isEmpty()) {
                    problems.put(plugin, found);
                }
            });
        }
        return problems;
    }

    private static <K> Optional<String> check(K plugin, ContextDescriptor required,
                                              Function<K, Optional<PluginDescriptor>> descriptorOf, Wiring<K> wiring,
                                              boolean seesUnknownPlugin) {
        List<Provided> found = wiring.resolve(plugin, required.getId(), (other, id) -> descriptorOf.apply(other)
                .map(descriptor -> descriptor.getProvides().stream()
                        .filter(provided -> provided.getContext().equals(required.getContext()) && provided.getId().equals(id))
                        .map(provided -> new Provided(descriptor, provided))
                        .collect(Collectors.toList()))
                .orElse(List.of()));

        if (found.isEmpty()) {
            if (required.isOptional() || seesUnknownPlugin) {
                return Optional.empty();
            }
            return Optional.of(label(required) + " is not connected");
        }
        if (found.size() > 1) {
            return Optional.of(label(required) + " is connected to " + found.size() + " plugins: " + found.stream()
                    .map(provided -> provided.plugin.getTitle())
                    .collect(Collectors.joining(", ")) + ". Set the connection IDs to choose one.");
        }
        Provided provided = found.get(0);
        Optional<String> requiredCells = required.getCellType();
        Optional<String> providedCells = provided.context.getCellType();
        if (requiredCells.isPresent() && providedCells.isPresent() && !requiredCells.equals(providedCells)) {
            return Optional.of(label(required) + " needs cells of type " + simpleName(requiredCells.get()) + ", but "
                    + provided.plugin.getTitle() + " has " + simpleName(providedCells.get()));
        }
        return Optional.empty();
    }

    /**
     * Names a context for users.
     *
     * @param context context descriptor
     * @return its label, or the name of its interface with the ID unless it is the default one
     */
    public static String label(ContextDescriptor context) {
        return context.getLabel().orElseGet(() -> {
            String name = simpleName(context.getContext());
            return ContextDescriptor.DEFAULT_ID.equals(context.getId()) ? name : name + " '" + context.getId() + "'";
        });
    }

    private static String simpleName(String className) {
        return className.substring(Math.max(className.lastIndexOf('.'), className.lastIndexOf('$')) + 1);
    }

    private static final class Provided {
        final PluginDescriptor plugin;
        final ContextDescriptor context;

        Provided(PluginDescriptor plugin, ContextDescriptor context) {
            this.plugin = plugin;
            this.context = context;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Provided && ((Provided) o).context == context;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(context);
        }
    }
}
