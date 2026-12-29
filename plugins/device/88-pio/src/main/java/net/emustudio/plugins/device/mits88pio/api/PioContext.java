/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio.api;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.jcip.annotations.ThreadSafe;

/**
 * Pins of the 88-4PIO board, for a device connected to it. The board has two channels per 6820 chip: channel 0 is side A
 * of the first chip, channel 1 is its side B, channel 2 is side A of the second chip, and so on.
 * <p>
 * Methods {@link #read(int)} and {@link #write(int, Object)} access the registers through absolute CPU ports, as the CPU
 * does.
 * <p>
 * The board synchronizes on this object, and it holds the lock while it calls a {@link Peripheral}. A peripheral which
 * shares its state with other threads should guard it with the same lock.
 */
@ThreadSafe
public interface PioContext extends DeviceContext<Byte> {

    /**
     * Returns the number of channels.
     *
     * @return 2 - 8, always the same
     */
    int getChannelCount();

    /**
     * Connects a device to the board. The device gets the current state of the output pins, and it is reset.
     *
     * @param peripheral the device
     * @throws IllegalStateException if another device is connected
     */
    void attachPeripheral(Peripheral peripheral);

    /**
     * Disconnects a device. Nothing happens if the device is not connected.
     *
     * @param peripheral the device
     */
    void detachPeripheral(Peripheral peripheral);

    /**
     * Sets input pins of a channel. Pins used as outputs ignore it.
     *
     * @param channel channel
     * @param data    levels of the pins, 0 - 255
     * @throws IllegalArgumentException if the board does not have the channel
     */
    void setInputPins(int channel, int data);

    /**
     * Sets the control input line 1 (CA1 or CB1) of a channel.
     *
     * @param channel channel
     * @param high    level of the line
     * @throws IllegalArgumentException if the board does not have the channel
     */
    void setControlLine1(int channel, boolean high);

    /**
     * Sets the control line 2 (CA2 or CB2) of a channel. The board ignores it if the line is used as an output.
     *
     * @param channel channel
     * @param high    level of the line
     * @throws IllegalArgumentException if the board does not have the channel
     */
    void setControlLine2(int channel, boolean high);

    /**
     * Returns output pins of a channel.
     *
     * @param channel channel
     * @return levels of the pins, 0 - 255. Pins used as inputs are 0.
     * @throws IllegalArgumentException if the board does not have the channel
     */
    int getOutputPins(int channel);

    /**
     * Tells which pins of a channel are outputs.
     *
     * @param channel channel
     * @return mask with 1 for each output pin
     * @throws IllegalArgumentException if the board does not have the channel
     */
    int getOutputMask(int channel);

    /**
     * Device connected to the board. The board calls it with the lock of the context held.
     */
    interface Peripheral {

        /**
         * Returns the title of the device. The window of the board shows it.
         *
         * @return the title, e.g. "MITS 88-HDSK"; always the same
         */
        String getTitle();

        /**
         * The CPU wrote the data or the data direction register of a channel.
         *
         * @param channel    channel
         * @param data       levels of the output pins
         * @param outputMask mask with 1 for each output pin
         */
        void outputChanged(int channel, int data, int outputMask);

        /**
         * The control line 2 of a channel, used as an output, has changed.
         *
         * @param channel channel
         * @param high    level of the line
         */
        void controlOutputChanged(int channel, boolean high);

        /**
         * The board was reset.
         */
        void reset();
    }
}
