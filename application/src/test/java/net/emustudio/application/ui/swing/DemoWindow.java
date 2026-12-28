/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.Progress;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.Tabs;
import net.emustudio.emulib.ui.TextArea;
import net.emustudio.emulib.ui.TextAttributes;
import net.emustudio.emulib.ui.TextScreen;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;

import javax.swing.*;
import java.util.List;
import java.util.Set;

/**
 * A window with every widget, as a plugin would make it. Run {@link #main(String[])} to look at it.
 */
public final class DemoWindow {
    private static final int SCREEN_WIDTH = 64;
    private static final int SCREEN_HEIGHT = 48;

    private DemoWindow() {
    }

    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> GuiUtils.setupLookAndFeel(
                new AppSettings(Config.inMemory(), RunMode.GUI)
        ));
        PluginWindows windows = new PluginWindows(new SwingDisplay());
        Window window = build(windows);
        window.show();
        windows.awaitClosed();
        System.exit(0);
    }

    /**
     * Describes the demo window.
     *
     * @param gui GUI of emuStudio
     * @return window, not shown yet
     */
    public static Window build(GUI gui) {
        return build(gui, true);
    }

    /**
     * Describes the demo window.
     *
     * @param gui    GUI of emuStudio
     * @param pixels true to add a pixel screen, which terminals cannot show
     * @return window, not shown yet
     */
    public static Window build(GUI gui, boolean pixels) {
        Window window = gui.window("Widgets");
        Toolbar toolbar = window.toolbar();
        TextArea log = window.textArea();

        toolbar.button("Reset", () -> log.append("Reset\n")).shortcut(Key.of(Key.Code.R).withCtrl());
        toolbar.toggle("Fast").onChange(on -> log.append("Fast: " + on + "\n"));
        toolbar.separator();
        toolbar.choice("Speed", List.of("1 MHz", "2 MHz", "4 MHz")).onChange(s -> log.append("Speed " + s + "\n"));
        toolbar.space();
        toolbar.label("Ready").style(Style.MUTED);

        Tabs tabs = window.tabs();
        Panel controls = tabs.tab("Controls");
        Panel registers = controls.section("Registers").grid(2);
        registers.numberField("A", 0, 255).value(0x1F).format(v -> String.format("%02Xh", v));
        registers.numberField("B", 0, 255).value(7);
        registers.numberField("PC", 0, 0xFFFF).value(0x100).format(v -> String.format("%04Xh", v));
        registers.numberField("SP", 0, 0xFFFF).value(0xFFFE).format(v -> String.format("%04Xh", v));
        Panel lamps = controls.section("Status").row();
        Lamp running = lamps.lamp("Running").on(true);
        lamps.lamp("Halted");
        lamps.lamp("Error").on(true).style(Style.ERROR);
        controls.textField("Name").text("Altair 8800").onEnter(text -> log.append("Name " + text + "\n"));
        controls.textField("Short").length(4).tooltip("At most four characters\nas a hint");
        controls.choice("Port", List.of("COM1", "COM2", "/dev/ttyUSB0"));
        controls.slider("Volume", 0, 100).value(30).onChange(v -> running.on(v > 0));
        Progress progress = controls.progress("Loading").value(0.4).text("40 %");
        controls.progress("Waiting").unknown();
        Panel buttons = controls.row();
        buttons.button("Step", () -> progress.value(Math.random()));
        buttons.button("Disabled", () -> {
        }).enabled(false);
        buttons.label("Error text").style(Style.ERROR);
        buttons.label("Bold").style(Style.BOLD);
        buttons.label("Highlight").style(Style.HIGHLIGHT);

        Panel form = tabs.tab("Form").scroll().grow();
        form.image(DemoWindow.class.getResource("/net/emustudio/application/gui/icons/compiler.svg"));
        form.label("A longer text which is wrapped to more lines when it does not fit").wrap(40);
        form.comboField("Baud", List.of("9600", "19200")).text("300");
        form.choice("Drive", List.of("A", "B")).itemEnabled(drive -> !drive.equals("B")).itemTooltip(drive -> "Drive " + drive);
        Panel file = form.row("File");
        file.textField("").grow();
        file.button("Browse", () -> {
        }).primary();
        Panel pages = form.stack();
        pages.label("First page");
        pages.label("Second page").visible(false);

        Panel front = form.column().colors(0x232424, 0xF5EFE1).margin(15).gap(6);
        front.label("Switches").center();
        Panel switches = front.tiles(4);
        for (int bit = 3; bit >= 0; bit--) {
            switches.toggleButton(Integer.toString(bit)).on(bit == 2);
        }

        Panel data = tabs.tab("Data");
        Split split = data.splitRow().ratio(0.6).grow();
        split.first().table(new MemoryModel()).wholeRows().grow();
        split.second().listBox(List.of("first.asm", "second.asm", "third.asm"))
                .itemStyle(item -> item.startsWith("s") ? Set.of(Style.WARNING) : Set.of())
                .onOpen(item -> log.append("Open " + item + "\n")).grow();

        Panel screens = tabs.tab("Screens");
        TextScreen text = screens.textScreen(40, 8);
        text.put(0, 0, "Text screen", TextAttributes.DEFAULT.withEffects(TextAttributes.Effect.BOLD));
        text.put(0, 2, "Inverse", TextAttributes.DEFAULT.withEffects(TextAttributes.Effect.INVERSE));
        text.put(10, 2, "Underline", TextAttributes.DEFAULT.withEffects(TextAttributes.Effect.UNDERLINE));
        text.put(22, 2, "Red", TextAttributes.DEFAULT.withForeground(0xFF5555));
        text.put(28, 2, "Blink", TextAttributes.DEFAULT.withEffects(TextAttributes.Effect.BLINK));
        text.put(0, 4, "> ", TextAttributes.DEFAULT);
        text.cursor(2, 4);
        text.onKey(event -> {
            log.append("Screen key " + event.getKey() + "\n");
            return false;
        });
        if (pixels) {
            PixelScreen pixelScreen = screens.pixelScreen(SCREEN_WIDTH, SCREEN_HEIGHT);
            pixelScreen.draw(gradient());
        }

        log.append("Plugin started\n");
        return window;
    }

    private static int[] gradient() {
        int[] picture = new int[SCREEN_WIDTH * SCREEN_HEIGHT];
        for (int y = 0; y < SCREEN_HEIGHT; y++) {
            for (int x = 0; x < SCREEN_WIDTH; x++) {
                picture[y * SCREEN_WIDTH + x] = ((x * 4) << 16) | ((y * 5) << 8) | 0x80;
            }
        }
        return picture;
    }

    private static final class MemoryModel implements TableModel {
        private final int[] memory = new int[256];

        @Override
        public int getRowCount() {
            return memory.length / 8;
        }

        @Override
        public int getColumnCount() {
            return 9;
        }

        @Override
        public String getColumnName(int column) {
            return (column == 0) ? "Address" : Integer.toString(column - 1);
        }

        @Override
        public int getColumnLength(int column) {
            return (column == 0) ? 5 : 2;
        }

        @Override
        public String getText(int row, int column) {
            return (column == 0)
                    ? String.format("%04X", row * 8)
                    : String.format("%02X", memory[row * 8 + column - 1]);
        }

        @Override
        public Set<Style> getStyle(int row, int column) {
            return (column == 0) ? Set.of(Style.MUTED) : (row == 2 && column == 3) ? Set.of(Style.HIGHLIGHT) : Set.of();
        }

        @Override
        public boolean isEditable(int row, int column) {
            return column > 0;
        }

        @Override
        public void setText(int row, int column, String text) {
            try {
                int value = Integer.parseInt(text.trim(), 16);
                if (value < 0 || value > 255) {
                    throw new IllegalArgumentException("A byte is between 00 and FF");
                }
                memory[row * 8 + column - 1] = value;
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Not a hexadecimal number: " + text);
            }
        }
    }
}
