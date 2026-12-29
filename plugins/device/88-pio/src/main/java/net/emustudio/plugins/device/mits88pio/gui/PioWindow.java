/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio.gui;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.NumberField;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.mits88pio.PioBoard;
import net.emustudio.plugins.device.mits88pio.PioSettings;
import net.emustudio.plugins.device.mits88pio.PioUnit;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Window of the board: flags, registers and pins. With 88-PIO, the user can act as the connected device.
 */
public final class PioWindow {
    private static final int WIDE_GAP = 16;

    private final Window window;
    private final Runnable content;
    private final Runnable update;

    private PioWindow(Window window, Runnable content) {
        this.window = window;
        this.content = content;
        this.update = () -> {
            if (window.isOpen()) {
                content.run();
            }
        };
    }

    public static PioWindow of(GUI gui, PioUnit unit, PioSettings settings) {
        Window window = gui.window("MITS 88-PIO");
        showConnection(window, settings, 2);

        Section flags = window.section("Status");
        Panel readyRow = flags.row();
        Lamp outputReady = readyRow.lamp("Output device ready (D0)");
        Lamp inputReady = readyRow.lamp("Input ready (D1)");
        Panel interruptRow = flags.row();
        Lamp outputInterrupts = interruptRow.lamp("Output interrupts enabled");
        Lamp inputInterrupts = interruptRow.lamp("Input interrupts enabled");

        Section latches = window.section("Latches");
        TextField input = valueField(latches, "Input");
        TextField output = valueField(latches, "Output");

        Section device = window.section("Connected device");
        Panel inputRow = device.row();
        NumberField inputByte = inputRow.numberField("Input byte", 0, 255).format(value -> Numbers.formatHex(value, 8));
        inputRow.button("Strobe input", () -> unit.strobeInput((int) inputByte.getValue()))
                .tooltip("Writes the byte to the input latch, as a connected device would do");
        Toggle ready = device.toggle("Output device ready").onChange(unit::setOutputReady);

        PioWindow pioWindow = new PioWindow(window, () -> {
            int status = unit.getStatus();
            int enables = unit.getInterruptEnables();
            outputReady.on((status & PioUnit.OUTPUT_READY) != 0);
            inputReady.on((status & PioUnit.INPUT_READY) != 0);
            outputInterrupts.on((enables & PioUnit.OUTPUT_READY) != 0);
            inputInterrupts.on((enables & PioUnit.INPUT_READY) != 0);
            ready.on((status & PioUnit.OUTPUT_READY) != 0);
            input.text(formatValue(unit.getInputLatch()));
            output.text(formatValue(unit.getOutputLatch()));
        });
        unit.setChangeListener(pioWindow.update);
        return pioWindow;
    }

    public static PioWindow of(GUI gui, PioBoard board, PioSettings settings) {
        Window window = gui.window("MITS 88-4PIO");
        Panel connection = window.row().gap(WIDE_GAP);
        Label device = connection.label("").style(Style.BOLD);
        connection.label("Ports " + formatPorts(settings, board.getPortCount()) + ", interrupt RST "
                + settings.getInterruptVector()).style(Style.MUTED);

        Panel overview = window.section("Channels").grid(6);
        for (String title : List.of("Channel", "Ports", "Control", "Input", "Output", "Interrupt")) {
            overview.label(title).style(Style.MUTED);
        }
        List<ChannelRow> rows = new ArrayList<>();
        for (int channel = 0; channel < board.getChannelCount(); channel++) {
            rows.add(new ChannelRow(overview, channel, settings.getBasePort() + channel * 2));
        }
        ChannelDetail detail = new ChannelDetail(window.section(""));

        AtomicInteger selected = new AtomicInteger();
        PioWindow pioWindow = new PioWindow(window, () -> {
            device.text(board.getPeripheralTitle().orElse("No device connected"));
            rows.forEach(row -> row.update(board));
            detail.update(board, selected.get());
        });
        for (ChannelRow row : rows) {
            row.select.on(row.channel == selected.get()).onChange(on -> {
                selected.set(row.channel);
                rows.forEach(other -> other.select.on(other == row));
                pioWindow.update.run();
            });
        }
        board.setChangeListener(pioWindow.update);
        return pioWindow;
    }

    public void show() {
        content.run(); // before the window computes its size
        window.show();
        update.run();
    }

    private static void showConnection(Window window, PioSettings settings, int portCount) {
        Section connection = window.section("Connection");
        connection.textField("CPU ports").editable(false).text(formatPorts(settings, portCount));
        connection.textField("Interrupt").editable(false).text("RST " + settings.getInterruptVector());
    }

    private static String formatPorts(PioSettings settings, int portCount) {
        int port = settings.getBasePort();
        return Numbers.formatHex(port, 8) + " - " + Numbers.formatHex(port + portCount - 1, 8);
    }

    private static TextField valueField(Section section, String label) {
        return section.textField(label).length(17).editable(false);
    }

    private static String formatValue(int value) {
        return Numbers.formatHex(value, 8) + "  " + Numbers.formatBinary(value, 8, 4);
    }

    private static String formatChannel(int channel) {
        return "PIA " + (channel / 2 + 1) + ((channel & 1) == 0 ? ", side A" : ", side B");
    }

    /**
     * One line of the overview. Its button selects the channel shown in the detail.
     */
    private static final class ChannelRow {
        private final int channel;
        private final Toggle select;
        private final Label control;
        private final Label input;
        private final Label output;
        private final Lamp interrupt;

        private ChannelRow(Panel overview, int channel, int controlPort) {
            this.channel = channel;
            this.select = overview.toggleButton(formatChannel(channel)).tooltip("Shows details of the channel below");
            overview.label(Numbers.formatHex(controlPort, 8) + ", " + Numbers.formatHex(controlPort + 1, 8))
                    .style(Style.MONOSPACE)
                    .tooltip("Control register, data register");
            this.control = overview.label("").style(Style.MONOSPACE);
            this.input = overview.label("").style(Style.MONOSPACE);
            this.output = overview.label("").style(Style.MONOSPACE);
            this.interrupt = overview.lamp("").tooltip("The channel requests an interrupt");
        }

        private void update(PioBoard board) {
            int value = board.getControl(channel);
            control.text(Numbers.formatHex(value, 8));
            input.text(Numbers.formatHex(board.getInputPins(channel), 8));
            output.text(Numbers.formatHex(board.getOutputPins(channel), 8));
            interrupt.on(new ControlRegister(value).isInterruptRequested());
        }
    }

    /**
     * Control register and pins of the selected channel.
     */
    private static final class ChannelDetail {
        private final Section section;
        private final Label control;
        private final Label selectedRegister;
        private final Lamp line1Flag;
        private final Lamp line1Interrupt;
        private final Label line1Mode;
        private final Lamp line2Flag;
        private final Lamp line2Interrupt;
        private final Label line2Mode;
        private final Label input;
        private final Label output;
        private final Label direction;

        private ChannelDetail(Section section) {
            this.section = section;
            this.control = valueLabel(section.row("Control register"));
            this.selectedRegister = section.row("Data port accesses").label("");
            Panel line1 = section.row("Line C1").gap(WIDE_GAP);
            this.line1Flag = line1.lamp("Flag (D7)");
            this.line1Interrupt = line1.lamp("Interrupt enabled (D0)");
            this.line1Mode = line1.label("").style(Style.MUTED);
            Panel line2 = section.row("Line C2").gap(WIDE_GAP);
            this.line2Flag = line2.lamp("Flag (D6)");
            this.line2Interrupt = line2.lamp("Interrupt enabled (D3)");
            this.line2Mode = line2.label("").style(Style.MUTED);
            this.input = valueLabel(section.row("Input pins"));
            this.output = valueLabel(section.row("Output pins"));
            Panel directionRow = section.row("Direction").gap(WIDE_GAP);
            this.direction = valueLabel(directionRow);
            directionRow.label("1 = output, 0 = input").style(Style.MUTED);
        }

        private void update(PioBoard board, int channel) {
            int value = board.getControl(channel);
            ControlRegister register = new ControlRegister(value);
            section.title(formatChannel(channel));
            control.text(formatValue(value));
            selectedRegister.text(register.isDataSelected() ? "Data register (D2 = 1)" : "Direction register (D2 = 0)");
            line1Flag.on(register.isLine1Flag());
            line1Interrupt.on(register.isLine1InterruptEnabled());
            line1Mode.text(register.getLine1Mode());
            line2Flag.on(register.isLine2Flag()).visible(!register.isLine2Output());
            line2Interrupt.on(register.isLine2InterruptEnabled()).visible(!register.isLine2Output());
            line2Mode.text(register.getLine2Mode());
            input.text(formatValue(board.getInputPins(channel)));
            output.text(formatValue(board.getOutputPins(channel)));
            direction.text(formatValue(board.getOutputMask(channel)));
        }

        private static Label valueLabel(Panel row) {
            return row.label("").style(Style.MONOSPACE);
        }
    }
}
