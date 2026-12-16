/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt.api;

import net.emustudio.emulib.plugin.Context;

/**
 * I/O port registrations for PC/XT expansion devices.
 */
public interface XtExpansionContext extends Context {
    /**
     * Claim a contiguous range until the returned attachment is closed.
     */
    Attachment attach(int base, int count, PortDevice device);

    interface Attachment extends AutoCloseable {
        @Override
        void close();
    }

    interface PortDevice {
        int read(int register);

        void write(int register, int data);

        default void advance(int cycles, int clockKhz) {
        }
    }
}
