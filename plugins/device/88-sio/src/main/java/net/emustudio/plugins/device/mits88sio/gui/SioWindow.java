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
package net.emustudio.plugins.device.mits88sio.gui;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.mits88sio.SioSettings;
import net.emustudio.plugins.device.mits88sio.UART;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Window of the board: the status, the received byte, the ports and options which take effect at once.
 */
public class SioWindow {
    private static final List<Integer> VECTORS = List.of(0, 1, 2, 3, 4, 5, 6, 7);

    private final UART uart;
    private final Window window;
    private final TextField status;
    private final Lamp inputReady;
    private final Lamp transmitterEmpty;
    private final TextField receivedHex;
    private final TextField receivedChar;
    private final Lamp inputInterrupts;
    private final Lamp outputInterrupts;

    public SioWindow(GUI gui, String title, UART uart, SioSettings settings) {
        this.uart = Objects.requireNonNull(uart);
        this.window = gui.window(title);

        Section statusSection = window.section("Status");
        Panel statusRow = statusSection.row();
        status = statusRow.textField("Status").length(5).editable(false);
        inputReady = statusRow.lamp("Input ready (D0, D5)");
        transmitterEmpty = statusRow.lamp("Transmitter empty (D1)");
        Panel interruptRow = statusSection.row();
        inputInterrupts = interruptRow.lamp("Input interrupts enabled");
        outputInterrupts = interruptRow.lamp("Output interrupts enabled");
        Panel receivedRow = statusSection.row();
        receivedHex = receivedRow.textField("Received byte").length(5).editable(false);
        receivedChar = receivedRow.textField("Char").length(2).editable(false);
        receivedRow.button("Clear buffer", uart::clearReceived).tooltip("Discards the received byte");

        Section connection = window.section("Connection");
        connection.textField("Status ports").editable(false).text(SioSettings.formatPorts(settings.getStatusPorts()));
        connection.textField("Data ports").editable(false).text(SioSettings.formatPorts(settings.getDataPorts()));
        connection.textField("Control register").editable(false)
                .text(settings.uses2SioControlRegister() ? "88-2SIO (6850 ACIA)" : "bit 0 input, bit 1 output interrupts");
        connection.lamp("Terminal attached").on(uart.isTerminalAttached());

        Section options = window.section("Options");
        options.toggle("Clear bit 8 of input").on(settings.isClearInputBit8()).onChange(settings::setClearInputBit8);
        options.toggle("Clear bit 8 of output").on(settings.isClearOutputBit8()).onChange(settings::setClearOutputBit8);
        options.toggle("Input to upper case").on(settings.isInputToUpperCase()).onChange(settings::setInputToUpperCase);
        mapChoice(options, "Map DEL (0x7F) to", settings.getMapDeleteChar()).onChange(settings::setMapDeleteChar);
        mapChoice(options, "Map BS (0x08) to", settings.getMapBackspaceChar()).onChange(settings::setMapBackspaceChar);
        options.toggle("Interrupts supported").on(settings.isInterruptsSupported()).onChange(settings::setInterruptsSupported);
        vectorChoice(options, "Input interrupt", settings.getInputInterruptVector())
                .onChange(settings::setInputInterruptVector);
        vectorChoice(options, "Output interrupt", settings.getOutputInterruptVector())
                .onChange(settings::setOutputInterruptVector);

        uart.setChangeListener(this::update);
        update();
    }

    public void show() {
        window.show();
    }

    private void update() {
        int value = uart.getStatus() & 0xFF;
        status.text(Numbers.formatHex(value, 8));
        inputReady.on((value & UART.INPUT_DEVICE_READY) != 0);
        transmitterEmpty.on((value & UART.TRANSMITTER_EMPTY) != 0);
        inputInterrupts.on(uart.isInputInterruptEnabled());
        outputInterrupts.on(uart.isOutputInterruptEnabled());
        int data = uart.getReceivedData();
        receivedHex.text(data < 0 ? "none" : Numbers.formatHex(data, 8));
        receivedChar.text(data < 0 ? "" : Numbers.formatChar(data));
    }

    private static Choice<SioSettings.MapChar> mapChoice(Section section, String label, SioSettings.MapChar selected) {
        return section.choice(label, Arrays.asList(SioSettings.MapChar.values()))
                .format(SioSettings.MapChar::getName)
                .select(selected);
    }

    private static Choice<Integer> vectorChoice(Section section, String label, int selected) {
        return section.choice(label, VECTORS)
                .format(vector -> "RST " + vector)
                .select(selected);
    }
}
