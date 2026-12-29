/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88sio.gui;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.Tabs;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.mits88sio.SioSettings;
import net.emustudio.plugins.device.mits88sio.UART;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Window of the board. One tab has the connection, the status and the received byte. The other one has options which take
 * effect at once.
 */
public class SioWindow {
    private static final List<Integer> VECTORS = List.of(0, 1, 2, 3, 4, 5, 6, 7);
    private static final String INTERRUPTS_TOOLTIP = "Set by the program in the control register";

    private final UART uart;
    private final Window window;
    private final TextField status;
    private final Lamp inputReady;
    private final Lamp transmitterEmpty;
    private final TextField received;
    private final Button clear;
    private final Lamp inputInterrupts;
    private final Lamp outputInterrupts;

    /**
     * Creates the window.
     *
     * @param gui             GUI of emuStudio
     * @param title           title of the window
     * @param connectedDevice title of the device connected to the board
     * @param uart            UART of the board
     * @param settings        settings of the board
     */
    public SioWindow(GUI gui, String title, String connectedDevice, UART uart, SioSettings settings) {
        this.uart = Objects.requireNonNull(uart);
        this.window = gui.window(title);

        Tabs tabs = window.tabs();
        Panel statusTab = tabs.tab("Status");
        Section connection = statusTab.section("Connection");
        connection.textField("Device").editable(false).text(connectedDevice);
        connection.textField("Status ports").editable(false).text(SioSettings.formatPorts(settings.getStatusPorts()));
        connection.textField("Data ports").editable(false).text(SioSettings.formatPorts(settings.getDataPorts()));
        connection.textField("Control register").editable(false)
                .text(settings.uses2SioControlRegister() ? "88-2SIO (6850 ACIA)" : "bit 0 input, bit 1 output interrupts");

        Panel registers = statusTab.section("Registers").grid(2);
        status = registers.textField("Status").length(5).editable(false);
        registers.label("");
        inputReady = registers.row("Input").lamp("Byte ready (D0, D5)");
        inputInterrupts = registers.lamp("Interrupts enabled").tooltip(INTERRUPTS_TOOLTIP);
        transmitterEmpty = registers.row("Output").lamp("Transmitter empty (D1)");
        outputInterrupts = registers.lamp("Interrupts enabled").tooltip(INTERRUPTS_TOOLTIP);
        received = registers.textField("Received byte").length(8).editable(false);
        clear = registers.button("Clear buffer", uart::clearReceived).tooltip("Discards the received byte");

        Panel optionsTab = tabs.tab("Options");
        Section characters = optionsTab.section("Characters");
        characters.toggle("Clear bit 8 of input").on(settings.isClearInputBit8()).onChange(settings::setClearInputBit8);
        characters.toggle("Clear bit 8 of output").on(settings.isClearOutputBit8()).onChange(settings::setClearOutputBit8);
        characters.toggle("Input to upper case").on(settings.isInputToUpperCase()).onChange(settings::setInputToUpperCase);
        mapChoice(characters, "Map DEL (0x7F) to", settings.getMapDeleteChar()).onChange(settings::setMapDeleteChar);
        mapChoice(characters, "Map BS (0x08) to", settings.getMapBackspaceChar()).onChange(settings::setMapBackspaceChar);

        Section interrupts = optionsTab.section("Interrupts");
        boolean supported = settings.isInterruptsSupported();
        Toggle interruptsSupported = interrupts.toggle("Interrupts supported").on(supported)
                .tooltip("The board interrupts the CPU if the program enables it in the control register");
        Choice<Integer> inputVector = vectorChoice(interrupts, "Input interrupt", settings.getInputInterruptVector())
                .tooltip("Instruction sent to the CPU when a byte is received")
                .onChange(settings::setInputInterruptVector)
                .enabled(supported);
        Choice<Integer> outputVector = vectorChoice(interrupts, "Output interrupt", settings.getOutputInterruptVector())
                .tooltip("Instruction sent to the CPU after a byte is transmitted")
                .onChange(settings::setOutputInterruptVector)
                .enabled(supported);
        interruptsSupported.onChange(on -> {
            settings.setInterruptsSupported(on);
            inputVector.enabled(on);
            outputVector.enabled(on);
        });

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
        received.text(data < 0 ? "none" : formatReceived(data));
        clear.enabled(data >= 0);
    }

    private static String formatReceived(int data) {
        String hex = Numbers.formatHex(data, 8);
        boolean printable = data >= 0x20 && data < 0x7F;
        return printable ? hex + " '" + (char) data + "'" : hex;
    }

    private static Choice<SioSettings.MapChar> mapChoice(Section section, String label, SioSettings.MapChar selected) {
        return section.choice(label, Arrays.asList(SioSettings.MapChar.values()))
                .format(SioSettings.MapChar::getName)
                .tooltip("Applies to both input and output")
                .select(selected);
    }

    private static Choice<Integer> vectorChoice(Section section, String label, int selected) {
        return section.choice(label, VECTORS)
                .format(vector -> "RST " + vector)
                .select(selected);
    }
}
