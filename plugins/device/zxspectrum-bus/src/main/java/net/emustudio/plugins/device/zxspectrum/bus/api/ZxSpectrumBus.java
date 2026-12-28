/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus.api;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;

/**
 * Bus of the ZX Spectrum, between the CPU, memory and devices.
 * <p>
 * The CPU uses it as its memory. Each access of the CPU takes time, and the CPU waits if the ULA reads the screen at that
 * moment. Listeners of passed cycles therefore get cycles during instructions, not only after them. A device which is
 * called by the bus is up-to-date with all previous cycles.
 */
public interface ZxSpectrumBus extends ContextZ80, MemoryContext<Byte> {

    /**
     * Returns the model of the computer.
     *
     * @return model
     */
    ModelProfile getProfile();

    /**
     * Returns the position in the current frame. Only the emulation thread can call it.
     *
     * @return number of cycles since the start of the frame interrupt
     */
    int getFrameCycle();

    /**
     * Attaches a device to a port. Several devices can share it: the CPU reads bits which are 1 in all of them, and writes
     * to all of them. A device which does not answer on the whole 16-bit address returns 0xFF.
     *
     * @param port   low byte of the port address
     * @param device device
     * @return true
     */
    @Override
    boolean attachDevice(int port, DeviceContext<Byte> device);

    /**
     * Detaches one of devices on a port. Nothing happens if it is not attached.
     *
     * @param port   low byte of the port address
     * @param device device
     */
    void detachDevice(int port, DeviceContext<Byte> device);

    /**
     * Reads the screen which the ULA shows, without side effects. Models with 128 kB have two screens.
     *
     * @param address address from 0x4000 to 0x7FFF
     * @return value
     */
    byte readScreenMemory(int address);

    /**
     * Reads 8 pixels and their attribute as the ULA does when the beam comes to them. If the CPU disturbs the ULA, it
     * reads them from another address; this is the snow effect. Only the emulation thread can call it.
     *
     * @param y      line, 0 - 191
     * @param column column of 8 pixels, 0 - 31
     * @return pixels in the high byte, attribute in the low byte
     */
    int fetchScreen(int y, int column);

    /**
     * Sets the state of a joystick connected to a Kempston port or to a port of Didaktik Gama. Any thread can call it.
     *
     * @param joystick   1 or 2; the Kempston port is only one
     * @param directions bits 0 - 4: right, left, down, up, fire (1 = pressed); or -1 if the joystick is not connected
     */
    void setJoystickInput(int joystick, int directions);

    /**
     * Returns the level of the tape input.
     *
     * @return true if it is high; false if it is low or nothing drives it
     */
    boolean isTapeEarHigh();

    /**
     * Tells whether a tape player drives the tape input. The player starts it by writing to the bus as to a
     * {@link DeviceContext}.
     *
     * @return true if the tape input is driven
     */
    boolean isTapeEarDriven();

    /**
     * Stops driving the tape input.
     */
    void releaseTapeEarLine();
}
