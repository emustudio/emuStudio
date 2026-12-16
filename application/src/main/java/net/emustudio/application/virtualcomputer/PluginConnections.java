/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import java.util.List;
import java.util.Optional;

/**
 * Represents connections between plugins in a virtual computer.
 * <p>
 * The computer configuration defines each connection as one-directional or bi-directional.
 */
@FunctionalInterface
public interface PluginConnections {

    /**
     * Determine if two plugins are connected.
     * <p>
     * More specifically, determines if <code>pluginA</code> "sees" <code>pluginB</code>. That means, if <code>pluginA</code>
     * can obtain and use contexts registered by <code>pluginB</code> in the context pool.
     * <p>
     * Connections can be one-directional. In case of bi-directional connection, the following must hold:
     * <p>
     * <code>
     * isConnected(pluginA, pluginB) == isConnected(pluginB, pluginA) == true
     * </code>
     *
     * @param pluginA first plugin ID
     * @param pluginB second plugin ID
     * @return true if pluginA is connected to pluginB.
     */
    boolean isConnected(long pluginA, long pluginB);

    /**
     * Returns the remote endpoints accessible from the specified local port.
     */
    default List<Port> findConnectedPorts(long requester, String localPort) {
        return List.of();
    }

    /**
     * Returns the plugin's display name for diagnostics, if available.
     */
    default Optional<String> findPluginName(long pluginId) {
        return Optional.empty();
    }

    final class Port {
        public final long pluginId;
        public final String portId;

        public Port(long pluginId, String portId) {
            this.pluginId = pluginId;
            this.portId = portId;
        }
    }
}
