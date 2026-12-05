/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.plugins.device.ibmxt.api.XtCheckContext;

/** The PPI error latches, 8087 interrupt input, and NMI enable at port A0h. */
final class XtNmi implements XtCheckContext {
    private static final int RAM_PARITY = 0x80;
    private static final int IO_CHANNEL_CHECK = 0x40;

    private final Runnable signalCpu;
    private boolean enabled;
    private boolean coprocessorInterrupt;
    private int inhibitedChecks;
    private int latchedChecks;

    XtNmi(Runnable signalCpu) {
        this.signalCpu = signalCpu;
    }

    @Override public String getName() { return "IBM PC/XT parity and channel checks"; }

    synchronized void reset() {
        enabled = coprocessorInterrupt = false;
        inhibitedChecks = latchedChecks = 0;
    }

    synchronized void setEnabled(boolean enabled) {
        boolean previous = lineActive();
        this.enabled = enabled;
        signalRisingEdge(previous);
    }

    synchronized void setCoprocessorInterrupt(boolean asserted) {
        boolean previous = lineActive();
        coprocessorInterrupt = asserted;
        signalRisingEdge(previous);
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
        boolean previous = lineActive();
        latchedChecks |= check & ~inhibitedChecks;
        signalRisingEdge(previous);
    }

    private boolean lineActive() {
        return enabled && (latchedChecks != 0 || coprocessorInterrupt);
    }

    private void signalRisingEdge(boolean previous) {
        if (!previous && lineActive()) signalCpu.run();
    }
}
