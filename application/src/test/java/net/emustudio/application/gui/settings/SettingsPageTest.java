/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.settings;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.settings.WindowOptions;
import net.emustudio.application.ui.AbstractContainer;
import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.ButtonWidget;
import net.emustudio.application.ui.ChoiceWidget;
import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.ListBoxWidget;
import net.emustudio.application.ui.NoGuiDialogsImpl;
import net.emustudio.application.ui.PanelWidget;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.TextFieldWidget;
import net.emustudio.application.ui.ToggleWidget;
import net.emustudio.emulib.plugin.PluginDescriptor;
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
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static net.emustudio.application.settings.PluginSettingsImplTest.DESCRIPTOR;
import static org.junit.Assert.*;

public class SettingsPageTest {
    private static final PluginDescriptor DRIVES = PluginDescriptor.parse(
            "type: cpu\npluginClass: test.Plugin\ntitle: Test\nversion: 1.0.0\nsettings:\n"
                    + "  - {name: images, label: Images, type: list, itemType: file, "
                    + "itemLabels: [Drive A, Drive B, Drive C, Drive D]}\n"
                    + "  - {name: sizes, label: Sizes, type: list, itemType: integer, "
                    + "itemLabels: [Drive A, Drive B, Drive C, Drive D]}\n",
            "test"
    );

    private static final PluginDescriptor PORTS = PluginDescriptor.parse(
            "type: device\ncategory: other\npluginClass: test.Plugin\ntitle: Test\nversion: 1.0.0\nsettings:\n"
                    + "  - {name: machine, label: Machine, type: string, choices: [A, B, Custom], default: A, "
                    + "presets: {A: {port: 0x10}, B: {port: 0x20, ports: [1, 2]}}}\n"
                    + "  - {name: port, label: Port, type: integer, min: 0, max: 255, format: hex, default: 0x10, "
                    + "section: Connection}\n"
                    + "  - {name: ports, label: More ports, type: list, itemType: integer, format: hex, "
                    + "section: Connection}\n"
                    + "  - {name: volume, label: Volume, type: integer, default: 5}\n",
            "test"
    );

    private final PluginSettingsImpl drives = new PluginSettingsImpl(DRIVES, Config.inMemory());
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
        select(page, "baud", 300L);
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
        assertEquals(Optional.of("Enter a whole number, such as 31, 0x1F, 1Fh or 0b11111"), page.getError("count"));
        assertTrue(page.getError("date").orElseThrow().startsWith("Enter a value such as 1975-01-31"));
        assertEquals(Optional.empty(), page.getError("text"));
        assertThrows(IllegalArgumentException.class, page::save);

        type(page, "count", "3");
        type(page, "date", "");
        assertFalse(page.hasErrors());
    }

    @Test
    public void testNumbersAreAcceptedInAllFormats() {
        SettingsPage page = createPage();

        for (String text : List.of("31", "0x1F", "1Fh", "0b11111", "37o", " 31 ")) {
            type(page, "count", text);
            assertEquals(text, 31L, page.getField("count").getValue());
        }
        type(page, "ratio", "0x10");
        assertEquals(16.0, page.getField("ratio").getValue());
    }

    @Test
    public void testHexadecimalNumberIsShownAndItsRangeIsChecked() {
        SettingsPage page = createPage(PORTS, new PluginSettingsImpl(PORTS, Config.inMemory()));
        assertEquals("0x10", text(page, "port").getText());

        type(page, "port", "0x100");

        assertEquals(Optional.of("Must be between 0x00 and 0xFF, but is 0x100"), page.getError("port"));
    }

    @Test
    public void testChoiceFillsInItsPreset() {
        PluginSettingsImpl ports = new PluginSettingsImpl(PORTS, Config.inMemory());
        SettingsPage page = createPage(PORTS, ports);
        type(page, "port", "wrong");

        select(page, "machine", "B");

        assertFalse(page.hasErrors());
        type(page, "port", "0x21");
        select(page, "machine", "Custom");
        page.save();
        assertEquals(Optional.of(0x21L), ports.get("port", Long.class));
        assertEquals(Optional.of(List.of(1L, 2L)), ports.getList("ports", Long.class));
    }

    @Test
    public void testSectionReturnsToItsDefaults() {
        PluginSettingsImpl ports = new PluginSettingsImpl(PORTS, Config.inMemory());
        ports.set("port", 0x30L);
        ports.set("ports", List.of(1L));
        ports.set("volume", 7L);
        PanelWidget panel = (PanelWidget) new PluginWindows(Display.NONE).panel();
        SettingsPage page = new SettingsPage(
                panel, PORTS, ports, Optional.empty(), new PluginWindows(Display.NONE), new NoGuiDialogsImpl()
        );

        findButton(panel, "Set default").userPressed();
        page.save();

        assertEquals(Optional.of(0x10L), ports.get("port", Long.class));
        assertEquals(Optional.of(List.of()), ports.getList("ports", Long.class));
        assertEquals("other sections stay", Optional.of(7L), ports.get("volume", Long.class));
    }

    @Test
    public void testWindowOptionsAreFoundAndSaved() {
        WindowOptions window = new WindowOptions(Config.inMemory());
        PanelWidget panel = (PanelWidget) new PluginWindows(Display.NONE).panel();
        SettingsPage page = new SettingsPage(
                panel, DESCRIPTOR, settings, Optional.of(window), new PluginWindows(Display.NONE), new NoGuiDialogsImpl()
        );
        assertTrue(page.search("", List.of("always", "top")));
        assertFalse(page.search("", List.of("always", "nonsense")));

        find(panel, ToggleWidget.class, toggle -> toggle.getText().equals("Always on top")).userChanged(true);
        page.save();

        assertTrue(window.isAlwaysOnTop());
        assertFalse(window.isShownAtStartup());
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

    @Test
    public void testClearingOrReplacingADriveKeepsTheOtherDrives() {
        drives.set("images", List.of(Path.of("a.dsk"), Path.of("b.dsk"), Path.of("c.dsk")));
        SettingsPage page = createPage(DRIVES, drives);
        SettingField.LabeledListField images = (SettingField.LabeledListField) page.getField("images");
        assertEquals(List.of("Drive A: a.dsk", "Drive B: b.dsk", "Drive C: c.dsk", "Drive D: "), rows(images));

        images.select(0);
        images.clearSelected();
        images.select(1);
        images.setSelected(Path.of("new.dsk"));

        assertEquals(List.of("Drive A: ", "Drive B: new.dsk", "Drive C: c.dsk", "Drive D: "), rows(images));
        page.save();
        assertEquals(
                Optional.of(List.of(Path.of(""), Path.of("new.dsk"), Path.of("c.dsk"))), drives.getList("images", Path.class)
        );
    }

    @Test
    public void testDriveAfterEmptyOnesIsSetAndMoved() {
        SettingsPage page = createPage(DRIVES, drives);
        SettingField.LabeledListField sizes = (SettingField.LabeledListField) page.getField("sizes");

        sizes.select(3);
        sizes.setSelected(256L);
        sizes.moveSelected(1);
        sizes.moveSelected(-1);
        page.save();

        assertEquals(Optional.of(List.of(0L, 0L, 256L)), drives.getList("sizes", Long.class));
        assertEquals(Optional.of(List.of()), drives.getList("images", Path.class));
    }

    @Test
    public void testItemsWithoutLabelAreKept() {
        List<Long> stored = List.of(1L, 2L, 3L, 4L, 5L);
        drives.set("sizes", stored);

        SettingsPage page = createPage(DRIVES, drives);

        assertEquals("Item 5: 5", rows((SettingField.LabeledListField) page.getField("sizes")).get(4));
        page.save();
        assertEquals(Optional.of(stored), drives.getList("sizes", Long.class));
    }

    private static List<String> rows(SettingField.LabeledListField field) {
        ListBoxWidget<Integer> list = (ListBoxWidget<Integer>) field.getList();
        return list.getItems().stream().map(list::format).collect(Collectors.toList());
    }

    private SettingsPage createPage() {
        return createPage(DESCRIPTOR, settings);
    }

    private static SettingsPage createPage(PluginDescriptor descriptor, PluginSettingsImpl settings) {
        GUI gui = new PluginWindows(Display.NONE);
        return new SettingsPage(gui.panel(), descriptor, settings, Optional.empty(), gui, new NoGuiDialogsImpl());
    }

    private static TextField text(SettingsPage page, String name) {
        SettingField field = page.getField(name);
        return (field instanceof SettingField.PathField)
                ? ((SettingField.PathField) field).getTextField()
                : ((SettingField.ValueField) field).getTextField();
    }

    private static void select(SettingsPage page, String name, Object value) {
        ChoiceWidget<Optional<Object>> choice = (ChoiceWidget<Optional<Object>>) ((SettingField.ChoiceField) page.getField(name)).getChoice();
        choice.userSelected(choice.getItems().indexOf(Optional.of(value)));
    }

    private static ButtonWidget findButton(AbstractWidget<?> parent, String text) {
        return find(parent, ButtonWidget.class, button -> button.getText().equals(text));
    }

    private static <T extends AbstractWidget<?>> T find(AbstractWidget<?> parent, Class<T> type, Predicate<T> condition) {
        return children(parent).filter(type::isInstance).map(type::cast).filter(condition).findFirst().orElseThrow();
    }

    private static Stream<AbstractWidget<?>> children(AbstractWidget<?> parent) {
        return (parent instanceof AbstractContainer)
                ? ((AbstractContainer<?>) parent).getChildren().stream()
                .flatMap(child -> Stream.concat(Stream.of(child), children(child)))
                : Stream.empty();
    }

    private static void type(SettingsPage page, String name, String text) {
        ((TextFieldWidget) text(page, name)).userEdited(text);
    }
}
