/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.bus.api;

/**
 * Immutable ZX Spectrum hardware definitions used by the bus, ULA, display, and beeper.
 *
 * <p>Each entry defines one model. Runtime state, such as cycle counters and selected memory
 * banks, belongs to the bus and devices, never to these shared enum instances. The CPU context
 * supplies the current clock.
 */
public enum ModelProfile {

    ZX_SPECTRUM_48K("ZX Spectrum 48K", 3, 1, Paging.LINEAR, Timing.PAL, Ear.LEGACY, Joystick.NONE),
    ZX_SPECTRUM_16K("Sinclair ZX Spectrum 16K", 1, 1, Paging.LINEAR, Timing.PAL, Ear.ISSUE_2, Joystick.NONE),
    ZX_SPECTRUM_48K_ISSUE_2("Sinclair ZX Spectrum 48K Issue 2", 3, 1, Paging.LINEAR, Timing.PAL, Ear.ISSUE_2, Joystick.NONE),
    ZX_SPECTRUM_48K_ISSUE_3("Sinclair ZX Spectrum 48K Issue 3", 3, 1, Paging.LINEAR, Timing.PAL, Ear.ISSUE_3, Joystick.NONE),
    ZX_SPECTRUM_48K_NTSC("Sinclair ZX Spectrum 48K NTSC", 3, 1, Paging.LINEAR, Timing.NTSC, Ear.ISSUE_3, Joystick.NONE),
    ZX_SPECTRUM_PLUS("Sinclair ZX Spectrum+", 3, 1, Paging.LINEAR, Timing.PAL, Ear.ISSUE_3, Joystick.NONE),
    ZX_SPECTRUM_128K("Sinclair ZX Spectrum 128K", 8, 2, Paging.SPECTRUM_128, Timing.SPECTRUM_128, Ear.ISSUE_3, Joystick.NONE),
    ZX_SPECTRUM_PLUS_2("Amstrad ZX Spectrum +2", 8, 2, Paging.SPECTRUM_128, Timing.SPECTRUM_128, Ear.ISSUE_3, Joystick.SINCLAIR),
    ZX_SPECTRUM_PLUS_2A("Amstrad ZX Spectrum +2A", 8, 4, Paging.AMSTRAD, Timing.AMSTRAD, Ear.DIRECT, Joystick.SINCLAIR),
    ZX_SPECTRUM_PLUS_2B("Amstrad ZX Spectrum +2B", 8, 4, Paging.AMSTRAD, Timing.AMSTRAD, Ear.DIRECT, Joystick.SINCLAIR),
    ZX_SPECTRUM_PLUS_3("Amstrad ZX Spectrum +3", 8, 4, Paging.AMSTRAD, Timing.AMSTRAD, Ear.DIRECT, Joystick.SINCLAIR),
    TIMEX_TC2048("Timex TC2048", 3, 1, Paging.TIMEX, Timing.TIMEX, Ear.DIRECT, Joystick.KEMPSTON),
    PENTAGON_128K("Pentagon 128K (1991)", 8, 2, Paging.PENTAGON, Timing.PENTAGON, Ear.ISSUE_3, Joystick.KEMPSTON),
    DIDAKTIK_GAMA_89("Didaktik Gama ’89", 5, 1, Paging.GAMA, Timing.PAL, Ear.ISSUE_3, Joystick.GAMA);

    /** Model used when the bus plugin settings omit the model. */
    public static final ModelProfile DEFAULT = ZX_SPECTRUM_48K;

    /** Model name used in device descriptions. */
    public final String displayName;
    public final int cpuFrequencyKhz;
    public final int ramBanks;
    public final int romPages;
    public final Paging paging;
    public final Joystick joystick;
    private final Timing timing;
    private final Ear ear;
    /** Visible bitmap dimensions in pixels. */
    public final int screenWidthPixels;
    /** Visible bitmap height in pixels. */
    public final int screenHeightPixels;
    /** Number of 8-pixel attribute cells per row. */
    public final int attributesWidth;
    /** Number of 8-pixel attribute rows. */
    public final int attributeHeight;
    /** Displayed border width on each horizontal side, in pixels. */
    public final int borderWidthPixels;
    /** CPU address of the bitmap in the current unbanked model. */
    public final int screenMemoryBase;
    /** CPU address of the attribute area in the current unbanked model. */
    public final int attributeMemoryBase;
    /** Border color selected on reset. */
    public final int defaultBorderColor;
    /** Number of frames between FLASH attribute swaps. */
    public final int flashSwapFrameCount;
    /** Value returned by an undriven bus and during interrupt acknowledge. */
    public final int undrivenBusDataByte;
    private final double[] beeperLevels;

    /**
     * Inclusive start of the RAM range slowed down by ULA screen fetches.
     */
    public final int contendedMemoryStart;
    /**
     * Inclusive end of the RAM range slowed down by ULA screen fetches.
     */
    public final int contendedMemoryEnd;
    /**
     * Border lines before the visible bitmap area starts.
     */
    public final int preScreenLines;
    /**
     * Border lines after the visible bitmap area ends.
     */
    public final int postScreenLines;
    /**
     * Number of T-states in one full raster line, including borders and blanking.
     */
    public final int displayLineTstates;
    /**
     * Duration of the frame interrupt pulse asserted by the ULA.
     */
    public final int interruptTstates;
    /**
     * First frame T-state where visible-line contention begins.
     */
    public final int firstContendedTstate;
    /**
     * Offset from {@link #firstContendedTstate} to the first floating-bus sample point.
     */
    public final int floatingBusSampleOffsetTstates;
    /**
     * Total frame height in raster lines, including top and bottom borders.
     */
    public final int frameLineCount;
    /**
     * Total number of T-states in one complete frame.
     */
    public final int displayFrameTstates;
    /**
     * Visible-line fetch window in T-states, covering bitmap and attribute reads.
     */
    public final int screenFetchCycles;
    /**
     * Absolute frame T-state of the first floating-bus sample on the first visible line.
     */
    public final long firstFloatingBusTstate;
    /**
     * Delay pattern repeated every 8 T-states while the ULA fetches screen data.
     */
    private final int[] contentionPattern;
    private final int[] contentionDelays;

    public enum Paging { LINEAR, SPECTRUM_128, AMSTRAD, TIMEX, PENTAGON, GAMA }

    public enum Joystick { NONE, SINCLAIR, KEMPSTON, GAMA }

    private enum Ear {
        LEGACY(0.34, 0.66, 3.56, 3.70),
        ISSUE_2(0.39, 0.73, 3.66, 3.79),
        ISSUE_3(0.34, 0.66, 3.56, 3.70),
        DIRECT(0.34, 0.66, 3.56, 3.70);

        private final double[] levels;

        Ear(double... voltages) {
            levels = normalizeBeeperVoltages(voltages);
        }
    }

    private enum Timing {
        PAL(3500, 64, 56, 224, 32, 14335, true, 6, 5, 4, 3, 2, 1, 0, 0),
        NTSC(3528, 40, 32, 224, 32, 8959, true, 6, 5, 4, 3, 2, 1, 0, 0),
        SPECTRUM_128(3547, 63, 56, 228, 36, 14361, true, 6, 5, 4, 3, 2, 1, 0, 0),
        AMSTRAD(3547, 63, 56, 228, 32, 14364, false, 7, 6, 5, 4, 3, 2, 1, 0),
        TIMEX(3500, 64, 56, 224, 32, 14320, false, 6, 5, 4, 3, 2, 1, 0, 0),
        PENTAGON(3584, 80, 48, 224, 36, 17987, false, 0);

        private final int cpuFrequencyKhz;
        private final int preScreenLines;
        private final int postScreenLines;
        private final int lineTstates;
        private final int interruptTstates;
        private final int firstContendedTstate;
        private final boolean floatingBus;
        private final int[] contention;

        Timing(int cpuFrequencyKhz, int preScreenLines, int postScreenLines, int lineTstates,
               int interruptTstates, int firstContendedTstate, boolean floatingBus, int... contention) {
            this.cpuFrequencyKhz = cpuFrequencyKhz;
            this.preScreenLines = preScreenLines;
            this.postScreenLines = postScreenLines;
            this.lineTstates = lineTstates;
            this.interruptTstates = interruptTstates;
            this.firstContendedTstate = firstContendedTstate;
            this.floatingBus = floatingBus;
            this.contention = contention;
        }
    }

    ModelProfile(String displayName, int ramBanks, int romPages, Paging paging, Timing timing,
                 Ear ear, Joystick joystick) {
        this.displayName = displayName;
        this.cpuFrequencyKhz = timing.cpuFrequencyKhz;
        this.ramBanks = ramBanks;
        this.romPages = romPages;
        this.paging = paging;
        this.timing = timing;
        this.ear = ear;
        this.joystick = joystick;
        this.screenWidthPixels = 256;
        this.screenHeightPixels = 192;
        this.attributesWidth = screenWidthPixels / 8;
        this.attributeHeight = screenHeightPixels / 8;
        this.borderWidthPixels = 48;
        this.screenMemoryBase = 0x4000;
        this.attributeMemoryBase = 0x5800;
        this.defaultBorderColor = 7;
        this.flashSwapFrameCount = 16;
        this.undrivenBusDataByte = 0xFF;
        this.beeperLevels = ear.levels;
        this.contendedMemoryStart = 0x4000;
        this.contendedMemoryEnd = 0x7FFF;
        this.preScreenLines = timing.preScreenLines;
        this.postScreenLines = timing.postScreenLines;
        this.displayLineTstates = timing.lineTstates;
        this.interruptTstates = timing.interruptTstates;
        this.firstContendedTstate = timing.firstContendedTstate;
        this.floatingBusSampleOffsetTstates = 3;
        this.contentionPattern = timing.contention;
        this.frameLineCount = preScreenLines + screenHeightPixels + postScreenLines;
        this.displayFrameTstates = frameLineCount * displayLineTstates;
        this.screenFetchCycles = attributesWidth * 4;
        this.firstFloatingBusTstate = (long) firstContendedTstate + floatingBusSampleOffsetTstates;
        this.contentionDelays = buildContentionDelays();
    }

    /**
     * Returns whether the address lies in the model's contended RAM window.
     */
    public boolean isContendedMemoryAddress(int location) {
        return timing != Timing.PENTAGON && location >= contendedMemoryStart && location <= contendedMemoryEnd;
    }

    /**
     * Returns the ULA-imposed wait-state penalty for a frame T-state.
     *
     * <p>The lookup wraps around frame boundaries so callers can pass absolute cycle counters.
     */
    public int contentionDelayAt(long cycle) {
        long normalized = cycle % displayFrameTstates;
        if (normalized < 0) {
            normalized += displayFrameTstates;
        }
        return contentionDelays[(int) normalized];
    }

    /**
     * Returns the extra wait states for an I/O access at the given frame T-state.
     *
     * <p>The rules match the 48K ULA behaviour:
     * <ul>
     * <li>contended odd ports apply up to four successive per-T-state delays</li>
     * <li>contended even ports apply one delay before T1 and one before T2</li>
     * <li>non-contended even ports still incur one delayed slot before T2</li>
     * <li>non-contended odd ports do not stall</li>
     * </ul>
     */
    public int portContentionDelay(long frameCycle, int portAddress) {
        return portContentionDelay(frameCycle, portAddress, isContendedMemoryAddress(portAddress));
    }

    public int portContentionDelay(long frameCycle, int portAddress, boolean contendedHighByte) {
        if (timing == Timing.PENTAGON || timing == Timing.AMSTRAD) {
            return 0;
        }
        long cycle = frameCycle;
        int delay = 0;

        if (contendedHighByte) {
            int currentDelay = contentionDelayAt(cycle);
            delay += currentDelay;
            cycle += currentDelay;
        }

        cycle++; // T1

        int lowPort = portAddress & 0xFF;
        if (isUlaPort(portAddress) || timing == Timing.TIMEX && (lowPort == 0xF4 || lowPort == 0xFF)) {
            return delay + contentionDelayAt(cycle);
        }

        if (!contendedHighByte) {
            return 0;
        }

        for (int i = 0; i < 3; i++) {
            int currentDelay = contentionDelayAt(cycle);
            delay += currentDelay;
            cycle += currentDelay + 1;
        }
        return delay;
    }

    /**
     * Returns whether the floating bus is driven by screen fetch data at this line-local cycle.
     */
    public boolean isFloatingBusDrivenAtCycle(int cycleInLine) {
        return timing.floatingBus && cycleInLine >= 0 && cycleInLine < screenFetchCycles && (cycleInLine & 7) < 4;
    }

    /**
     * Returns whether the driven floating-bus byte comes from attributes rather than bitmap data.
     */
    public boolean isFloatingBusAttributePhase(int cycleInLine) {
        return (cycleInLine & 1) == 1;
    }

    /**
     * Maps a driven floating-bus cycle to the screen or attribute column being fetched.
     */
    public int floatingBusColumnAt(int cycleInLine) {
        return (cycleInLine / 8) * 2 + ((cycleInLine & 2) >>> 1);
    }

    private int[] buildContentionDelays() {
        int[] contentionDelays = new int[displayFrameTstates];
        int patternSize = contentionPattern.length;

        for (int line = 0; line < screenHeightPixels; line++) {
            int lineStart = firstContendedTstate + line * displayLineTstates;
            for (int cycle = 0; cycle < screenFetchCycles; cycle += patternSize) {
                for (int phase = 0; phase < patternSize; phase++) {
                    int delay = contentionPattern[phase];
                    contentionDelays[lineStart + cycle + phase] = delay;
                }
            }
        }

        return contentionDelays;
    }

    /**
     * Returns the Spectrum bitmap memory address for a pixel row and 8-pixel column.
     */
    public int screenAddressAt(int line, int column) {
        int lineOffset = ((line & 0xC0) << 5) | ((line & 7) << 8) | ((line & 0x38) << 2);
        return screenMemoryBase + lineOffset + column;
    }

    /**
     * Returns the Spectrum attribute memory address for a pixel row and attribute column.
     */
    public int attributeAddressAt(int line, int column) {
        int attributeOffset = ((line >>> 3) << 5) | column;
        return attributeMemoryBase + attributeOffset;
    }

    /**
     * Convenience wrapper that accepts an 8-pixel character row instead of a pixel row.
     */
    public int attributeAddressAtRow(int row, int column) {
        return attributeAddressAt(row << 3, column);
    }

    /** Returns whether the ULA handles this I/O address. */
    public boolean isUlaPort(int portAddress) {
        return paging == Paging.TIMEX || paging == Paging.PENTAGON
                ? (portAddress & 0xFF) == 0xFE : (portAddress & 1) == 0;
    }

    /** Preserves the current keyboard read decoding, including port aliases. */
    public boolean isKeyboardReadPort(int portAddress) {
        return ear == Ear.LEGACY ? (portAddress & 0xFE) == 0xFE : isUlaPort(portAddress);
    }

    /** Idle ULA read value with the EAR input bit cleared. */
    public byte ulaIdleReadData() {
        return (byte) (undrivenBusDataByte & ~0x40);
    }

    public int borderColorFrom(byte data) {
        return data & 7;
    }

    public boolean earOutputFrom(byte data) {
        return (data & 0x10) != 0;
    }

    public boolean micOutputFrom(byte data) {
        return ((data & 0x08) == 0) == (ear == Ear.LEGACY);
    }

    public boolean earFeedback(boolean earHigh, boolean micHigh) {
        return ear == Ear.ISSUE_2 && (earHigh || micHigh) || ear == Ear.ISSUE_3 && earHigh;
    }

    public byte earInputFrom(byte tapeData) {
        return (byte) ((tapeData & 1) << 6);
    }

    /** Hardware beeper level centered and scaled to [-1, 1], independent of host PCM format. */
    public double beeperLevel(boolean earOn, boolean micOn) {
        return beeperLevels[(earOn ? 2 : 0) | (micOn ? 1 : 0)];
    }

    private static double[] normalizeBeeperVoltages(double[] voltages) {
        double min = voltages[0];
        double max = voltages[voltages.length - 1];
        double mid = (min + max) / 2.0;
        double halfRange = (max - min) / 2.0;
        double[] levels = new double[voltages.length];
        for (int i = 0; i < levels.length; i++) {
            levels[i] = (voltages[i] - mid) / halfRange;
        }
        return levels;
    }
}
