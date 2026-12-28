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
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class PluginNamesTest {
    private static final String TAPE_CONTEXT = "test.TapeContext";
    private static final PluginDescriptor CPU = PluginDescriptor.parse(
            "type: cpu\npluginClass: test.Plugin\ntitle: CPU\nversion: 1.0.0\nrequires:\n"
                    + "  - {context: " + TAPE_CONTEXT + ", id: input, label: Input tape}\n"
                    + "  - {context: " + TAPE_CONTEXT + ", id: output}\n",
            "cpu"
    );
    private static final PluginDescriptor TAPE = PluginDescriptor.parse(
            "type: device\npluginClass: test.Plugin\ntitle: Tape\nversion: 1.0.0\ncategory: storage\nprovides:\n"
                    + "  - {context: " + TAPE_CONTEXT + "}\n",
            "tape"
    );
    private static final PluginDescriptor TERMINAL = PluginDescriptor.parse(
            "type: device\npluginClass: test.Plugin\ntitle: Terminal\nversion: 1.0.0\ncategory: display\n", "terminal"
    );

    @Test
    public void testPluginsWithTheSameTitleAreNamedByTheirRoles() {
        Map<String, String> names = PluginNames.of(plugins("tape-1", "tape-2", "tape-3"), List.of(
                PluginConnection.create("tape-1", "cpu", true, List.of(), "default", "input"),
                PluginConnection.create("cpu", "tape-2", false, List.of(), "output", "default"),
                PluginConnection.create("cpu", "terminal", false, List.of(), "input", "default"),
                PluginConnection.create("tape-3", "cpu", false, List.of(), "default", "input")
        ));

        assertEquals("CPU", names.get("cpu"));
        assertEquals("Terminal", names.get("terminal"));
        assertEquals("Tape (Input tape)", names.get("tape-1"));
        assertEquals("Tape (output)", names.get("tape-2"));
        assertEquals("Tape", names.get("tape-3"));
    }

    @Test
    public void testPluginsWithTheSameNameAreNumbered() {
        Map<String, String> names = PluginNames.of(plugins("tape-1", "tape-2"), List.of(
                PluginConnection.create("cpu", "tape-1", false, List.of()),
                PluginConnection.create("cpu", "tape-2", false, List.of())
        ));

        assertEquals("Tape #1", names.get("tape-1"));
        assertEquals("Tape #2", names.get("tape-2"));
    }

    private static Map<String, PluginDescriptor> plugins(String... tapes) {
        Map<String, PluginDescriptor> plugins = new LinkedHashMap<>();
        plugins.put("cpu", CPU);
        plugins.put("terminal", TERMINAL);
        for (String tape : tapes) {
            plugins.put(tape, TAPE);
        }
        return plugins;
    }
}
