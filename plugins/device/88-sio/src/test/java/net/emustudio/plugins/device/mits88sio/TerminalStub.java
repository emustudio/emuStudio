/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
