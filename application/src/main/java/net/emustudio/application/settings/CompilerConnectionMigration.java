/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

final class CompilerConnectionMigration {
    private CompilerConnectionMigration() {
    }

    static void migrate(ComputerConfig computer, List<PluginConnection> connections) {
        PluginConfig compiler = computer.getCompiler().orElse(null);
        PluginConfig memory = computer.getMemory().orElse(null);
        if (compiler == null || memory == null || !"byte-mem.jar".equals(memory.getPluginFile())) {
            return;
        }

        String compilerId = compiler.getPluginId();
        String memoryId = memory.getPluginId();
        if (connections.stream().anyMatch(connection -> allowsLookup(connection, memoryId, compilerId))) {
            return;
        }

        if ("as-8086.jar".equals(compiler.getPluginFile())) {
            findUnboundConnection(connections, compilerId, memoryId).ifPresent(connection -> {
                reverseConnection(connections, connection);
                findDevice(computer, "ibm-xt-board.jar")
                        .flatMap(board -> findUnboundConnection(connections, memoryId, board.getPluginId()))
                        .filter(PluginConnection::isBidirectional)
                        .ifPresent(boardConnection -> reverseConnection(connections, boardConnection));
            });
        } else if ("as-z80.jar".equals(compiler.getPluginFile())) {
            findDevice(computer, "zxspectrum-bus.jar")
                    .map(PluginConfig::getPluginId)
                    .filter(busId -> connections.stream().anyMatch(connection -> allowsLookup(connection, memoryId, busId)))
                    .flatMap(busId -> findUnboundConnection(connections, compilerId, busId))
                    .ifPresent(connection -> connections.set(connections.indexOf(connection),
                            PluginConnection.create(memoryId, compilerId, false, List.of())));
        }
    }

    private static Optional<PluginConfig> findDevice(ComputerConfig computer, String file) {
        return computer.getDevices().stream().filter(device -> file.equals(device.getPluginFile())).findFirst();
    }

    private static boolean allowsLookup(PluginConnection connection, String requester, String provider) {
        return connection.isOrdinary() && PluginConnection.allowsLookup(connection.getFromPluginId(), connection.getToPluginId(),
                connection.isBidirectional(), requester, provider);
    }

    private static Optional<PluginConnection> findUnboundConnection(List<PluginConnection> connections, String from,
                                                                   String to) {
        return connections.stream()
                .filter(connection -> from.equals(connection.getFromPluginId()) && to.equals(connection.getToPluginId())
                        && connection.isOrdinary())
                .findFirst();
    }

    private static void reverseConnection(List<PluginConnection> connections, PluginConnection connection) {
        List<SchemaPoint> points = new ArrayList<>(connection.getSchemaPoints());
        Collections.reverse(points);
        connections.set(connections.indexOf(connection),
                PluginConnection.create(connection.getToPluginId(), connection.getFromPluginId(), false, points));
    }
}
