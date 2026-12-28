/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus.api;

import net.jcip.annotations.Immutable;

/**
 * Models of the ZX Spectrum: their memory, timing and differences of the ULA.
 * <p>
 * Positions in a frame are T-states (CPU cycles) since the start of the frame interrupt.
 */
@Immutable
public enum ModelProfile {
    ZX_SPECTRUM_48K("ZX Spectrum 48K", 3, 1, Paging.NONE, Timing.PAL, Ear.ISSUE_3, Joystick.NONE),
    ZX_SPECTRUM_16K("ZX Spectrum 16K", 1, 1, Paging.NONE, Timing.PAL, Ear.ISSUE_2, Joystick.NONE),
    ZX_SPECTRUM_48K_ISSUE_2("ZX Spectrum 48K Issue 2", 3, 1, Paging.NONE, Timing.PAL, Ear.ISSUE_2, Joystick.NONE),
    ZX_SPECTRUM_48K_ISSUE_3("ZX Spectrum 48K Issue 3", 3, 1, Paging.NONE, Timing.PAL, Ear.ISSUE_3, Joystick.NONE),
    ZX_SPECTRUM_48K_NTSC("ZX Spectrum 48K NTSC", 3, 1, Paging.NONE, Timing.NTSC, Ear.ISSUE_3, Joystick.NONE),
    ZX_SPECTRUM_PLUS("ZX Spectrum+", 3, 1, Paging.NONE, Timing.PAL, Ear.ISSUE_3, Joystick.NONE),
    ZX_SPECTRUM_128K("ZX Spectrum 128K", 8, 2, Paging.SPECTRUM_128, Timing.SPECTRUM_128, Ear.ISSUE_3, Joystick.NONE),
    ZX_SPECTRUM_PLUS_2("ZX Spectrum +2", 8, 2, Paging.SPECTRUM_128, Timing.SPECTRUM_128, Ear.ISSUE_3,
            Joystick.SINCLAIR),
    ZX_SPECTRUM_PLUS_2A("ZX Spectrum +2A", 8, 4, Paging.AMSTRAD, Timing.AMSTRAD, Ear.DIRECT, Joystick.SINCLAIR),
    ZX_SPECTRUM_PLUS_2B("ZX Spectrum +2B", 8, 4, Paging.AMSTRAD, Timing.AMSTRAD, Ear.DIRECT, Joystick.SINCLAIR),
    ZX_SPECTRUM_PLUS_3("ZX Spectrum +3", 8, 4, Paging.AMSTRAD, Timing.AMSTRAD, Ear.DIRECT, Joystick.SINCLAIR),
    TIMEX_TC2048("Timex TC2048", 3, 1, Paging.TIMEX, Timing.TIMEX, Ear.DIRECT, Joystick.KEMPSTON),
    PENTAGON_128K("Pentagon 128K", 8, 2, Paging.PENTAGON, Timing.PENTAGON, Ear.ISSUE_3, Joystick.KEMPSTON),
    DIDAKTIK_GAMA_89("Didaktik Gama '89", 5, 1, Paging.GAMA, Timing.PAL, Ear.ISSUE_3, Joystick.GAMA);

    public static final int SCREEN_WIDTH = 256;
    public static final int SCREEN_HEIGHT = 192;
    private static final int BITMAP_START = 0x4000;
    private static final int ATTRIBUTES_START = 0x5800;
    private static final int SNOW_LEAD_TSTATES = 4; // the first refresh which disturbs a line comes before contention
    private static final int SCREEN_FETCH_TSTATES = SCREEN_WIDTH / 2;
    private static final int FLOATING_BUS_OFFSET = 3;

    public final String displayName;
    /**
     * Number of RAM banks of 16 kB.
     */
    public final int ramBanks;
    /**
     * Number of ROM pages of 16 kB.
     */
    public final int romPages;
    public final Paging paging;
    /**
     * Joystick ports built in the computer.
     */
    public final Joystick joystick;
    /**
     * Lines of a frame before the first line of the bitmap.
     */
    public final int linesBeforeScreen;
    public final int frameLines;
    public final int lineTstates;
    public final int frameTstates;
    /**
     * Length of the frame interrupt.
     */
    public final int interruptTstates;
    /**
     * Position in a frame where the ULA starts to slow down the CPU.
     */
    public final int firstContendedTstate;
    /**
     * Position in a frame where the ULA starts to draw the bitmap.
     */
    public final int firstPixelTstate;
    private final Timing timing;
    private final Ear ear;

    ModelProfile(String displayName, int ramBanks, int romPages, Paging paging, Timing timing, Ear ear,
                 Joystick joystick) {
        this.displayName = displayName;
        this.ramBanks = ramBanks;
        this.romPages = romPages;
        this.paging = paging;
        this.joystick = joystick;
        this.linesBeforeScreen = timing.linesBeforeScreen;
        this.frameLines = timing.linesBeforeScreen + SCREEN_HEIGHT + timing.linesAfterScreen;
        this.lineTstates = timing.lineTstates;
        this.frameTstates = frameLines * lineTstates;
        this.interruptTstates = timing.interruptTstates;
        this.firstContendedTstate = timing.firstContendedTstate;
        this.firstPixelTstate = timing.firstPixelTstate;
        this.timing = timing;
        this.ear = ear;
    }

    /**
     * Returns the address of 8 pixels in the bitmap. Lines are interleaved: the address has bits
     * {@code 010 y7 y6 y2 y1 y0 y5 y4 y3 c4 c3 c2 c1 c0}.
     *
     * @param y      line, 0 - 191
     * @param column column of 8 pixels, 0 - 31
     * @return address
     */
    public static int bitmapAddress(int y, int column) {
        return BITMAP_START | ((y & 0xC0) << 5) | ((y & 0x07) << 8) | ((y & 0x38) << 2) | column;
    }

    /**
     * Returns the address of the attribute of 8 x 8 pixels.
     *
     * @param y      line, 0 - 191
     * @param column column of 8 pixels, 0 - 31
     * @return address
     */
    public static int attributeAddress(int y, int column) {
        return ATTRIBUTES_START + (y >> 3) * 32 + column;
    }

    /**
     * Returns how long the CPU waits if it starts to read or write the contended memory.
     *
     * @param frameTstate position in the frame
     * @return number of T-states
     */
    public int getContention(int frameTstate) {
        int position = frameTstate - firstContendedTstate;
        if (position < 0 || position / lineTstates >= SCREEN_HEIGHT) {
            return 0;
        }
        int inLine = position % lineTstates;
        return inLine < timing.contendedTstates ? timing.contention[inLine & 7] : 0;
    }

    /**
     * Returns how long the CPU waits in a cycle without a read or write, if the address of the contended memory is on the
     * address bus. The ULA of Amstrad models recognizes only real reads and writes.
     *
     * @param frameTstate position in the frame
     * @return number of T-states
     */
    public int getInternalContention(int frameTstate) {
        return timing == Timing.AMSTRAD ? 0 : getContention(frameTstate);
    }

    /**
     * Returns how long the CPU waits if it starts to read or write a port.
     *
     * @param frameTstate position in the frame
     * @param port        16-bit port address
     * @param contended   true if the port address, taken as a memory address, is in the contended memory
     * @return number of T-states
     */
    public int getPortContention(int frameTstate, int port, boolean contended) {
        if (timing == Timing.PENTAGON || timing == Timing.AMSTRAD) {
            return 0;
        }
        int wait = contended ? getContention(frameTstate) : 0;
        if (isUlaPort(port) || isTimexPort(port)) {
            return wait + getContention(frameTstate + wait + 1);
        }
        if (contended) {
            for (int cycle = 1; cycle < 4; cycle++) {
                wait += getContention(frameTstate + wait + cycle);
            }
        }
        return wait;
    }

    /**
     * Returns the address in the screen memory which the ULA reads, so its value is on the data bus.
     *
     * @param frameTstate position in the frame
     * @return address, or -1 if the data bus is idle
     */
    public int getFloatingBusAddress(int frameTstate) {
        int position = frameTstate - firstContendedTstate - FLOATING_BUS_OFFSET;
        if (!timing.floatingBus || position < 0) {
            return -1;
        }
        int y = position / lineTstates;
        int inLine = position % lineTstates;
        if (y >= SCREEN_HEIGHT || inLine >= SCREEN_FETCH_TSTATES || (inLine & 7) >= 4) {
            return -1;
        }
        int column = inLine / 8 * 2 + ((inLine & 2) >>> 1);
        return (inLine & 1) == 0 ? bitmapAddress(y, column) : attributeAddress(y, column);
    }

    /**
     * Tells whether the snow effect appears on the screen. Only the original Sinclair ULA has it.
     *
     * @return true if the model has the snow effect
     */
    public boolean hasSnow() {
        return paging == Paging.NONE || paging == Paging.SPECTRUM_128;
    }

    /**
     * Tells whether the ULA reads the screen one cycle later against the interrupt than positions in this profile say. A
     * 48K can have either timing; the early one is the default.
     *
     * @return true if the model has the late timing by default
     */
    public boolean hasLateTiming() {
        return timing == Timing.SPECTRUM_128;
    }

    /**
     * Tells how often the border can change its colour. The ULA takes the colour every 4 cycles, Pentagon every cycle.
     *
     * @return true if the border can change every cycle
     */
    public boolean hasFineBorder() {
        return paging == Paging.PENTAGON;
    }

    /**
     * Finds the 8 pixels which the ULA reads from a wrong address, because the CPU refreshed the contended memory at the
     * same time. If the column is even, the ULA uses 7 bits of register R instead of its own ones. If it is odd, the ULA
     * reads nothing, and repeats the previous column.
     *
     * @param frameTstate position in the frame right after the refresh
     * @return line * 32 + column, or -1 if the ULA is not disturbed
     */
    public int getSnowCell(int frameTstate) {
        int position = frameTstate - firstContendedTstate + SNOW_LEAD_TSTATES;
        if (!hasSnow() || position < 0) {
            return -1;
        }
        int y = position / lineTstates;
        int inLine = position % lineTstates;
        if (y >= SCREEN_HEIGHT || inLine >= SCREEN_FETCH_TSTATES) {
            return -1;
        }
        int cell = y * 32 + inLine / 4;
        switch (inLine & 7) {
            case 0:
                return cell;
            case 2:
                return cell + 1;
            default:
                return -1;
        }
    }

    /**
     * Tells whether the ULA answers on a port.
     *
     * @param port port address, only its low byte matters
     * @return true if the port is of the ULA
     */
    public boolean isUlaPort(int port) {
        return paging == Paging.TIMEX || paging == Paging.PENTAGON ? (port & 0xFF) == 0xFE : (port & 1) == 0;
    }

    private boolean isTimexPort(int port) {
        return paging == Paging.TIMEX && ((port & 0xFF) == 0xF4 || (port & 0xFF) == 0xFF);
    }

    /**
     * Tells what the ULA reads from the EAR input if no tape is connected. On older models, it is the last output.
     *
     * @param earOutput last output to EAR (speaker)
     * @param micOutput last output to MIC
     * @return level of the EAR input
     */
    public boolean getEarFeedback(boolean earOutput, boolean micOutput) {
        return ear != Ear.DIRECT && earOutput || ear == Ear.ISSUE_2 && micOutput;
    }

    /**
     * Returns the level of the speaker.
     *
     * @param earOutput last output to EAR (speaker)
     * @param micOutput last output to MIC
     * @return level from -1 to 1
     */
    public double getSpeakerLevel(boolean earOutput, boolean micOutput) {
        double[] volts = ear.volts;
        double level = volts[(earOutput ? 2 : 0) | (micOutput ? 1 : 0)];
        return 2 * (level - volts[0]) / (volts[3] - volts[0]) - 1;
    }

    /**
     * Hardware which pages the memory.
     */
    public enum Paging {NONE, SPECTRUM_128, AMSTRAD, TIMEX, PENTAGON, GAMA}

    /**
     * Built-in joystick ports. {@link #SINCLAIR} has two ports which press keys, {@link #GAMA} has two ports of the
     * 8255A chip.
     */
    public enum Joystick {NONE, SINCLAIR, KEMPSTON, GAMA}

    private enum Ear {
        ISSUE_2(0.39, 0.73, 3.66, 3.79),
        ISSUE_3(0.34, 0.66, 3.56, 3.70),
        DIRECT(0.34, 0.66, 3.56, 3.70);

        // Voltages for EAR and MIC outputs: 00, 01, 10, 11
        private final double[] volts;

        Ear(double... volts) {
            this.volts = volts;
        }
    }

    private enum Timing {
        PAL(64, 56, 224, 32, 14335, 14336, true, SCREEN_FETCH_TSTATES, 6, 5, 4, 3, 2, 1, 0, 0),
        NTSC(40, 32, 224, 32, 8959, 8960, true, SCREEN_FETCH_TSTATES, 6, 5, 4, 3, 2, 1, 0, 0),
        SPECTRUM_128(63, 56, 228, 36, 14361, 14362, true, SCREEN_FETCH_TSTATES, 6, 5, 4, 3, 2, 1, 0, 0),
        AMSTRAD(63, 56, 228, 32, 14361, 14365, false, SCREEN_FETCH_TSTATES + 1, 1, 0, 7, 6, 5, 4, 3, 2),
        TIMEX(64, 56, 224, 32, 14320, 14321, false, SCREEN_FETCH_TSTATES, 6, 5, 4, 3, 2, 1, 0, 0),
        PENTAGON(80, 48, 224, 36, 17987, 17988, false, SCREEN_FETCH_TSTATES, 0, 0, 0, 0, 0, 0, 0, 0);

        private final int linesBeforeScreen;
        private final int linesAfterScreen;
        private final int lineTstates;
        private final int interruptTstates;
        private final int firstContendedTstate;
        private final int firstPixelTstate;
        private final boolean floatingBus;
        private final int contendedTstates; // in a line
        private final int[] contention;

        Timing(int linesBeforeScreen, int linesAfterScreen, int lineTstates, int interruptTstates,
               int firstContendedTstate, int firstPixelTstate, boolean floatingBus, int contendedTstates,
               int... contention) {
            this.linesBeforeScreen = linesBeforeScreen;
            this.linesAfterScreen = linesAfterScreen;
            this.lineTstates = lineTstates;
            this.interruptTstates = interruptTstates;
            this.firstContendedTstate = firstContendedTstate;
            this.firstPixelTstate = firstPixelTstate;
            this.floatingBus = floatingBus;
            this.contendedTstates = contendedTstates;
            this.contention = contention;
        }
    }
}
