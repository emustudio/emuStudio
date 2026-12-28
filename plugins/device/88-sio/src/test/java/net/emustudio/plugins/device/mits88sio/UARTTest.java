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

import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import org.junit.Before;
import org.junit.Test;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class UARTTest {
    private Context8080 cpu;
    private TerminalStub terminal;
    private TestSettings pluginSettings;

    @Before
    public void setUp() {
        cpu = createMock(Context8080.class);
        terminal = new TerminalStub();
        pluginSettings = new TestSettings();
    }

    private UART createUart() throws PluginInitializationException {
        replay(cpu);
        return new UART(cpu, terminal, new SioSettings(pluginSettings));
    }

    @Test
    public void testInitialStatusIsTransmitterEmpty() throws PluginInitializationException {
        UART uart = createUart();
        assertEquals(UART.TRANSMITTER_EMPTY, uart.readStatus());
        assertEquals(-1, uart.getReceivedData());
    }

    @Test
    public void testStatusReadReceivesByteFromTerminal() throws PluginInitializationException {
        UART uart = createUart();
        terminal.type("A");
        assertEquals(0x23, uart.readStatus());
        assertEquals('A', uart.getReceivedData());
        assertTrue(terminal.keys.isEmpty());
    }

    @Test
    public void testReceivedByteWaitsUntilCpuReadsIt() throws PluginInitializationException {
        UART uart = createUart();
        terminal.type("AB");
        uart.readStatus();
        uart.readStatus();
        assertEquals(1, terminal.statusReads);
        assertEquals('A', uart.readData());
        assertEquals(UART.TRANSMITTER_EMPTY, uart.getStatus());
        assertEquals('B', uart.readData());
    }

    @Test
    public void testReadDataWithoutInputReturnsZero() throws PluginInitializationException {
        UART uart = createUart();
        assertEquals(0, uart.readData());
    }

    @Test
    public void testNoTerminal() throws PluginInitializationException {
        replay(cpu);
        UART uart = new UART(cpu, null, new SioSettings(pluginSettings));
        assertEquals(UART.TRANSMITTER_EMPTY, uart.readStatus());
        assertEquals(0, uart.readData());
        uart.writeData((byte) 'A');
        assertFalse(uart.isTerminalAttached());
    }

    @Test
    public void testWriteDataPrintsOnTerminal() throws PluginInitializationException {
        UART uart = createUart();
        uart.writeData((byte) 'X');
        assertEquals((byte) 'X', (byte) terminal.printed.get(0));
        verify(cpu);
    }

    @Test
    public void testControlEnablesInterruptsAndResetDisablesThem() throws PluginInitializationException {
        UART uart = createUart();
        terminal.type("A");
        uart.writeControl((byte) 3);
        assertTrue(uart.isInputInterruptEnabled());
        assertTrue(uart.isOutputInterruptEnabled());
        uart.writeControl((byte) 2);
        assertFalse(uart.isInputInterruptEnabled());
        assertTrue(uart.isOutputInterruptEnabled());

        uart.readStatus();
        uart.reset();
        assertFalse(uart.isOutputInterruptEnabled());
        assertEquals(-1, uart.getReceivedData());
    }

    @Test
    public void test2SioControlRegisterDecodesAciaBits() throws PluginInitializationException {
        pluginSettings.with(SioSettings.USE_2SIO_CONTROL_REGISTER, true);
        UART uart = createUart();
        uart.writeControl((byte) 0x91);
        assertTrue(uart.isInputInterruptEnabled());
        assertFalse(uart.isOutputInterruptEnabled());
        uart.writeControl((byte) 0x11);
        assertFalse(uart.isInputInterruptEnabled());
        uart.writeControl((byte) 0x93);
        assertFalse(uart.isInputInterruptEnabled());
        uart.writeControl((byte) 0x51);
        assertFalse(uart.isOutputInterruptEnabled());
        verify(cpu);
    }

    @Test
    public void test2SioEnablingOutputInterruptsSignalsOnce() throws PluginInitializationException {
        pluginSettings.with(SioSettings.USE_2SIO_CONTROL_REGISTER, true);
        cpu.signalInterrupt(aryEq(new byte[]{(byte) 0xFF}));
        expectLastCall().once();
        UART uart = createUart();
        uart.writeControl((byte) 0x31);
        uart.writeControl((byte) 0x31);
        assertTrue(uart.isOutputInterruptEnabled());
        assertFalse(uart.isInputInterruptEnabled());
        uart.writeControl((byte) 0x33);
        assertFalse(uart.isOutputInterruptEnabled());
        verify(cpu);
    }

    @Test
    public void testInputInterruptIsSignalledWhenByteIsReceived() throws PluginInitializationException {
        pluginSettings.with(SioSettings.INPUT_INTERRUPT_VECTOR, 5L);
        cpu.signalInterrupt(aryEq(new byte[]{(byte) 0xEF}));
        expectLastCall().once();
        UART uart = createUart();
        uart.writeControl((byte) 1);
        terminal.type("A");
        uart.readStatus();
        uart.readStatus();
        verify(cpu);
    }

    @Test
    public void testInputInterruptIsNotSignalledIfUnsupported() throws PluginInitializationException {
        pluginSettings.with(SioSettings.INTERRUPTS_SUPPORTED, false);
        UART uart = createUart();
        uart.writeControl((byte) 3);
        terminal.type("A");
        uart.readStatus();
        uart.writeData((byte) 'A');
        verify(cpu);
    }

    @Test
    public void testOutputInterruptIsSignalledAfterWrite() throws PluginInitializationException {
        cpu.signalInterrupt(aryEq(new byte[]{(byte) 0xFF}));
        expectLastCall().once();
        UART uart = createUart();
        uart.writeData((byte) 'A');
        uart.writeControl((byte) 2);
        uart.writeData((byte) 'B');
        verify(cpu);
    }

    @Test
    public void testPassedCyclesPollTerminalOnlyWithInputInterrupts() throws PluginInitializationException {
        cpu.signalInterrupt(aryEq(new byte[]{(byte) 0xFF}));
        expectLastCall().once();
        UART uart = createUart();
        terminal.type("A");
        uart.passedCycles(UART.INTERRUPT_POLL_CYCLES * 2);
        assertEquals(0, terminal.statusReads);

        uart.writeControl((byte) 1);
        uart.passedCycles(UART.INTERRUPT_POLL_CYCLES - 1);
        assertEquals(0, terminal.statusReads);
        uart.passedCycles(1);
        assertEquals(1, terminal.statusReads);
        assertEquals('A', uart.getReceivedData());
        verify(cpu);
    }

    @Test
    public void testChangeListenerIsCalledWhenByteIsReceived() throws PluginInitializationException {
        UART uart = createUart();
        int[] changes = new int[1];
        uart.setChangeListener(() -> changes[0]++);
        uart.readStatus();
        assertEquals(0, changes[0]);
        terminal.type("A");
        uart.readStatus();
        assertEquals(1, changes[0]);
    }

    @Test
    public void testRstInstructions() {
        assertArrayEquals(new byte[]{(byte) 0xC7}, UART.rst(0));
        assertArrayEquals(new byte[]{(byte) 0xD7}, UART.rst(2));
        assertArrayEquals(new byte[]{(byte) 0xFF}, UART.rst(7));
    }
}
