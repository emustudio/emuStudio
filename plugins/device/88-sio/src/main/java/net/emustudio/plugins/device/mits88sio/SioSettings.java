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
package net.emustudio.plugins.device.mits88sio;

import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.number.Numbers;
import net.jcip.annotations.ThreadSafe;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Settings of the board. Ports and the control register mode are read once; options can change while the emulation runs, and a change is saved.
 */
@ThreadSafe
public class SioSettings {
    public static final String STATUS_PORTS = "status_ports";
    public static final String DATA_PORTS = "data_ports";
    public static final String CLEAR_INPUT_BIT8 = "clear_input_bit8";
    public static final String CLEAR_OUTPUT_BIT8 = "clear_output_bit8";
    public static final String INPUT_TO_UPPER_CASE = "input_to_upper_case";
    public static final String MAP_DELETE_CHAR = "map_delete_char";
    public static final String MAP_BACKSPACE_CHAR = "map_backspace_char";
    public static final String INTERRUPTS_SUPPORTED = "interrupts_supported";
    public static final String INPUT_INTERRUPT_VECTOR = "input_interrupt_vector";
    public static final String OUTPUT_INTERRUPT_VECTOR = "output_interrupt_vector";
    public static final String USE_2SIO_CONTROL_REGISTER = "use_2sio_control_register";

    static final List<Integer> DEFAULT_STATUS_PORTS = List.of(0x10, 0x14, 0x16, 0x18);
    static final List<Integer> DEFAULT_DATA_PORTS = List.of(0x11, 0x15, 0x17, 0x19);
    static final int DEFAULT_INTERRUPT_VECTOR = 7;

    /**
     * Replacement of a character which passes the board.
     */
    public enum MapChar {
        UNCHANGED(-1),
        BACKSPACE(0x08),
        DELETE(0x7F),
        UNDERSCORE(0x5F);

        private final int code;

        MapChar(int code) {
            this.code = code;
        }

        /**
         * Returns the value of the setting.
         *
         * @return lower-case name
         */
        public String getName() {
            return name().toLowerCase(Locale.ENGLISH);
        }

        byte map(byte original) {
            return (code < 0) ? original : (byte) code;
        }

        static MapChar of(String name) throws PluginInitializationException {
            for (MapChar mapChar : values()) {
                if (mapChar.getName().equals(name)) {
                    return mapChar;
                }
            }
            throw new PluginInitializationException("Unknown character mapping: " + name);
        }
    }

    private final PluginSettings settings;
    private final List<Integer> statusPorts;
    private final List<Integer> dataPorts;
    private final boolean use2SioControlRegister;

    private volatile boolean clearInputBit8;
    private volatile boolean clearOutputBit8;
    private volatile boolean inputToUpperCase;
    private volatile MapChar mapDeleteChar;
    private volatile MapChar mapBackspaceChar;
    private volatile boolean interruptsSupported;
    private volatile int inputInterruptVector;
    private volatile int outputInterruptVector;

    /**
     * Reads the settings.
     *
     * @param settings settings of the plugin
     * @throws PluginInitializationException if a setting is invalid
     */
    public SioSettings(PluginSettings settings) throws PluginInitializationException {
        this.settings = Objects.requireNonNull(settings);
        this.statusPorts = readPorts(STATUS_PORTS, DEFAULT_STATUS_PORTS);
        this.dataPorts = readPorts(DATA_PORTS, DEFAULT_DATA_PORTS);
        this.use2SioControlRegister = settings.getBoolean(USE_2SIO_CONTROL_REGISTER).orElse(false);
        this.clearInputBit8 = settings.getBoolean(CLEAR_INPUT_BIT8).orElse(false);
        this.clearOutputBit8 = settings.getBoolean(CLEAR_OUTPUT_BIT8).orElse(false);
        this.inputToUpperCase = settings.getBoolean(INPUT_TO_UPPER_CASE).orElse(false);
        this.mapDeleteChar = MapChar.of(settings.getString(MAP_DELETE_CHAR).orElse(MapChar.UNCHANGED.getName()));
        this.mapBackspaceChar = MapChar.of(settings.getString(MAP_BACKSPACE_CHAR).orElse(MapChar.UNCHANGED.getName()));
        this.interruptsSupported = settings.getBoolean(INTERRUPTS_SUPPORTED).orElse(true);
        this.inputInterruptVector = readVector(INPUT_INTERRUPT_VECTOR);
        this.outputInterruptVector = readVector(OUTPUT_INTERRUPT_VECTOR);
    }

    private List<Integer> readPorts(String name, List<Integer> defaultPorts) throws PluginInitializationException {
        List<Long> values = settings.getList(name, Long.class).orElse(null);
        if (values == null) {
            return defaultPorts;
        }
        List<Integer> ports = new ArrayList<>();
        for (long port : values) {
            if (port < 0 || port > 0xFF) {
                throw new PluginInitializationException("Port must be 0 - 255, but " + name + " has " + port);
            }
            ports.add((int) port);
        }
        return Collections.unmodifiableList(ports);
    }

    private int readVector(String name) throws PluginInitializationException {
        int vector = settings.getInt(name).orElse(DEFAULT_INTERRUPT_VECTOR);
        if (vector < 0 || vector > 7) {
            throw new PluginInitializationException("Interrupt vector must be 0 - 7, but " + name + " is " + vector);
        }
        return vector;
    }

    public List<Integer> getStatusPorts() {
        return statusPorts;
    }

    public List<Integer> getDataPorts() {
        return dataPorts;
    }

    /**
     * Tells how the control register is decoded.
     *
     * @return true for the 88-2SIO (6850 ACIA) control bits, false for bit 0 = input and bit 1 = output interrupts
     */
    public boolean uses2SioControlRegister() {
        return use2SioControlRegister;
    }

    public boolean isClearInputBit8() {
        return clearInputBit8;
    }

    public void setClearInputBit8(boolean value) {
        clearInputBit8 = value;
        settings.set(CLEAR_INPUT_BIT8, value);
    }

    public boolean isClearOutputBit8() {
        return clearOutputBit8;
    }

    public void setClearOutputBit8(boolean value) {
        clearOutputBit8 = value;
        settings.set(CLEAR_OUTPUT_BIT8, value);
    }

    public boolean isInputToUpperCase() {
        return inputToUpperCase;
    }

    public void setInputToUpperCase(boolean value) {
        inputToUpperCase = value;
        settings.set(INPUT_TO_UPPER_CASE, value);
    }

    public MapChar getMapDeleteChar() {
        return mapDeleteChar;
    }

    public void setMapDeleteChar(MapChar value) {
        mapDeleteChar = Objects.requireNonNull(value);
        settings.set(MAP_DELETE_CHAR, value.getName());
    }

    public MapChar getMapBackspaceChar() {
        return mapBackspaceChar;
    }

    public void setMapBackspaceChar(MapChar value) {
        mapBackspaceChar = Objects.requireNonNull(value);
        settings.set(MAP_BACKSPACE_CHAR, value.getName());
    }

    public boolean isInterruptsSupported() {
        return interruptsSupported;
    }

    public void setInterruptsSupported(boolean value) {
        interruptsSupported = value;
        settings.set(INTERRUPTS_SUPPORTED, value);
    }

    public int getInputInterruptVector() {
        return inputInterruptVector;
    }

    public void setInputInterruptVector(int vector) {
        inputInterruptVector = checkVector(vector);
        settings.set(INPUT_INTERRUPT_VECTOR, vector);
    }

    public int getOutputInterruptVector() {
        return outputInterruptVector;
    }

    public void setOutputInterruptVector(int vector) {
        outputInterruptVector = checkVector(vector);
        settings.set(OUTPUT_INTERRUPT_VECTOR, vector);
    }

    private static int checkVector(int vector) {
        if (vector < 0 || vector > 7) {
            throw new IllegalArgumentException("Interrupt vector must be 0 - 7: " + vector);
        }
        return vector;
    }

    /**
     * Formats ports for people.
     *
     * @param ports port numbers
     * @return for example "0x10, 0x14"
     */
    public static String formatPorts(List<Integer> ports) {
        StringBuilder result = new StringBuilder();
        for (int port : ports) {
            if (result.length() > 0) {
                result.append(", ");
            }
            result.append(Numbers.formatHex(port, 8));
        }
        return result.toString();
    }
}
