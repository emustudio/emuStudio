/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.settings;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.ui.ChoiceWidget;
import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.NoGuiDialogsImpl;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.TextFieldWidget;
import net.emustudio.application.ui.ToggleWidget;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.TextField;
import org.junit.Test;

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
        SettingsPage page = createPage();

        assertEquals("hello", text(page, "text").getText());
        assertEquals(9600L, page.getField("baud").getValue());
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

        SettingsPage page = createPage();

        assertEquals("7", text(page, "count").getText());
        assertEquals(300L, page.getField("baud").getValue());
        assertEquals(List.of(Path.of("x.dsk")), page.getField("disks").getValue());
    }

    @Test
    public void testEveryTypeIsEditedAndSaved() {
        SettingsPage page = createPage();

        type(page, "text", "hi");
        type(page, "count", "42");
        type(page, "ratio", "2.5");
        ((ToggleWidget) ((SettingField.SwitchField) page.getField("enabled")).getToggle()).userChanged(true);
        Choice<Optional<Object>> baud = ((SettingField.ChoiceField) page.getField("baud")).getChoice();
        ((ChoiceWidget<Optional<Object>>) baud).userSelected(((ChoiceWidget<Optional<Object>>) baud).getItems().indexOf(Optional.of(300L)));
        type(page, "image", "rom.bin");
        type(page, "folder", "disks");
        type(page, "date", "1975-01-31");
        type(page, "time", "23:59:59");
        type(page, "moment", "1975-01-31T23:59:59");
        type(page, "stamp", "1975-01-31T23:59:59+01:00");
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
        SettingsPage page = createPage();
        type(page, "count", "many");
        type(page, "date", "31. 1. 1975");

        assertTrue(page.hasErrors());
        assertEquals(Optional.of("Enter a whole number"), page.getError("count"));
        assertTrue(page.getError("date").orElseThrow().startsWith("Enter a value such as 1975-01-31"));
        assertEquals(Optional.empty(), page.getError("text"));
        assertThrows(IllegalArgumentException.class, page::save);

        type(page, "count", "3");
        type(page, "date", "");
        assertFalse(page.hasErrors());
    }

    @Test
    public void testEmptyFieldRemovesTheValue() {
        settings.set("count", 7L);
        SettingsPage page = createPage();

        type(page, "count", " ");
        page.save();

        assertFalse(config.contains("count"));
    }

    @Test
    public void testUndeclaredSettingsAreKept() {
        config.set("old", "value");

        createPage().save();

        assertEquals("value", config.get("old"));
    }

    private SettingsPage createPage() {
        GUI gui = new PluginWindows(Display.NONE);
        return new SettingsPage(gui.panel(), DESCRIPTOR, settings, gui, new NoGuiDialogsImpl());
    }

    private static TextField text(SettingsPage page, String name) {
        SettingField field = page.getField(name);
        return (field instanceof SettingField.PathField)
                ? ((SettingField.PathField) field).getTextField()
                : ((SettingField.ValueField) field).getTextField();
    }

    private static void type(SettingsPage page, String name, String text) {
        ((TextFieldWidget) text(page, name)).userEdited(text);
    }
}
