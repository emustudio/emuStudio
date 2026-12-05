/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.brainduck;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.cpu.CPUContext;

public interface BrainCPUContext extends CPUContext {
    void attachDevice(DeviceContext<Byte, Byte> device);

    void detachDevice();
}
