/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio;

import net.emustudio.plugins.device.mits88pio.api.PioContext;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PioBoardTest {
    @Test
    public void ddrAndDataShareOddAddressesAndMixPins() {
        PioBoard board = new PioBoard(0xA0, 2);
        for (int channel = 0; channel < 4; channel++) {
            int control = 0xA0 + channel * 2;
            board.writeData(control + 1, 0xF0);
            assertEquals(0xF0, board.readData(control + 1).intValue() & 255);
            board.writeData(control, 4);
            board.setInputPins(channel, 0xAB);
            board.writeData(control + 1, 0x56);
            assertEquals(0x5B, board.readData(0x1200 | (control + 1)).intValue() & 255);
        }
        assertEquals(255, board.readData(0xA8).intValue() & 255);
    }

    @Test
    public void edgeFlagsLatchWithoutIrqEnableAndClearOnlyOnDataRead() {
        PioBoard board = new PioBoard(0xA0, 2);
        AtomicInteger interrupts = new AtomicInteger();
        board.setInterruptHandler(interrupts::incrementAndGet);
        board.writeData(0xA0, 4);
        board.setControlLine1(0, false);
        board.setControlLine2(0, false);
        assertEquals(0xC4, board.readData(0xA0).intValue() & 255);
        assertEquals(0, interrupts.get());
        board.writeData(0xA0, 0x0D);
        assertEquals(1, interrupts.get());
        board.writeData(0xA1, 12);
        assertEquals(0xCD, board.readData(0xA0).intValue() & 255);
        board.readData(0xA1);
        assertEquals(0x0D, board.readData(0xA0).intValue() & 255);
        board.setControlLine1(0, true);
        board.setControlLine1(0, false);
        assertEquals(2, interrupts.get());
    }

    @Test
    public void risingEdgesAndSecondPiaHaveIndependentFlags() {
        PioBoard board = new PioBoard(0xA0, 2);
        board.writeData(0xA6, 0x16);
        board.setControlLine1(3, false);
        board.setControlLine2(3, false);
        assertEquals(0x16, board.readData(0xA6).intValue() & 255);
        board.setControlLine1(3, true);
        board.setControlLine2(3, true);
        assertEquals(0xD6, board.readData(0xA6).intValue() & 255);
        assertEquals(0, board.readData(0xA0).intValue());
        board.readData(0xA7);
        assertEquals(0x16, board.readData(0xA6).intValue() & 255);
    }

    @Test
    public void pulseUsesAReadsAndBWritesAndHandshakeWaitsForC1() {
        PioBoard board = new PioBoard(0xA0, 1);
        List<String> edges = new ArrayList<>();
        board.attachPeripheral(new PioContext.Peripheral() {
            @Override
            public String getName() {
                return "Test peripheral";
            }

            @Override
            public void outputChanged(int channel, int data, int mask) {
            }

            @Override
            public void controlOutputChanged(int channel, boolean high) {
                edges.add(channel + ":" + high);
            }

            @Override
            public void reset() {
            }
        });
        board.writeData(0xA0, 0x2C);
        board.writeData(0xA2, 0x24);
        board.writeData(0xA1, 42);
        board.readData(0xA3);
        assertTrue(edges.isEmpty());
        board.readData(0xA1);
        assertEquals(List.of("0:false", "0:true"), edges);
        edges.clear();
        board.writeData(0xA3, 1);
        board.writeData(0xA3, 2);
        assertEquals(List.of("1:false"), edges);
        board.setControlLine1(1, false);
        assertEquals(List.of("1:false", "1:true"), edges);
        board.writeData(0xA3, 3);
        assertEquals("1:false", edges.get(2));
    }

    @Test
    public void staticC2OutputIgnoresExternalC2AndDoesNotStrobe() {
        PioBoard board = new PioBoard(0xA0, 1);
        List<Boolean> edges = new ArrayList<>();
        board.attachPeripheral(new PioContext.Peripheral() {
            @Override
            public String getName() {
                return "Test peripheral";
            }

            @Override
            public void outputChanged(int c, int d, int m) {
            }

            @Override
            public void controlOutputChanged(int c, boolean high) {
                edges.add(high);
            }

            @Override
            public void reset() {
            }
        });
        board.writeData(0xA0, 0x34);
        board.setControlLine2(0, false);
        board.readData(0xA1);
        assertEquals(List.of(false), edges);
        assertEquals(0x34, board.readData(0xA0).intValue() & 255);
        board.writeData(0xA0, 0x3C);
        assertEquals(List.of(false, true), edges);
    }

    @Test
    public void resetClearsDdrOutputsAndFlags() {
        PioBoard board = new PioBoard(0xA0, 4);
        board.writeData(0xAF, 255);
        board.writeData(0xAE, 5);
        board.setControlLine1(7, false);
        board.reset();
        assertEquals(0, board.readData(0xAE).intValue());
        assertEquals(0, board.readData(0xAF).intValue());
        assertEquals(16, board.getPortCount());
    }
}
