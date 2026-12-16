/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;

public class PioUnitTest {
    @Test
    public void peripheralAddressZeroIsIndependentOfCpuPortZero() {
        PioUnit pio = new PioUnit(0);
        pio.peripheral().writeData(0, (byte) 0xFF);
        assertEquals(2, pio.readData(0).intValue());
        assertEquals(0xFF, pio.readData(1).intValue());

        pio.writeData(1, 0xA5);
        assertEquals((byte) 0xA5, pio.peripheral().readData(0).byteValue());
        assertEquals(1, pio.readData(0).intValue());
    }

    @Test
    public void inputStrobeOverwritesLatchAndReadClearsReady() {
        PioUnit pio = new PioUnit(4);
        pio.peripheral().writeData(0, (byte) 0x42);
        pio.peripheral().writeData(0, (byte) 0xA5);
        assertEquals(2, pio.readData(4).intValue());
        assertEquals(2, pio.readData(4).intValue());
        assertEquals(0xA5, pio.readData(0x1205).intValue() & 255);
        assertEquals(0, pio.readData(4).intValue());
        assertEquals(0xA5, pio.readData(5).intValue() & 255);
    }

    @Test
    public void outputAcknowledgementRequestsNextByte() {
        PioUnit pio = new PioUnit(4);
        pio.setOutputReady(true);
        assertEquals(1, pio.readData(4).intValue());
        pio.writeData(5, 0x5A);
        assertEquals(0, pio.readData(4).intValue());
        assertEquals(0x5A, pio.peripheral().readData(0) & 255);
        assertEquals(1, pio.readData(4).intValue());
    }

    @Test
    public void interruptsRequireEnabledReadyFlagAndRearmAfterAcknowledge() {
        PioUnit pio = new PioUnit(4);
        AtomicInteger interrupts = new AtomicInteger();
        pio.setInterruptHandler(interrupts::incrementAndGet);
        pio.peripheral().writeData(0, (byte) 1);
        assertEquals(0, interrupts.get());
        pio.writeData(4, 2);
        assertEquals(1, interrupts.get());
        pio.peripheral().writeData(0, (byte) 2);
        assertEquals(1, interrupts.get());
        pio.readData(5);
        pio.peripheral().writeData(0, (byte) 3);
        assertEquals(2, interrupts.get());
        pio.reset();
        assertEquals(0, pio.readData(4).intValue());
        pio.peripheral().writeData(0, (byte) 4);
        assertEquals(2, interrupts.get());
    }

    @Test(expected = IllegalArgumentException.class)
    public void baseMustBeEven() {
        new PioUnit(5);
    }
}
