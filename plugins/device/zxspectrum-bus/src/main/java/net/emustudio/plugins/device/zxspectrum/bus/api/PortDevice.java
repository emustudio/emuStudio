/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus.api;

import net.emustudio.emulib.plugin.device.DeviceContext;

/**
 * Device which decodes more than the low byte of the port address, or which does not answer all the time.
 * <p>
 * The bus asks it at each access. If no device answers, the CPU reads the floating bus. A device which would return 0xFF
 * instead would hide it.
 */
public interface PortDevice extends DeviceContext<Byte> {

    /**
     * Tells whether the device answers now.
     *
     * @param port 16-bit address of the port
     * @return true if {@link #read(int)} should be called
     */
    boolean canRead(int port);

    /**
     * Tells whether the device accepts a value now.
     *
     * @param port 16-bit address of the port
     * @return true if {@link #write(int, Object)} should be called
     */
    boolean canWrite(int port);

    @Override
    default Class<Byte> getDataType() {
        return Byte.class;
    }

    @Override
    default boolean canRead() {
        return true;
    }

    @Override
    default boolean canWrite() {
        return true;
    }
}
