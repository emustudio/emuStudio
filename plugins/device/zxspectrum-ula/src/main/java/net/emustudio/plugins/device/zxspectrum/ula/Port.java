/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.jcip.annotations.ThreadSafe;

/**
 * Port FEh of the ULA. Writing sets the border colour, the speaker (EAR) and the tape output (MIC); reading returns the
 * keys of the half-rows selected by zero bits in the high byte of the address, and the tape input.
 * <p>
 * In Timex computers, port FFh controls the video mode.
 */
@ThreadSafe
public class Port implements DeviceContext<Byte> {
    public static final int NUMBER = 0xFE;
    public static final int TIMEX_CONTROL = 0xFF;
    private static final int MIC = 0x08;
    private static final int EAR_OUTPUT = 0x10;
    private static final int EAR_INPUT = 0x40;
    private static final int TIMEX_INTERRUPT_DISABLED = 0x40;

    private final ZxSpectrumBus bus;
    private final ModelProfile profile;
    private final Keyboard keyboard;
    private final Joystick joystick;
    private final Screen screen;
    private final Beeper beeper;
    private volatile int output;

    public Port(ZxSpectrumBus bus, Keyboard keyboard, Joystick joystick, Screen screen, Beeper beeper) {
        this.bus = bus;
        this.profile = bus.getProfile();
        this.keyboard = keyboard;
        this.joystick = joystick;
        this.screen = screen;
        this.beeper = beeper;
    }

    /**
     * Attaches this object to all ports of the bus on which the ULA answers.
     */
    void attach() {
        for (int port = 0; port <= 0xFF; port++) {
            if (profile.isUlaPort(port) || isTimexControl(port)) {
                bus.attachDevice(port, this);
            }
        }
    }

    void detach() {
        for (int port = 0; port <= 0xFF; port++) {
            bus.detachDevice(port, this);
        }
    }

    void reset() {
        output = 0;
    }

    boolean isInterruptEnabled() {
        return (screen.getTimexControl() & TIMEX_INTERRUPT_DISABLED) == 0;
    }

    private boolean isTimexControl(int port) {
        return profile.paging == ModelProfile.Paging.TIMEX && (port & 0xFF) == TIMEX_CONTROL;
    }

    @Override
    public Class<Byte> getDataType() {
        return Byte.class;
    }

    @Override
    public boolean canRead() {
        return true;
    }

    @Override
    public boolean canWrite() {
        return true;
    }

    /**
     * Reads the keyboard, joysticks which press keys, and the tape input in bit 6. If no tape is connected, older models
     * read their own output there. Bits 5 and 7 are always 1.
     *
     * @param address 16-bit address; the high byte selects the half-rows
     * @return keys of the selected half-rows in bits 0 - 4, 0 = pressed
     */
    @Override
    public Byte read(int address) {
        if (isTimexControl(address)) {
            return (byte) screen.getTimexControl();
        }
        int halfRows = (address >>> 8) & 0xFF;
        int keys = keyboard.read(halfRows) & joystick.readKeys(halfRows);
        int current = output;
        boolean ear = bus.isTapeEarDriven() ? bus.isTapeEarHigh()
                : profile.getEarFeedback((current & EAR_OUTPUT) != 0, (current & MIC) != 0);
        return (byte) (ear ? keys | EAR_INPUT : keys & ~EAR_INPUT);
    }

    /**
     * Sets the border colour from bits 0 - 2, MIC from bit 3 and the speaker from bit 4.
     *
     * @param address 16-bit address
     * @param value   value
     */
    @Override
    public void write(int address, Byte value) {
        if (isTimexControl(address)) {
            screen.setTimexControl(value & 0xFF);
        } else {
            output = value;
            screen.setBorder(value);
            beeper.setOutput((value & EAR_OUTPUT) != 0, (value & MIC) != 0);
        }
    }
}
