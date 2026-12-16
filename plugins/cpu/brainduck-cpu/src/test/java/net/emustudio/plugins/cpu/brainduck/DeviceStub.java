/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.brainduck;

import net.emustudio.emulib.plugin.device.DeviceContext;

import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

public class DeviceStub implements DeviceContext<Byte, Byte> {
    private final List<Byte> output = new CopyOnWriteArrayList<>();
    private final Queue<Byte> input = new ConcurrentLinkedQueue<>();

    @Override
    public Class<Byte> getReadType() {
        return Byte.class;
    }

    @Override
    public Class<Byte> getWriteType() {
        return Byte.class;
    }

    public void setInput(byte[] input) {
        for (byte value : input) {
            this.input.add(value);
        }
    }

    @Override
    public Byte readData(int address) {
        return input.poll();
    }

    @Override
    public void writeData(int address, Byte data) {
        output.add(data);
    }

    @Override
    public String getName() {
        return "BrainDuck test device";
    }

    public boolean wasInputRead() {
        return input.isEmpty();
    }

    public List<Byte> getOutput() {
        return output;
    }
}
