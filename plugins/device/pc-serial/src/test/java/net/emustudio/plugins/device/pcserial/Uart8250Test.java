/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcserial;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;

public class Uart8250Test {
    @Test
    public void respondsToPostAndStoresDivisorWithoutChangingInterruptEnable() {
        var uart = new Uart8250(() -> {
        }, data -> {
        }, () -> -1, () -> true);
        assertEquals(0x01, uart.read(2));

        uart.write(1, 0x0b);
        uart.write(3, 0x83);
        uart.write(0, 0x34);
        uart.write(1, 0x12);

        assertEquals(0x34, uart.read(0));
        assertEquals(0x12, uart.read(1));
        uart.write(3, 0x03);
        assertEquals(0x0b, uart.read(1));
    }

    @Test
    public void diagnosticLoopbackReceivesFullBytesWithoutWritingToTheTerminal() {
        var externalBytes = new ArrayList<Integer>();
        var requests = new ArrayList<Integer>();
        var uart = new Uart8250(() -> requests.add(4), externalBytes::add, () -> -1, () -> true);
        uart.write(3, 0x83);
        uart.write(0, 1);
        uart.write(3, 3);
        uart.write(1, 1);
        uart.write(4, 0x1f);

        uart.offerInput(0x41);
        uart.write(0, 0xe9);
        uart.advance(1_000, 4_773);

        assertEquals(0xf0, uart.read(6) & 0xf0);
        assertEquals(0x04, uart.read(2));
        assertEquals(0xe9, uart.read(0));
        assertEquals(0x01, uart.read(2));
        assertEquals(0x60, uart.read(5));
        assertEquals(List.of(4), requests);
        assertEquals(List.of(), externalBytes);
    }

    @Test
    public void reportsHigherPriorityLineStatusAndClearsOverrunOnRead() {
        var uart = new Uart8250(() -> {
        }, data -> {
        }, () -> -1, () -> true);
        uart.write(3, 0x83);
        uart.write(0, 1);
        uart.write(3, 3);
        uart.write(1, 0x07);
        uart.offerInput(0x01);
        uart.offerInput(0x02);

        uart.advance(1_000, 4_773);
        uart.advance(1_000, 4_773);

        assertEquals(0x06, uart.read(2));
        assertEquals(0x63, uart.read(5));
        assertEquals(0x04, uart.read(2));
        assertEquals(0x02, uart.read(0));
        assertEquals(0x02, uart.read(2));
        assertEquals(0x01, uart.read(2));
    }

    @Test
    public void reportsAFileDisconnectAndKeepsTransmitterClocking() {
        var connected = new AtomicBoolean(true);
        var uart = new Uart8250(() -> {
        }, data -> {
        }, () -> -1, connected::get);
        uart.write(3, 0x83);
        uart.write(0, 1);
        uart.write(3, 3);

        connected.set(false);
        uart.write(0, 0x5a);
        uart.advance(1_000, 4_773);

        assertEquals(0x0b, uart.read(6));
        assertEquals(0x60, uart.read(5));
    }

    @Test
    public void modemChangesLatchUntilReadAndOut2GatesThePicEdge() {
        var requests = new ArrayList<Integer>();
        var uart = new Uart8250(() -> requests.add(3), data -> {
        }, () -> -1, () -> false);
        uart.write(1, 8);
        uart.write(4, 0x17);

        assertEquals(0, uart.read(2));
        assertEquals(List.of(), requests);

        uart.write(4, 0x1b);

        assertEquals(0xbf, uart.read(6));
        assertEquals(0xb0, uart.read(6));
        assertEquals(1, uart.read(2));
        assertEquals(List.of(3), requests);
    }

    @Test
    public void snapshotDoesNotClearWhatAReadClears() {
        var uart = new Uart8250(() -> {
        }, data -> {
        }, () -> -1, () -> true);
        uart.write(3, 0x83);
        uart.write(0, 1);
        uart.write(3, 3);
        uart.write(1, 0x0f);
        uart.write(4, 0x10);
        uart.write(4, 0);
        uart.offerInput(0x01);
        uart.offerInput(0x02);
        uart.advance(1_000, 4_773);
        uart.advance(1_000, 4_773);

        uart.snapshot();
        var status = uart.snapshot();

        assertEquals(1, status.divisor);
        assertEquals(0x63, status.lineStatus);
        assertEquals(0xbb, status.modemStatus);
        assertEquals(0x06, status.interrupt);
        assertEquals(0x63, uart.read(5));
        assertEquals(0xbb, uart.read(6));
        assertEquals(0x02, uart.read(0));
        assertEquals(0x02, uart.read(2));
    }
}
