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
package net.emustudio.application.naming;

import net.emustudio.application.settings.PluginConnection;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.ContextDescriptor;
import net.emustudio.emulib.plugin.PluginDescriptor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Names of the plugins of a computer, as shown to the user.
 * <p>
 * A plugin is named by its title. If more plugins of the computer have the same title, each of them is named also by
 * its roles, e.g. "Abstract tape (Input tape)". A role is the label of the requirement by which a connected plugin
 * looks the plugin up, or the context ID of the connection if the requirement has no label. Plugins which are still
 * named equally are numbered.
 */
public final class PluginNames {

    private PluginNames() {
    }

    /**
     * @param computer computer
     * @return names of the plugins by their plugin IDs
     */
    public static Map<Long, String> of(VirtualComputer computer) {
        Map<String, PluginDescriptor> descriptors = new LinkedHashMap<>();
        for (VirtualComputer.ComputerPlugin plugin : computer.getPlugins()) {
            descriptors.put(plugin.getConfig().getPluginId(), plugin.getDescriptor());
        }
        Map<String, String> names = of(descriptors, computer.getComputerConfig().getConnections());

        Map<Long, String> result = new HashMap<>();
        for (VirtualComputer.ComputerPlugin plugin : computer.getPlugins()) {
            result.put(plugin.getId(), names.get(plugin.getConfig().getPluginId()));
        }
        return result;
    }

    /**
     * @param computer computer
     * @return names of the devices in the order of {@link VirtualComputer#getDevices()}
     */
    public static List<String> ofDevices(VirtualComputer computer) {
        Map<Long, String> names = of(computer);
        return computer.getPlugins(PluginDescriptor.Type.DEVICE).stream()
                .map(plugin -> names.get(plugin.getId()))
                .collect(Collectors.toList());
    }

    /**
     * @param descriptors descriptors of the plugins by their IDs in the computer configuration
     * @param connections connections of the plugins
     * @return names of the plugins by their IDs in the computer configuration
     */
    static Map<String, String> of(Map<String, PluginDescriptor> descriptors, List<PluginConnection> connections) {
        Map<String, List<String>> byTitle = new LinkedHashMap<>();
        descriptors.forEach((id, descriptor) ->
                byTitle.computeIfAbsent(descriptor.getTitle(), title -> new ArrayList<>()).add(id));

        Map<String, String> names = new HashMap<>();
        for (Map.Entry<String, List<String>> entry : byTitle.entrySet()) {
            List<String> ids = entry.getValue();
            if (ids.size() == 1) {
                names.put(ids.get(0), entry.getKey());
                continue;
            }
            Map<String, List<String>> byName = new LinkedHashMap<>();
            for (String id : ids) {
                Set<String> roles = roles(id, descriptors, connections);
                String name = roles.isEmpty() ? entry.getKey() : entry.getKey() + " (" + String.join(", ", roles) + ")";
                byName.computeIfAbsent(name, n -> new ArrayList<>()).add(id);
            }
            byName.forEach((name, sameName) -> {
                for (int i = 0; i < sameName.size(); i++) {
                    names.put(sameName.get(i), sameName.size() == 1 ? name : name + " #" + (i + 1));
                }
            });
        }
        return names;
    }

    private static Set<String> roles(String pluginId, Map<String, PluginDescriptor> descriptors,
                                     List<PluginConnection> connections) {
        Set<String> roles = new LinkedHashSet<>();
        for (PluginConnection connection : connections) {
            if (connection.getToPluginId().equals(pluginId)) {
                addRole(roles, descriptors, pluginId, connection.getFromPluginId(), connection.getFromPort(),
                        connection.getToPort());
            }
            if (connection.isBidirectional() && connection.getFromPluginId().equals(pluginId)) {
                addRole(roles, descriptors, pluginId, connection.getToPluginId(), connection.getToPort(),
                        connection.getFromPort());
            }
        }
        return roles;
    }

    private static void addRole(Set<String> roles, Map<String, PluginDescriptor> descriptors, String pluginId,
                                String peerId, String peerPort, String pluginPort) {
        PluginDescriptor peer = descriptors.get(peerId);
        if (peer == null || peerId.equals(pluginId)) {
            return;
        }
        String id = peerPort.equals(ContextDescriptor.DEFAULT_ID) ? pluginPort : peerPort;
        if (id.equals(ContextDescriptor.DEFAULT_ID)) {
            return;
        }
        Set<String> provided = descriptors.get(pluginId).getProvides().stream()
                .map(ContextDescriptor::getContext)
                .collect(Collectors.toSet());
        List<ContextDescriptor> required = peer.getRequires().stream()
                .filter(context -> context.getId().equals(id))
                .collect(Collectors.toList());
        String role = required.stream()
                .filter(context -> provided.contains(context.getContext()))
                .findFirst()
                .or(() -> required.stream().findFirst())
                .flatMap(ContextDescriptor::getLabel)
                .orElse(id);
        roles.add(role);
    }
}
