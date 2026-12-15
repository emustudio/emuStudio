/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh.commands;

import java.util.function.IntConsumer;

public final class SetCPUClockFrequency implements Command {
    private final IntConsumer setCpuFrequency;
    private int frequency;
    private int bytesRead;

    public SetCPUClockFrequency(IntConsumer setCpuFrequency) {
        this.setCpuFrequency = setCpuFrequency;
    }

    @Override
    public void write(byte data, Control control) {
        frequency |= (data & 0xFF) << (Byte.SIZE * bytesRead);
        if (++bytesRead == Integer.BYTES) {
            control.clearCommand();
            setCpuFrequency.accept(frequency);
        }
    }

    @Override
    public void start(Control control) {
        frequency = 0;
        bytesRead = 0;
        control.clearReadCommand();
    }
}
