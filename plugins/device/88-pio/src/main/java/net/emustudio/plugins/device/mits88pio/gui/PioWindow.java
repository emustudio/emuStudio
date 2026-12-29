/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio.gui;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.NumberField;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.mits88pio.PioBoard;
import net.emustudio.plugins.device.mits88pio.PioSettings;
import net.emustudio.plugins.device.mits88pio.PioUnit;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Window of the board: flags, registers and pins. With 88-PIO, the user can act as the connected device.
 */
public final class PioWindow {
    private final Window window;
    private final Runnable update;

    private PioWindow(Window window, Runnable update) {
        this.window = window;
        this.update = () -> {
            if (window.isOpen()) {
                update.run();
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
        TextField device = showConnection(window, settings, board.getPortCount()).textField("Device").editable(false);

        List<Integer> channels = IntStream.range(0, board.getChannelCount()).boxed().collect(Collectors.toList());
        Choice<Integer> channelChoice = window.choice("Channel", channels)
                .format(channel -> "PIA " + (channel / 2 + 1) + ((channel & 1) == 0 ? ", side A" : ", side B"))
                .select(0);

        Section control = window.section("Control register");
        TextField controlValue = valueField(control, "Value");
        Lamp c1 = control.lamp("C1 interrupt flag");
        Lamp c2 = control.lamp("C2 interrupt flag");
        Lamp dataSelected = control.lamp("Data register selected (otherwise data direction)");
        Lamp interrupt = control.lamp("Interrupt requested");

        Section pins = window.section("Pins");
        TextField input = valueField(pins, "Input");
        TextField output = valueField(pins, "Output");
        TextField direction = valueField(pins, "Direction").tooltip("1 = output, 0 = input");

        PioWindow pioWindow = new PioWindow(window, () -> {
            int channel = channelChoice.getSelected().orElse(0);
            int value = board.getControl(channel);
            device.text(board.getPeripheralTitle().orElse("none"));
            controlValue.text(formatValue(value));
            c1.on((value & 0x80) != 0);
            c2.on((value & 0x40) != 0);
            dataSelected.on((value & 4) != 0);
            interrupt.on((value & 0x81) == 0x81 || (value & 0x48) == 0x48);
            input.text(formatValue(board.getInputPins(channel)));
            output.text(formatValue(board.getOutputPins(channel)));
            direction.text(formatValue(board.getOutputMask(channel)));
        });
        channelChoice.onChange(channel -> pioWindow.update.run());
        board.setChangeListener(pioWindow.update);
        return pioWindow;
    }

    public void show() {
        window.show();
        update.run();
    }

    private static Section showConnection(Window window, PioSettings settings, int portCount) {
        Section connection = window.section("Connection");
        int port = settings.getBasePort();
        connection.textField("CPU ports").editable(false)
                .text(Numbers.formatHex(port, 8) + " - " + Numbers.formatHex(port + portCount - 1, 8));
        connection.textField("Interrupt").editable(false).text("RST " + settings.getInterruptVector());
        return connection;
    }

    private static TextField valueField(Section section, String label) {
        return section.textField(label).length(17).editable(false);
    }

    private static String formatValue(int value) {
        return Numbers.formatHex(value, 8) + "  " + Numbers.formatBinary(value, 8, 4);
    }
}
