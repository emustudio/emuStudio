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
package net.emustudio.application.gui.settings;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.settings.PluginSettingsImpl;
import org.junit.Test;

import javax.swing.*;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static net.emustudio.application.settings.PluginSettingsImplTest.DESCRIPTOR;
import static org.junit.Assert.*;

public class SettingsPageTest {
    private final Config config = Config.inMemory();
    private final PluginSettingsImpl settings = new PluginSettingsImpl(DESCRIPTOR, config);

    @Test
    public void testDefaultsAreShownAndSaved() {
        SettingsPage page = new SettingsPage(DESCRIPTOR, settings);

        assertEquals("hello", text(page, "text").getText());
        assertEquals(9600L, combo(page, "baud").getSelectedItem());
        page.save();

        assertEquals(Optional.of("hello"), settings.get("text", String.class));
        assertEquals(Optional.of(9600L), settings.get("baud", Long.class));
        assertEquals(Optional.of(List.of(Path.of("a.dsk"), Path.of("b.dsk"))), settings.getList("disks", Path.class));
        assertEquals(Optional.of(false), settings.get("enabled", Boolean.class));
        assertEquals(Optional.empty(), settings.get("count", Long.class));
    }

    @Test
    public void testStoredValuesAreShown() {
        settings.set("count", 7L);
        settings.set("baud", 300L);
        settings.set("disks", List.of(Path.of("x.dsk")));

        SettingsPage page = new SettingsPage(DESCRIPTOR, settings);

        assertEquals("7", text(page, "count").getText());
        assertEquals(300L, combo(page, "baud").getSelectedItem());
        assertEquals(List.of(Path.of("x.dsk")), page.getField("disks").getValue());
    }

    @Test
    public void testEveryTypeIsEditedAndSaved() {
        SettingsPage page = new SettingsPage(DESCRIPTOR, settings);

        text(page, "text").setText("hi");
        text(page, "count").setText("42");
        text(page, "ratio").setText("2.5");
        ((JCheckBox) page.getField("enabled").getComponent()).setSelected(true);
        combo(page, "baud").setSelectedItem(300L);
        ((SettingField.PathField) page.getField("image")).getTextField().setText("rom.bin");
        ((SettingField.PathField) page.getField("folder")).getTextField().setText("disks");
        text(page, "date").setText("1975-01-31");
        text(page, "time").setText("23:59:59");
        text(page, "moment").setText("1975-01-31T23:59:59");
        text(page, "stamp").setText("1975-01-31T23:59:59+01:00");
        SettingField.ListField disks = (SettingField.ListField) page.getField("disks");
        disks.addItem(Path.of("c.dsk"));
        disks.moveSelected(-1);
        disks.select(0);
        disks.removeSelected();

        assertFalse(page.hasErrors());
        page.save();

        assertEquals(Optional.of("hi"), settings.get("text", String.class));
        assertEquals(Optional.of(42L), settings.get("count", Long.class));
        assertEquals(Optional.of(2.5), settings.get("ratio", Double.class));
        assertEquals(Optional.of(true), settings.get("enabled", Boolean.class));
        assertEquals(Optional.of(300L), settings.get("baud", Long.class));
        assertEquals(Optional.of(Path.of("rom.bin")), settings.get("image", Path.class));
        assertEquals(Optional.of(Path.of("disks")), settings.get("folder", Path.class));
        assertEquals(Optional.of(LocalDate.of(1975, 1, 31)), settings.get("date", LocalDate.class));
        assertEquals(Optional.of(LocalTime.of(23, 59, 59)), settings.get("time", LocalTime.class));
        assertEquals(Optional.of(LocalDateTime.of(1975, 1, 31, 23, 59, 59)), settings.get("moment", LocalDateTime.class));
        assertEquals(
                Optional.of(OffsetDateTime.of(1975, 1, 31, 23, 59, 59, 0, ZoneOffset.ofHours(1))),
                settings.get("stamp", OffsetDateTime.class)
        );
        assertEquals(Optional.of(List.of(Path.of("c.dsk"), Path.of("b.dsk"))), settings.getList("disks", Path.class));
    }

    @Test
    public void testInvalidInputIsExplainedAndNotSaved() {
        SettingsPage page = new SettingsPage(DESCRIPTOR, settings);
        text(page, "count").setText("many");
        text(page, "date").setText("31. 1. 1975");

        assertTrue(page.hasErrors());
        assertEquals(Optional.of("Enter a whole number"), page.getError("count"));
        assertTrue(page.getError("date").orElseThrow().startsWith("Enter a value such as 1975-01-31"));
        assertEquals(Optional.empty(), page.getError("text"));
        assertThrows(IllegalArgumentException.class, page::save);

        text(page, "count").setText("3");
        text(page, "date").setText("");
        assertFalse(page.hasErrors());
    }

    @Test
    public void testEmptyFieldRemovesTheValue() {
        settings.set("count", 7L);
        SettingsPage page = new SettingsPage(DESCRIPTOR, settings);

        text(page, "count").setText(" ");
        page.save();

        assertFalse(config.contains("count"));
    }

    @Test
    public void testUndeclaredSettingsAreKept() {
        config.set("old", "value");

        new SettingsPage(DESCRIPTOR, settings).save();

        assertEquals("value", config.get("old"));
    }

    private static JTextField text(SettingsPage page, String name) {
        return (JTextField) page.getField(name).getComponent();
    }

    @SuppressWarnings("unchecked")
    private static JComboBox<Object> combo(SettingsPage page, String name) {
        return (JComboBox<Object>) page.getField(name).getComponent();
    }
}
