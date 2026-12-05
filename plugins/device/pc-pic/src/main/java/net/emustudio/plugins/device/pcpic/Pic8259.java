/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpic;

import net.emustudio.plugins.device.pcpic.api.PicContext;

/**
 * Single 8259A with edge-triggered inputs.
 */
final class Pic8259 implements PicContext {
    @Override
    public String getName() {
        return "Intel 8259A PIC";
    }

    synchronized Status snapshot() {
        return new Status(base, request, mask, service);
    }

    private int request, mask, service, base, phase, priority;
    private boolean single, icw4, autoEoi, rotateOnAutoEoi, readService, poll;

    static final class Status {
        final int vectorBase;
        final int request;
        final int mask;
        final int inService;

        private Status(int vectorBase, int request, int mask, int inService) {
            this.vectorBase = vectorBase;
            this.request = request;
            this.mask = mask;
            this.inService = inService;
        }
    }

    synchronized void reset() {
        request = service = mask = phase = priority = 0;
        base = 8;
        single = icw4 = autoEoi = rotateOnAutoEoi = readService = poll = false;
    }

    @Override
    public synchronized void raise(int irq) {
        request |= 1 << irq;
    }

    @Override
    public synchronized int acknowledge() {
        int irq = pending();
        if (irq < 0) return -1;
        request &= ~(1 << irq);
        if (!autoEoi) service |= 1 << irq;
        else if (rotateOnAutoEoi) priority = (irq + 1) & 7;
        return base + irq;
    }

    private int pending() {
        int active = first(service);
        int eligible = first(request & ~mask);
        if (eligible < 0 || active < 0) return eligible;
        return ((eligible - priority) & 7) < ((active - priority) & 7) ? eligible : -1;
    }

    private int first(int bits) {
        for (int i = 0; i < 8; i++) {
            int irq = (priority + i) & 7;
            if ((bits & (1 << irq)) != 0) return irq;
        }
        return -1;
    }

    @Override
    public synchronized Integer readData(int port) {
        if ((port & 1) != 0) return mask;
        if (poll) {
            poll = false;
            int vector = acknowledge();
            return vector < 0 ? 0 : 0x80 | (vector & 7);
        }
        return readService ? service : request;
    }

    @Override
    public synchronized void writeData(int port, Integer value) {
        if ((port & 1) != 0) {
            switch (phase) {
                case 2:
                    base = value & 0xf8;
                    phase = !single ? 3 : icw4 ? 4 : 0;
                    break;
                case 3:
                    phase = icw4 ? 4 : 0;
                    break;
                case 4:
                    autoEoi = (value & 2) != 0;
                    phase = 0;
                    break;
                default:
                    mask = value;
                    break;
            }
        } else if ((value & 0x10) != 0) {
            reset();
            single = (value & 2) != 0;
            icw4 = (value & 1) != 0;
            phase = 2;
        } else if ((value & 8) != 0) {
            if ((value & 2) != 0) readService = (value & 1) != 0;
            poll = (value & 4) != 0;
        } else {
            int irq = (value & 0x40) != 0 ? value & 7 : first(service);
            if ((value & 0x20) != 0 && irq >= 0) service &= ~(1 << irq);
            if ((value & 0x80) != 0 && irq >= 0) priority = (irq + 1) & 7;
            if ((value & 0x60) == 0) rotateOnAutoEoi = (value & 0x80) != 0;
        }
    }
}
