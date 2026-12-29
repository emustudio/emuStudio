/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus;

import net.jcip.annotations.ThreadSafe;

/**
 * Ports of the 8255A chip in Didaktik Gama, in mode 0. Two joysticks are connected to ports A and B, and bit 0 of port C
 * selects the upper 32 kB of RAM.
 */
@ThreadSafe
final class GamaPorts {
    private static final int PORT_A = 0;
    private static final int PORT_B = 1;
    private static final int PORT_C = 2;
    private static final int ALL_INPUTS = 0x9B;
    private static final int DISCONNECTED = 0xFF;

    private final int[] outputs = new int[3]; // guarded by this
    private final int[] joysticks = {DISCONNECTED, DISCONNECTED}; // guarded by this
    private int control = ALL_INPUTS; // guarded by this

    static boolean isPort(int port) {
        return (port & 0x9F) == 0x1F;
    }

    private static int register(int port) {
        return (port >>> 5) & 3;
    }

    synchronized void reset() {
        setMode(ALL_INPUTS);
    }

    synchronized void setJoystick(int joystick, int directions) {
        joysticks[joystick == 1 ? PORT_A : PORT_B] = directions < 0 ? DISCONNECTED : directions;
    }

    synchronized int read(int port) {
        int inputs = inputs(register(port));
        switch (register(port)) {
            case PORT_A:
            case PORT_B:
                return inputs == 0 ? outputs[register(port)] : joysticks[register(port)];
            case PORT_C:
                return outputs[PORT_C] & ~inputs | inputs;
            default:
                return 0xFF;
        }
    }

    synchronized void write(int port, int value) {
        int register = register(port);
        if (register <= PORT_C) {
            outputs[register] = value;
        } else if ((value & 0x80) != 0) {
            setMode(value);
        } else {
            int bit = 1 << ((value >>> 1) & 7);
            outputs[PORT_C] = (value & 1) == 0 ? outputs[PORT_C] & ~bit : outputs[PORT_C] | bit;
        }
    }

    synchronized int getRamPage() {
        return outputs[PORT_C] & ~inputs(PORT_C) & 1;
    }

    private void setMode(int value) {
        control = value;
        outputs[PORT_A] = outputs[PORT_B] = outputs[PORT_C] = 0;
    }

    /**
     * Returns the pins of a port which are inputs.
     */
    private int inputs(int register) {
        switch (register) {
            case PORT_A:
                return (control & 0x10) == 0 ? 0 : 0xFF;
            case PORT_B:
                return (control & 0x02) == 0 ? 0 : 0xFF;
            default:
                return ((control & 0x08) == 0 ? 0 : 0xF0) | ((control & 0x01) == 0 ? 0 : 0x0F);
        }
    }
}
