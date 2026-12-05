/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt.api;

import net.emustudio.emulib.plugin.Context;

/** Error inputs to the IBM 5160 motherboard's non-maskable interrupt circuit. */
public interface XtCheckContext extends Context {
    /** Report a detected motherboard RAM parity error. */
    void signalRamParityError();

    /** Report an I/O channel check from an expansion adapter. */
    void signalIoChannelCheck();
}
