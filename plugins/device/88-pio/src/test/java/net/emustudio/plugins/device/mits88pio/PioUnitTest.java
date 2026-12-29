/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;

public class PioUnitTest {
    @Test
    public void testPeripheralAddressZeroIsIndependentOfCpuPortZero() {
        PioUnit pio = new PioUnit(0);
        pio.getPeripheral().write(0, (byte) 0xFF);
        assertEquals(2, pio.read(0).intValue());
        assertEquals((byte) 0xFF, (byte) pio.read(1));

        pio.write(1, (byte) 0xA5);
        assertEquals((byte) 0xA5, (byte) pio.getPeripheral().read(0));
        assertEquals(1, pio.read(0).intValue());
    }

    @Test
    public void testInputStrobeOverwritesLatchAndReadClearsReady() {
        PioUnit pio = new PioUnit(4);
        pio.getPeripheral().write(0, (byte) 0x42);
        pio.getPeripheral().write(0, (byte) 0xA5);
        assertEquals(2, pio.read(4).intValue());
        assertEquals(2, pio.read(4).intValue());
        assertEquals(0xA5, pio.read(0x1205).intValue() & 255);
        assertEquals(0, pio.read(4).intValue());
        assertEquals(0xA5, pio.read(5).intValue() & 255);
    }

    @Test
    public void testOutputAcknowledgementRequestsNextByte() {
        PioUnit pio = new PioUnit(4);
        pio.setOutputReady(true);
        assertEquals(1, pio.read(4).intValue());
        pio.write(5, (byte) 0x5A);
        assertEquals(0, pio.read(4).intValue());
        assertEquals(0x5A, pio.getPeripheral().read(0) & 255);
        assertEquals(1, pio.read(4).intValue());
    }

    @Test
    public void testInterruptsRequireEnabledReadyFlagAndRearmAfterAcknowledge() {
        PioUnit pio = new PioUnit(4);
        AtomicInteger interrupts = new AtomicInteger();
        pio.setInterruptHandler(interrupts::incrementAndGet);
        pio.getPeripheral().write(0, (byte) 1);
        assertEquals(0, interrupts.get());
        pio.write(4, (byte) 2);
        assertEquals(1, interrupts.get());
        pio.getPeripheral().write(0, (byte) 2);
        assertEquals(1, interrupts.get());
        pio.read(5);
        pio.getPeripheral().write(0, (byte) 3);
        assertEquals(2, interrupts.get());
        pio.reset();
        assertEquals(0, pio.read(4).intValue());
        pio.getPeripheral().write(0, (byte) 4);
        assertEquals(2, interrupts.get());
    }

    @Test(expected = IllegalArgumentException.class)
    public void testBaseMustBeEven() {
        new PioUnit(5);
    }
}
