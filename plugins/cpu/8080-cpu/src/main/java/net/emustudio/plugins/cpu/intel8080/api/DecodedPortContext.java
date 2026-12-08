/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

/** I/O device that decides whether it responds to the full port address. */
public interface DecodedPortContext extends DeviceContext<Integer, Integer> {
    boolean acceptsRead(int port);

    boolean acceptsWrite(int port);
}
