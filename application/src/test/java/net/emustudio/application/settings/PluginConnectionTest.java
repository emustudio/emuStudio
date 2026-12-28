/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class PluginConnectionTest {

    @Test
    public void testDefaultIdsAreNotWritten() {
        PluginConnection connection = PluginConnection.create("a", "b", false, List.of(), "default", "output");

        assertFalse(connection.getConfig().contains("from_port"));
        assertEquals("output", connection.getConfig().get("to_port"));
        assertEquals("default", connection.getFromPort());
        assertEquals("output", connection.getToPort());
    }

    @Test
    public void testIdsMustFollowTheRule() {
        assertTrue(PluginConnection.isValidId("tape-2"));
        assertTrue(PluginConnection.isValidId("a234567890123456789012345678901b"));
        assertFalse(PluginConnection.isValidId("a234567890123456789012345678901bc"));
        assertFalse(PluginConnection.isValidId("2tape"));
        assertFalse(PluginConnection.isValidId("Tape"));
        assertFalse(PluginConnection.isValidId(""));
        assertThrows(IllegalArgumentException.class, () -> PluginConnection.create("a", "b", false, List.of(), "x y", "default"));
    }

    @Test
    public void testInvalidIdInConfigurationIsRejected() {
        Config config = PluginConnection.create("a", "b", true, List.of()).getConfig();
        config.set("from_port", "In");
        config.set("to_port", 5);

        PluginConnection connection = new PluginConnection(config);
        assertThrows(IllegalArgumentException.class, connection::getFromPort);
        assertThrows(IllegalArgumentException.class, connection::getToPort);
    }
}
