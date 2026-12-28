/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.cpu.zilogZ80.api;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.jcip.annotations.ThreadSafe;

/**
 * Context of the Zilog Z80 CPU for devices.
 * <p>
 * Devices which work with the Intel 8080 can look up {@link Context8080}; the Z80 provides both contexts. Interrupts
 * signalled by {@link #signalInterrupt(byte[])} depend on the interrupt mode which the program sets:
 * <ul>
 *   <li>IM 0: the data is the instruction {@code RST n}, or {@code CALL nn} (0xCD, the low and the high byte of the
 *       address), as on the 8080. Other instructions are not supported and the interrupt is lost.</li>
 *   <li>IM 1: the data is ignored, the CPU calls 0038h.</li>
 *   <li>IM 2: the first byte is the low byte of the address in the table of interrupt routines; register I is the high
 *       byte.</li>
 * </ul>
 * Empty data means that nothing is on the data bus, so the CPU reads 0xFF.
 * <p>
 * Devices are attached to the port in the low byte of the I/O address, but {@link DeviceContext#read(int)} and
 * {@link DeviceContext#write(int, Object)} get the whole 16-bit address from the bus. Its high byte is register A for
 * {@code IN A,(n)} and {@code OUT (n),A}, and register B for the instructions which use register C. A device which needs
 * only the port number takes {@code address & 0xFF}.
 */
@ThreadSafe
public interface ContextZ80 extends Context8080 {

    /**
     * Signals a non-maskable interrupt. Any thread can call it.
     * <p>
     * Before the next instruction, the CPU calls 0066h and disables maskable interrupts until RETN.
     */
    void signalNonMaskableInterrupt();
}
