/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.Assert.*;

public class ContextVt100Test {
    private final Display display = new Display(10, 2);
    private final ByteArrayOutputStream output = new ByteArrayOutputStream();
    private final ContextVt100 context = new ContextVt100(display, output);

    @Test
    public void writtenBytesAreShownAndCopiedToOutput() {
        context.writeData(0, (byte) 'O');
        context.writeData(0, (byte) 'K');

        assertEquals("OK", output.toString());
        assertEquals("OK        ", new String(display.frame().characters, 0, 10));
    }

    @Test
    public void pressedKeysAreReadInOrder() {
        context.keyPressed((byte) 'a');
        context.keyPressed((byte) 'b');

        assertEquals((byte) 'a', (byte) context.readData(0));
        assertEquals((byte) 'b', (byte) context.readData(0));
    }

    @Test
    public void readWithoutKeysRequestsInputUntilKeyIsPressed() throws Exception {
        BlockingQueue<Boolean> requests = new LinkedBlockingQueue<>();
        context.setInputRequestListener(requests::add);
        FutureTask<Byte> read = new FutureTask<>(() -> context.readData(0));
        new Thread(read).start();

        assertEquals(Boolean.TRUE, requests.poll(5, SECONDS));
        context.keyPressed((byte) 'x');

        assertEquals((byte) 'x', (byte) read.get(5, SECONDS));
        assertEquals(Boolean.FALSE, requests.poll(5, SECONDS));
    }

    @Test
    public void readOfBufferedKeyOnlyEndsInputRequest() {
        List<Boolean> requests = new ArrayList<>();
        context.setInputRequestListener(requests::add);
        context.keyPressed((byte) 'x');

        context.readData(0);

        assertEquals(List.of(false), requests);
    }

    @Test
    public void interruptedReadReturnsZeroAndKeepsInterruptFlag() {
        Thread.currentThread().interrupt();

        byte key = context.readData(0);

        assertEquals(0, key);
        assertTrue(Thread.interrupted());
    }

    @Test
    public void pressedKeysGoToConnectedDeviceInsteadOfBuffer() {
        RecordingDevice device = new RecordingDevice();
        context.connect(device);

        context.keyPressed((byte) 'h');
        context.keyPressed((byte) 'i');

        assertEquals("hi", device.received());
    }

    @Test
    public void resetClearsDisplay() {
        context.writeData(0, (byte) 'X');

        context.reset();

        assertEquals("          ", new String(display.frame().characters, 0, 10));
    }
}
