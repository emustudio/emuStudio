/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.plugins.cpu.intel8086.api.Context8086;

/** Publishes the motherboard bus before the board's hardware is initialized. */
final class XtBusContext implements Context8086.Bus {
    private static final Context8086.Bus OPEN_BUS = new Context8086.Bus() {};
    private volatile Context8086.Bus bus = OPEN_BUS;

    void connect(XtBoard board) {
        bus = board == null ? OPEN_BUS : board;
    }

    @Override public String getName() { return "IBM PC/XT bus"; }
    @Override public int readPort(int port) { return bus.readPort(port); }
    @Override public void writePort(int port, int value) { bus.writePort(port, value); }
    @Override public void escape(int opcode, int modRm, int instructionAddress, int operandAddress, int firstWord) {
        bus.escape(opcode, modRm, instructionAddress, operandAddress, firstWord);
    }
    @Override public boolean isTestActive() { return bus.isTestActive(); }
    @Override public int ioWaitStates() { return bus.ioWaitStates(); }
    @Override public int acknowledgeInterrupt() { return bus.acknowledgeInterrupt(); }
    @Override public boolean isReady() { return bus.isReady(); }
    @Override public boolean isBusRequested() { return bus.isBusRequested(); }
    @Override public void grantBusCycle() { bus.grantBusCycle(); }
    @Override public void advance(int cycles) { bus.advance(cycles); }
}
