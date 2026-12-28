/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcparallel;

import net.emustudio.plugins.device.ibmxt.api.XtExpansionContext;

final class PrinterPort implements XtExpansionContext.PortDevice {
    private static final int STROBE = 0x01;
    private static final int INITIALIZE_HIGH = 0x04;
    private static final int SELECT = 0x08;
    private static final int ENABLE_IRQ = 0x10;
    private static final int BUSY_MICROSECONDS = 5;
    private static final int ACK_MICROSECONDS = 10;

    private final PrinterCapture capture;
    private final Runnable raiseInterrupt;
    private int data, control = SELECT | INITIALIZE_HIGH;
    // Store time as CPU cycles times 1000 so conversions preserve sub-microsecond fractions.
    private long strobeAge;
    private boolean handshaking, acknowledging;

    PrinterPort(PrinterCapture capture, Runnable raiseInterrupt) {
        this.capture = capture;
        this.raiseInterrupt = raiseInterrupt;
    }

    synchronized void reset() {
        data = 0;
        control = SELECT | INITIALIZE_HIGH;
        handshaking = acknowledging = false;
    }

    @Override
    public synchronized int read(int register) {
        switch (register) {
            case 0:
                return data;
            case 1: {
                boolean selected = selected();
                boolean room = capture.hasRoom();
                return (!handshaking && room && selected ? 0x80 : 0)
                        | (!acknowledging ? 0x40 : 0)
                        | (selected ? 0x10 : 0)
                        | (room ? 0x08 : 0);
            }
            case 2:
                return control | 0xe0;
            default:
                return 0xff;
        }
    }

    @Override
    public synchronized void write(int register, int value) {
        if (register == 0) {
            data = value & 0xff;
        } else if (register == 2) {
            int before = control;
            control = value & 0x1f;
            if ((control & INITIALIZE_HIGH) == 0) {
                handshaking = acknowledging = false;
            } else if (selected() && !handshaking && (before & STROBE) == 0 && (control & STROBE) != 0
                    && capture.append(data)) {
                handshaking = true;
                strobeAge = 0;
            }
        }
    }

    @Override
    public synchronized void advance(int cycles, int clockKhz) {
        if (!handshaking) return;
        strobeAge += cycles * 1_000L;
        if (!acknowledging && strobeAge >= BUSY_MICROSECONDS * (long) clockKhz) {
            acknowledging = true;
            if ((control & ENABLE_IRQ) != 0) raiseInterrupt.run();
        }
        if (strobeAge >= (BUSY_MICROSECONDS + ACK_MICROSECONDS) * (long) clockKhz) {
            handshaking = acknowledging = false;
        }
    }

    private boolean selected() {
        return (control & (SELECT | INITIALIZE_HIGH)) == (SELECT | INITIALIZE_HIGH);
    }
}
