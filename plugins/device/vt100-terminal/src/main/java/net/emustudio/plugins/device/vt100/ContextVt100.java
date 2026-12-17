/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.plugin.device.DeviceContext;

import javax.annotation.concurrent.ThreadSafe;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;

/**
 * Terminal as seen by the connected CPU or device. Guest writes go to the display and the output stream;
 * typed keys are buffered for guest reads, or forwarded when the terminal is connected to another device.
 */
@ThreadSafe
public final class ContextVt100 implements DeviceContext<Byte, Byte> {
    private final Display display;
    private final OutputStream output;
    private final BlockingQueue<Byte> keys = new LinkedBlockingQueue<>();
    private volatile DeviceContext<Byte, Byte> device;
    private volatile Consumer<Boolean> inputRequestListener = requested -> {
    };

    ContextVt100(Display display, OutputStream output) {
        this.display = Objects.requireNonNull(display);
        this.output = Objects.requireNonNull(output);
    }

    void connect(DeviceContext<Byte, Byte> device) {
        this.device = device;
    }

    public void setInputRequestListener(Consumer<Boolean> listener) {
        this.inputRequestListener = Objects.requireNonNull(listener);
    }

    public void keyPressed(byte key) {
        DeviceContext<Byte, Byte> device = this.device;
        if (device == null) {
            keys.add(key);
        } else {
            device.writeData(0, key);
        }
    }

    void reset() {
        display.reset();
    }

    void close() throws IOException {
        output.close();
    }

    @Override
    public Byte readData(int address) {
        try {
            if (keys.isEmpty()) {
                inputRequestListener.accept(true);
            }
            return keys.take();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return (byte) 0;
        } finally {
            inputRequestListener.accept(false);
        }
    }

    @Override
    public void writeData(int address, Byte data) {
        try {
            output.write(data & 0xFF);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write terminal output", e);
        }
        display.write(data);
    }

    @Override
    public Class<Byte> getReadType() {
        return Byte.class;
    }

    @Override
    public Class<Byte> getWriteType() {
        return Byte.class;
    }

    @Override
    public String getName() {
        return "VT100 terminal";
    }
}
