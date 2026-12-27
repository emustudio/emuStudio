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
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.Test;

import java.util.*;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class WiringCheckTest {
    private static final String MEMORY = "net.emustudio.emulib.plugin.memory.MemoryContext";
    private static final String DEVICE = "net.emustudio.emulib.plugin.device.DeviceContext";
    private static final String DEFAULT = "default";

    private final Map<String, PluginDescriptor> descriptors = new HashMap<>();
    private final List<Wiring.Link<String>> links = new ArrayList<>();

    private void plugin(String key, String type, String contexts) {
        String category = type.equals("device") ? "category: other\n" : "";
        descriptors.put(key, PluginDescriptor.parse(
                "type: " + type + "\npluginClass: test.Plugin\ntitle: " + key + "\nversion: 1.0.0\n" + category + contexts,
                key
        ));
    }

    private void link(String from, String fromId, String to, String toId) {
        links.add(new Wiring.Link<>(from, fromId, to, toId, false));
    }

    private Map<String, List<String>> check(String... plugins) {
        return WiringCheck.check(
                List.of(plugins), key -> Optional.ofNullable(descriptors.get(key)), new Wiring<>(links)
        );
    }

    private void tapes() {
        plugin("Tape A", "device", "provides:\n  - context: " + DEVICE + "\n");
        plugin("Tape B", "device", "provides:\n  - context: " + DEVICE + "\n");
    }

    @Test
    public void testMissingContextIsReportedUnlessOptional() {
        plugin("CPU", "cpu", "requires:\n"
                + "  - context: " + MEMORY + "\n    label: Operating memory\n"
                + "  - context: " + DEVICE + "\n    optional: true\n");

        assertEquals(Map.of("CPU", List.of("Operating memory is not connected")), check("CPU"));
    }

    @Test
    public void testContextIsFoundOnlyInTheDirectionOfTheConnection() {
        plugin("CPU", "cpu", "requires:\n  - context: " + MEMORY + "\n");
        plugin("Memory", "memory", "provides:\n  - context: " + MEMORY + "\n");
        link("Memory", DEFAULT, "CPU", DEFAULT);

        assertEquals(Map.of("CPU", List.of("MemoryContext is not connected")), check("CPU", "Memory"));

        links.clear();
        link("CPU", DEFAULT, "Memory", DEFAULT);
        assertTrue(check("CPU", "Memory").isEmpty());
    }

    @Test
    public void testConnectionIdsTellSameContextsApart() {
        plugin("CPU", "cpu", "requires:\n"
                + "  - context: " + DEVICE + "\n    id: input\n    label: Input tape\n"
                + "  - context: " + DEVICE + "\n    id: output\n");
        tapes();
        link("CPU", DEFAULT, "Tape A", DEFAULT);
        link("CPU", DEFAULT, "Tape B", DEFAULT);

        assertEquals(
                Map.of("CPU", List.of("Input tape is not connected", "DeviceContext 'output' is not connected")),
                check("CPU", "Tape A", "Tape B")
        );

        links.clear();
        link("CPU", "output", "Tape A", DEFAULT);
        link("CPU", "input", "Tape B", DEFAULT);
        assertTrue(check("CPU", "Tape A", "Tape B").isEmpty());
    }

    @Test
    public void testContextFoundTwiceIsReportedEvenIfOptional() {
        plugin("CPU", "cpu", "requires:\n  - context: " + DEVICE + "\n    optional: true\n");
        tapes();
        link("CPU", DEFAULT, "Tape A", DEFAULT);
        link("CPU", DEFAULT, "Tape B", DEFAULT);

        assertEquals(
                Map.of("CPU", List.of(
                        "DeviceContext is connected to 2 plugins: Tape A, Tape B. Set the connection IDs to choose one."
                )),
                check("CPU", "Tape A", "Tape B")
        );
    }

    @Test
    public void testDifferentCellTypeIsReported() {
        plugin("CPU", "cpu", "requires:\n  - context: " + MEMORY + "\n    cellType: java.lang.Byte\n");
        plugin("Memory", "memory", "provides:\n  - context: " + MEMORY + "\n    cellType: java.lang.Short\n");
        link("CPU", DEFAULT, "Memory", DEFAULT);

        assertEquals(
                Map.of("CPU", List.of("MemoryContext needs cells of type Byte, but Memory has Short")),
                check("CPU", "Memory")
        );
    }

    @Test
    public void testMissingContextIsNotReportedIfAConnectedPluginIsUnknown() {
        plugin("CPU", "cpu", "requires:\n  - context: " + MEMORY + "\n");
        link("CPU", DEFAULT, "Broken", DEFAULT);

        assertTrue(check("CPU", "Broken").isEmpty());
    }
}
