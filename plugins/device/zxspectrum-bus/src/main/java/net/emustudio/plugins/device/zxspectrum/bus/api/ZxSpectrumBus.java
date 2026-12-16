/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus.api;

import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;

import java.util.Optional;

/**
 * ZX Spectrum bus.
 * <p>
 * It's a proxy between CPU, memory and devices. Mostly due to contention, but also for CPU cycles synchronization
 * (devices are usually not connected to CPU directly).
 */
public interface ZxSpectrumBus extends DeviceContext<Byte, Byte>, MemoryContext<Byte>, ContextZ80, CPUContext.PassedCyclesListener {
    ModelProfile getProfile();

    /**
     * Reports whether paging writes are locked until reset.
     */
    boolean isPagingLocked();

    /**
     * Adds a device to a low-byte I/O slot. Several devices can respond at the same address.
     */
    @Override
    boolean attachDevice(int port, DeviceContext<Integer, Integer> device);

    /**
     * Reads the ULA's selected screen at the corresponding standard Spectrum address.
     */
    default byte readScreenMemory(int location) {
        return readMemoryNotContended(location);
    }

    /**
     * Installs a peripheral ROM overlay. Passing null detaches it.
     */
    void setRomOverlay(SpectrumRomOverlay overlay);

    /**
     * Drives a joystick connected to the bus. A negative value disconnects it.
     */
    void setJoystickInput(int port, int directions);

    boolean isTapeEarDriven();

    /**
     * Finds a port device that implements the requested type.
     */
    <T extends Context> Optional<T> findAttachedDevice(Class<T> deviceType);

    /**
     * Releases the tape EAR input so it reads idle low.
     */
    void releaseTapeEarLine();

    default boolean isInterruptSupported() {
        return true;
    }

    default boolean isPassedCyclesSupported() {
        return true;
    }

    /**
     * Read data from memory, a non-contended variant.
     * <p>
     * Under the hood it uses existing byte-memory. The reason for this method is the default readMemory() applies
     * contention on a specific memory location.
     *
     * @param location memory location
     * @return data read by memory
     */
    byte readMemoryNotContended(int location);

    /**
     * Write data from memory, a non-contended variant.
     * <p>
     * Under the hood it uses existing byte-memory. The reason for this method is the default writeMemory() applies
     * contention on a specific memory location.
     *
     * @param location memory location
     * @param data     data to write
     */
    void writeMemoryNotContended(int location, byte data);

}
