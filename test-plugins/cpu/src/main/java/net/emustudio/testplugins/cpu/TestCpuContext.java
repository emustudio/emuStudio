/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.testplugins.cpu;

import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.DeviceContext;

public interface TestCpuContext extends CPUContext {

    /**
     * Connects a device to a port.
     *
     * @throws IllegalArgumentException if the port is already used
     */
    void attachDevice(int port, DeviceContext<Byte> device);
}
