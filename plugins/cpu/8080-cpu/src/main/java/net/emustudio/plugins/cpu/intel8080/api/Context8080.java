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
package net.emustudio.plugins.cpu.intel8080.api;

import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.jcip.annotations.ThreadSafe;

/**
 * Context of the Intel 8080 CPU for devices. Devices are attached to I/O ports, and they can interrupt the CPU.
 * <p>
 * The Zilog Z80 CPU provides this context too.
 */
@ThreadSafe
public interface Context8080 extends CPUContext {

    /**
     * Attaches a device to an I/O port. Instructions IN and OUT then call {@link DeviceContext#read(int)} and
     * {@link DeviceContext#write(int, Object)} with the port number. The Z80 passes a 16-bit address instead, with the
     * port number in the low byte. An unattached port reads as {@code 0xFF}.
     *
     * @param port   port number, 0 - 255
     * @param device the device
     * @return true if the device was attached, false if the port is taken already
     * @throws IllegalArgumentException if the port is not 0 - 255
     */
    boolean attachDevice(int port, DeviceContext<Byte> device);

    /**
     * Detaches a device from an I/O port. Nothing happens if the port is free.
     *
     * @param port port number, 0 - 255
     * @throws IllegalArgumentException if the port is not 0 - 255
     */
    void detachDevice(int port);

    /**
     * Signals an interrupt. Any thread can call it.
     * <p>
     * The device puts an instruction on the data bus: {@code RST n} (one byte), or {@code CALL nn} (three bytes: 0xCD, the
     * low and the high byte of the address). If the CPU has interrupts enabled before the next instruction, it accepts the
     * interrupt instead of executing the instruction, and disables interrupts. Otherwise the interrupt is lost. A newer
     * interrupt replaces an older one which was not accepted yet.
     *
     * @param data the instruction
     * @throws IllegalArgumentException if the instruction is not supported
     */
    void signalInterrupt(byte[] data);
}
