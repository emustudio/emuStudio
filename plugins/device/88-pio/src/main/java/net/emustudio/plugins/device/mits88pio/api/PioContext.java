/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio.api;

import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.device.DeviceContext;

/**
 * Pin-level connection to 88-4PIO. Channels are PIA1-A, PIA1-B, PIA2-A, PIA2-B, etc.
 * Addressed data exchange uses the board's absolute I/O ports.
 * Implementations serialize accesses and peripheral callbacks on the context monitor.
 * Peripherals must use that same monitor for state shared with external threads.
 */
public interface PioContext extends DeviceContext<Integer, Integer> {
    @Override
    default Class<Integer> getReadType() {
        return Integer.class;
    }

    @Override
    default Class<Integer> getWriteType() {
        return Integer.class;
    }

    int getChannelCount();

    void attachPeripheral(Peripheral peripheral);

    void detachPeripheral(Peripheral peripheral);

    void setInputPins(int channel, int data);

    void setControlLine1(int channel, boolean high);

    void setControlLine2(int channel, boolean high);

    int getOutputPins(int channel);

    int getOutputMask(int channel);

    /**
     * Pin and control-line callbacks from the board to its attached device.
     */
    interface Peripheral extends Context {
        void outputChanged(int channel, int data, int outputMask);

        void controlOutputChanged(int channel, boolean high);

        void reset();
    }
}
