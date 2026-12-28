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
package net.emustudio.plugins.device.mits88sio;

import net.emustudio.emulib.plugin.device.DeviceContext;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;

/**
 * Terminal with keys which are ready at once.
 */
class TerminalStub implements DeviceContext<Byte> {
    final Queue<Byte> keys = new ArrayDeque<>();
    final List<Byte> printed = new ArrayList<>();
    int stateReads;

    TerminalStub type(String text) {
        for (char c : text.toCharArray()) {
            keys.add((byte) c);
        }
        return this;
    }

    @Override
    public Class<Byte> getDataType() {
        return Byte.class;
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
    public Byte read(int address) {
        Byte key = keys.poll();
        return key == null ? 0 : key;
    }

    @Override
    public ReadState getReadState(int address) {
        stateReads++;
        return keys.isEmpty() ? ReadState.WAITING : ReadState.READY;
    }

    @Override
    public void write(int address, Byte value) {
        printed.add(value);
    }
}
