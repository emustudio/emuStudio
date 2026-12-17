/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 8086/8088 opcode dispatch tables.
 * <p>
 * The opcode &rarr; {@link EmulatorEngine} method mappings live in the
 * {@code dispatch-tables.txt} classpath resource and are bound to {@link MethodHandle}s
 * at class initialization.
 */
final class DispatchTables {
    static final MethodHandle[] DISPATCH_TABLE = new MethodHandle[256];
    static final MethodHandle[] DISPATCH_TABLE_FE = new MethodHandle[8];
    static final MethodHandle[] DISPATCH_TABLE_FF = new MethodHandle[8];

    private static final Logger LOGGER = LoggerFactory.getLogger(DispatchTables.class);
    private static final String RESOURCE = "dispatch-tables.txt";

    static {
        try {
            load(Map.of(
                    "DISPATCH_TABLE", DISPATCH_TABLE,
                    "DISPATCH_TABLE_FE", DISPATCH_TABLE_FE,
                    "DISPATCH_TABLE_FF", DISPATCH_TABLE_FF));
        } catch (IllegalAccessException | NoSuchMethodException | IOException e) {
            LOGGER.error("Could not set up dispatch table. The emulator won't work correctly", e);
        }
    }

    private DispatchTables() {
    }

    private static void load(Map<String, MethodHandle[]> tables)
            throws IOException, NoSuchMethodException, IllegalAccessException {
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        MethodType type = MethodType.methodType(void.class);
        InputStream in = DispatchTables.class.getResourceAsStream(RESOURCE);
        if (in == null) {
            throw new IOException("Missing dispatch table resource: " + RESOURCE);
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            MethodHandle[] current = null;
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.charAt(0) == '#') {
                    continue;
                }
                if (line.charAt(0) == '[') {
                    String tableName = line.substring(1, line.indexOf(']'));
                    current = tables.get(tableName);
                    if (current == null) {
                        throw new NoSuchMethodException("Unknown dispatch table: " + tableName);
                    }
                } else {
                    int space = line.indexOf(' ');
                    int opcode = Integer.parseInt(line.substring(0, space), 16);
                    String method = line.substring(space + 1).trim();
                    current[opcode] = lookup.findVirtual(EmulatorEngine.class, method, type);
                }
            }
        }
    }
}
