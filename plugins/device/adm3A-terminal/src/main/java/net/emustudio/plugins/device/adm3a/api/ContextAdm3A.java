/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.adm3a.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

import javax.annotation.concurrent.ThreadSafe;
import java.util.Objects;
import java.util.function.Supplier;

@ThreadSafe
public class ContextAdm3A implements DeviceContext<Byte, Byte> {
    private final Supplier<Boolean> isHalfDuplex;

    private volatile DeviceContext<Byte, Byte> externalDevice;
    private volatile Display display = Display.DUMMY; // is never null; and this context is not an owner of display

    public ContextAdm3A(Supplier<Boolean> isHalfDuplex) {
        this.isHalfDuplex = Objects.requireNonNull(isHalfDuplex);
    }

    public void setExternalDevice(DeviceContext<Byte, Byte> externalDevice) {
        this.externalDevice = Objects.requireNonNull(externalDevice);
    }

    public void setDisplay(Display display) {
        this.display = Objects.requireNonNull(display);
    }

    public void reset() {
        display.reset();
    }

    @Override
    public Byte readData(int address) {
        // All data is immediately sent to externalDevice. We're not buffering anything.
        return (byte) 0;
    }

    @Override
    public void writeData(int address, Byte data) {
        display.write(data);
    }

    public void onKeyFromKeyboard(byte key) {
        DeviceContext<Byte, Byte> device = externalDevice;
        if (device != null) {
            device.writeData(0, key);
        }
        if (isHalfDuplex.get()) {
            writeData(0, key);
        }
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
        return "LSI ADM-3A terminal";
    }
}
