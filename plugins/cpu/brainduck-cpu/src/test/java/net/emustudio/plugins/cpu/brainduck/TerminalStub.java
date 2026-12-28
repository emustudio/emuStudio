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
package net.emustudio.plugins.cpu.brainduck;

import net.emustudio.emulib.plugin.device.DeviceContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Terminal with prepared input, which remembers the output.
 */
final class TerminalStub implements DeviceContext<Byte> {
    final Queue<Byte> input = new ConcurrentLinkedQueue<>();
    final List<Byte> output = Collections.synchronizedList(new ArrayList<>());
    volatile boolean ended;

    void type(String text) {
        for (char c : text.toCharArray()) {
            input.add((byte) c);
        }
    }

    String printed() {
        StringBuilder text = new StringBuilder();
        synchronized (output) {
            for (byte value : output) {
                text.append((char) (value & 0xFF));
            }
        }
        return text.toString();
    }

    @Override
    public Byte read(int address) {
        if (address == CpuImpl.DATA_ADDRESS) {
            Byte value = input.poll();
            return (value == null) ? 0 : value;
        }
        throw new IllegalArgumentException("Unknown address " + address);
    }

    @Override
    public ReadState getReadState(int address) {
        boolean noMoreBytes = ended;
        if (!input.isEmpty()) {
            return ReadState.READY;
        }
        return noMoreBytes ? ReadState.ENDED : ReadState.WAITING;
    }

    @Override
    public void write(int address, Byte value) {
        if (address == CpuImpl.DATA_ADDRESS) {
            output.add(value);
        }
    }

    @Override
    public boolean canRead() {
        return true;
    }

    @Override
    public boolean canWrite() {
        return true;
    }

    @Override
    public Class<Byte> getDataType() {
        return Byte.class;
    }
}
