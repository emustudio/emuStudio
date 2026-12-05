/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh;

import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import org.junit.Before;
import org.junit.Test;

import java.io.File;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class PseudoContextTest {
    private PseudoContext context;
    private Context8080 cpu;
    private ByteMemoryContext memory;

    @Before
    public void setUp() {
        cpu = createNiceMock(Context8080.class);
        memory = createNiceMock(ByteMemoryContext.class);

        context = new PseudoContext();
        context.setCpu(cpu);
        context.setMemory(memory);
        context.reset();
    }

    @Test
    public void testGetName() {
        assertEquals("SIMH-pseudo context", context.getName());
    }

    @Test
    public void testUnknownCommandIsIgnored() {
        replay(cpu, memory);
        // Write an unknown command (e.g., 255)
        context.writeData(0xFE, 0xFF);
        // Should not throw, just ignore
    }

    // Test command dispatch: write a known command, then read result

    @Test
    public void testGetSimhVersionCommand() {
        replay(cpu, memory);

        // Send getSimhVersion command (ordinal = 6)
        context.writeData(0xFE, (Commands.getSIMHVersionCmd.ordinal()) & 0xFF);

        // Read version string
        StringBuilder version = new StringBuilder();
        byte b;
        while ((b = context.readData(0xFE).byteValue()) != 0) {
            version.append((char) b);
        }
        assertEquals("SIMH004", version.toString());
    }

    @Test
    public void testGetBankSelectCommand() {
        expect(memory.getSelectedBank()).andReturn(2);
        replay(cpu, memory);

        // Send getBankSelect command (ordinal = 11)
        context.writeData(0xFE, (Commands.getBankSelectCmd.ordinal()) & 0xFF);

        byte result = context.readData(0xFE).byteValue();
        assertEquals(2, result);

        verify(memory);
    }

    @Test
    public void testSetBankSelectCommand() {
        memory.selectBank(3);
        expectLastCall();
        replay(cpu, memory);

        // Send setBankSelect command (ordinal = 12)
        context.writeData(0xFE, (Commands.setBankSelectCmd.ordinal()) & 0xFF);
        // Write the bank number
        context.writeData(0xFE, 3);

        verify(memory);
    }

    @Test
    public void testHasBankedMemoryCommand() {
        expect(memory.getBanksCount()).andReturn(4);
        replay(cpu, memory);

        context.writeData(0xFE, (Commands.hasBankedMemoryCmd.ordinal()) & 0xFF);

        byte result = context.readData(0xFE).byteValue();
        assertEquals(4, result);

        verify(memory);
    }

    @Test
    public void testGetCommonCommand() {
        int boundary = 0xC000;
        expect(memory.getCommonBoundary()).andReturn(boundary).anyTimes();
        replay(cpu, memory);

        context.writeData(0xFE, (Commands.getCommonCmd.ordinal()) & 0xFF);

        byte low = context.readData(0xFE).byteValue();
        byte high = context.readData(0xFE).byteValue();

        int result = (low & 0xFF) | ((high & 0xFF) << 8);
        assertEquals(boundary, result);

        verify(memory);
    }

    @Test
    public void testGetCPUClockFrequencyCommand() {
        int frequency = 2000;
        expect(cpu.getCPUFrequency()).andReturn(frequency).anyTimes();
        replay(cpu, memory);

        context.writeData(0xFE, (Commands.getCPUClockFrequency.ordinal()) & 0xFF);

        byte b0 = context.readData(0xFE).byteValue();
        byte b1 = context.readData(0xFE).byteValue();
        byte b2 = context.readData(0xFE).byteValue();
        byte b3 = context.readData(0xFE).byteValue();

        int result = (b0 & 0xFF) | ((b1 & 0xFF) << 8) | ((b2 & 0xFF) << 16) | ((b3 & 0xFF) << 24);
        assertEquals(frequency, result);

        verify(cpu);
    }

    @Test
    public void testSetCPUClockFrequencyCommand() {
        int frequency = 4000;

        cpu.setCPUFrequency(frequency);
        expectLastCall();
        replay(cpu, memory);

        context.writeData(0xFE, (Commands.setCPUClockFrequency.ordinal()) & 0xFF);
        context.writeData(0xFE, ((frequency & 0xFF)) & 0xFF);
        context.writeData(0xFE, (((frequency >> 8) & 0xFF)) & 0xFF);
        context.writeData(0xFE, (((frequency >> 16) & 0xFF)) & 0xFF);
        context.writeData(0xFE, (((frequency >> 24) & 0xFF)) & 0xFF);

        verify(cpu);
    }

    @Test
    public void testGetHostOSPathSeparatorCommand() {
        replay(cpu, memory);

        context.writeData(0xFE, (Commands.getHostOSPathSeparatorCmd.ordinal()) & 0xFF);

        byte result = context.readData(0xFE).byteValue();
        assertEquals((byte) File.separatorChar, result);
    }

    @Test
    public void testPrintTimeCommand() {
        replay(cpu, memory);

        // Should not throw
        context.writeData(0xFE, (Commands.printTimeCmd.ordinal()) & 0xFF);
    }

    @Test
    public void testResetSIMHInterfaceCommand() {
        replay(cpu, memory);

        context.writeData(0xFE, (Commands.resetSIMHInterfaceCmd.ordinal()) & 0xFF);
        // Should not throw
    }

    @Test
    public void testResetClearsAllCommandState() {
        replay(cpu, memory);

        // Send a command that requires parameters
        context.writeData(0xFE, (Commands.setTimerDeltaCmd.ordinal()) & 0xFF);
        // Don't send all parameters, then reset
        context.writeData(0xFE, 0x10); // first byte of timerDelta only

        context.reset();

        // After reset, should accept new commands normally
        // Send printTime (simple command)
        context.writeData(0xFE, (Commands.printTimeCmd.ordinal()) & 0xFF);
        // Should not throw
    }

    @Test
    public void testGenInterruptCommand() {
        byte interruptData = (byte) 0xCF;

        cpu.signalInterrupt(aryEq(new byte[]{interruptData}));
        expectLastCall();
        replay(cpu, memory);

        context.writeData(0xFE, (Commands.genInterruptCmd.ordinal()) & 0xFF);
        context.writeData(0xFE, 0); // interrupt vector
        context.writeData(0xFE, (interruptData) & 0xFF); // data bus value

        verify(cpu);
    }

    @Test
    public void testReadFromUnknownCommandReturnsZero() {
        replay(cpu, memory);

        // Read without writing a valid command
        byte result = context.readData(0xFE).byteValue();
        assertEquals(0, result);
    }
}

