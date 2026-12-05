/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.plugins.device.ibmxt.api.XtCheckContext;

/** The two PPI error latches and the global NMI enable at port A0h. */
final class XtNmi implements XtCheckContext {
    private static final int RAM_PARITY = 0x80;
    private static final int IO_CHANNEL_CHECK = 0x40;

    private final Runnable signalCpu;
    private boolean enabled;
    private int inhibitedChecks;
    private int latchedChecks;

    XtNmi(Runnable signalCpu) {
        this.signalCpu = signalCpu;
    }

    @Override public String getName() { return "IBM PC/XT parity and channel checks"; }

    synchronized void reset() {
        enabled = false;
        inhibitedChecks = latchedChecks = 0;
    }

    synchronized void setEnabled(boolean enabled) {
        boolean risingEdge = enabled && !this.enabled && latchedChecks != 0;
        this.enabled = enabled;
        if (risingEdge) signalCpu.run();
    }

    synchronized void setPortB(int portB) {
        inhibitedChecks = ((portB & 0x10) << 3) | ((portB & 0x20) << 1);
        latchedChecks &= ~inhibitedChecks;
    }

    synchronized int portC() {
        return latchedChecks;
    }

    @Override public void signalRamParityError() { latch(RAM_PARITY); }
    @Override public void signalIoChannelCheck() { latch(IO_CHANNEL_CHECK); }

    private synchronized void latch(int check) {
        boolean risingEdge = enabled && latchedChecks == 0;
        latchedChecks |= check & ~inhibitedChecks;
        if (risingEdge && latchedChecks != 0) signalCpu.run();
    }
}
