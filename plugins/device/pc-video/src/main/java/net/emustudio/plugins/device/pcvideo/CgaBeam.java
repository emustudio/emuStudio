/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.util.Arrays;

/**
 * Draws the picture of the CGA in the order and time in which the beam of the monitor passes the screen. Changes of the
 * memory and registers are therefore visible only from the place of the beam.
 * <p>
 * The CRT controller only says when to draw characters and when the beam returns, so programs can create their own modes.
 */
final class CgaBeam {
    static final int LINE_DOTS = 912;

    private static final int WIDTH = 640, HEIGHT = 200;
    private static final int LEFT = 192, TOP = 38; // dots and scanlines from the sync to the picture in modes of BIOS
    // The monitor ignores a sync which comes too early, and the beam returns without it when it is late.
    private static final int MIN_LINE_DOTS = LINE_DOTS * 3 / 4, MAX_LINE_DOTS = LINE_DOTS * 5 / 4;
    private static final int MIN_LINES = 128, MAX_LINES = 400;
    private static final int CURSOR_BLINK = 8, TEXT_BLINK = 16; // frames
    private static final int HOLD_FRAMES = 4;
    private static final int NO_SNOW = -1;

    private final boolean flicker;
    private final int[][] glyphs;
    private final Crtc crtc;
    private MemoryContext<Byte> memory;
    private int[] drawn = new int[WIDTH * HEIGHT * 2];
    private int[] finished = new int[WIDTH * HEIGHT * 2];
    private int mode, color;
    private int[] palette = palette(0, 0);
    private int x, y; // of the beam, from the last horizontal and vertical sync
    private int passedDots; // of the current character
    private int slotDots; // passed from the time when the CPU could use the memory
    private int frames;
    // BIOS turns the video off for about a frame when it scrolls. Without flicker, the last picture stays.
    private int holdFrames;
    private int snow = NO_SNOW;
    private CgaBeam still;

    /**
     * @param crtc    CRT controller
     * @param glyphs  character ROM
     * @param flicker true if the picture disappears always when the video is off
     */
    CgaBeam(Crtc crtc, int[][] glyphs, boolean flicker) {
        this.crtc = crtc;
        this.glyphs = glyphs;
        this.flicker = flicker;
    }

    void attach(MemoryContext<Byte> memory) {
        this.memory = memory;
    }

    void reset() {
        x = LEFT;
        y = TOP;
        passedDots = slotDots = frames = holdFrames = 0;
        snow = NO_SNOW;
        mode = color = 0;
        palette = palette(mode, color);
        Arrays.fill(drawn, 0);
        Arrays.fill(finished, 0);
    }

    void setMode(int mode) {
        if (isEnabled(mode)) {
            holdFrames = 0;
        } else if (isEnabled(this.mode)) {
            holdFrames = HOLD_FRAMES;
        }
        this.mode = mode;
        palette = palette(mode, color);
    }

    void setColor(int color) {
        this.color = color;
        palette = palette(mode, color);
    }

    private static boolean isEnabled(int mode) {
        return (mode & PcVideo.VIDEO_ENABLED) != 0;
    }

    private static int[] palette(int mode, int color) {
        int intensity = (color & 0x10) == 0 ? 0 : 8;
        int[] colors = (mode & 4) != 0 ? new int[]{3, 4, 7} // Burst off: cyan, red, white.
                : (color & 0x20) != 0 ? new int[]{3, 5, 7} : new int[]{2, 4, 6};
        return new int[]{PcVideo.RGBI[color & 15], PcVideo.RGBI[colors[0] + intensity],
                PcVideo.RGBI[colors[1] + intensity], PcVideo.RGBI[colors[2] + intensity]};
    }

    /**
     * @return CGA status register
     */
    int status() {
        return (crtc.isVsync() ? 8 : 0) | (crtc.isVisible() ? 0 : 1);
    }

    /**
     * @return number of dots until the CPU can use the memory, which is once per 16 dots
     */
    int waitingDots() {
        return -slotDots & 15;
    }

    /**
     * The CPU used the display memory, so the adapter gets the byte of the CPU instead of the next character.
     */
    void disturb(int value) {
        snow = value & 0xff;
    }

    /**
     * @return true if a frame was finished
     */
    boolean advance(int dots) {
        boolean frameFinished = false;
        slotDots = (slotDots + dots) & 15;
        passedDots += dots;
        while (passedDots >= characterDots()) {
            passedDots -= characterDots();
            frameFinished |= drawCharacter();
        }
        return frameFinished;
    }

    private int characterDots() {
        return (mode & 1) != 0 ? 8 : 16;
    }

    private boolean drawCharacter() {
        int dots = characterDots();
        if (y >= TOP && y < TOP + HEIGHT && x < LEFT + WIDTH && x + dots > LEFT) drawDots(dots);
        snow = NO_SNOW;
        x += dots;
        crtc.step();
        boolean returned = false;
        if (crtc.isVsyncStart() && y >= MIN_LINES) returned = finishFrame();
        if (x >= MAX_LINE_DOTS || crtc.isHsyncStart() && x >= MIN_LINE_DOTS) {
            x = 0;
            y++;
            if (y >= MAX_LINES) returned = finishFrame();
        }
        return returned;
    }

    private boolean finishFrame() {
        int[] previous = finished;
        finished = drawn;
        drawn = previous;
        Arrays.fill(drawn, 0);
        y = 0;
        frames++;
        if (holdFrames > 0) holdFrames--;
        return true;
    }

    private boolean isHeld() {
        return !flicker && holdFrames > 0;
    }

    boolean showsText() {
        return isTextMode() && (isEnabled(mode) || holdFrames > 0);
    }

    boolean isTextMode() {
        return (mode & 2) == 0;
    }

    void copyFinishedFrame(int[] pixels) {
        System.arraycopy(finished, 0, pixels, 0, finished.length);
    }

    /**
     * Draws the current content of the memory with the current registers, when the beam does not move.
     */
    void drawStill(int[] pixels) {
        if (isHeld()) {
            copyFinishedFrame(pixels);
            return;
        }
        if (still == null) still = new CgaBeam(new Crtc(), glyphs, true);
        still.attach(memory);
        still.reset();
        still.crtc.restart(crtc);
        still.setMode(mode);
        still.setColor(color);
        still.frames = frames - 1;
        still.drawFrame(); // the beam finds the vertical sync, which can be anywhere
        still.drawFrame();
        still.copyFinishedFrame(pixels);
    }

    private void drawFrame() {
        while (!drawCharacter()) {
            // the frame is not finished
        }
    }

    private void drawDots(int dots) {
        int start = 2 * (y - TOP) * WIDTH;
        int left = start + x - LEFT;
        int from = Math.max(left, start);
        int to = Math.min(left + dots, start + WIDTH);
        if (isHeld()) {
            System.arraycopy(finished, from, drawn, from, to - from);
        } else if (!isEnabled(mode) || !crtc.isVisible()) {
            boolean highResolution = (mode & 0x12) == 0x12;
            Arrays.fill(drawn, from, to, highResolution ? 0 : palette[0]);
        } else if ((mode & 2) != 0) {
            drawGraphics(left, from, to);
        } else {
            drawText(left, from, to, dots);
        }
        System.arraycopy(drawn, from, drawn, from + WIDTH, to - from);
    }

    private void drawGraphics(int left, int from, int to) {
        int address = (crtc.scanline() & 1) << 13 | (2 * crtc.address()) & 0x1fff;
        int dots = peek(address) << 8 | peek(address + 1);
        boolean highResolution = (mode & 0x10) != 0;
        for (int i = from; i < to; i++) {
            int dot = i - left;
            if (highResolution) {
                drawn[i] = ((dots >>> (15 - dot)) & 1) != 0 ? palette[0] : 0;
            } else {
                drawn[i] = palette[(dots >>> (14 - dot / 2 * 2)) & 3];
            }
        }
    }

    private void drawText(int left, int from, int to, int width) {
        int code, attribute;
        if (snow == NO_SNOW || width == 16) { // the 40-column text leaves enough time for the CPU
            code = peek(2 * crtc.address());
            attribute = peek(2 * crtc.address() + 1);
        } else {
            code = attribute = snow;
        }
        boolean blinking = (mode & 0x20) != 0;
        boolean hidden = blinking && (attribute & 0x80) != 0 && (frames & TEXT_BLINK) != 0;
        int dots = hidden ? 0 : glyphs[code][crtc.scanline() & 7];
        if (isCursor()) dots = 0xff;
        int foreground = PcVideo.RGBI[attribute & 15];
        int background = PcVideo.RGBI[(attribute >>> 4) & (blinking ? 7 : 15)];
        for (int i = from; i < to; i++) {
            drawn[i] = (dots & (1 << ((i - left) * 8 / width))) != 0 ? foreground : background;
        }
    }

    // The adapter blinks the cursor of the CRT controller by itself. The slow blinking of the controller only adds to it,
    // so the slow cursor is visible for 8 frames and hidden for 24.
    private boolean isCursor() {
        return crtc.isCursorEnabled() && crtc.isCursorScanline(crtc.scanline()) && (frames & CURSOR_BLINK) == 0
                && !(crtc.isCursorSlow() && (frames & 2 * CURSOR_BLINK) != 0)
                && ((crtc.address() - crtc.cursorAddress()) & 0x3fff) == 0;
    }

    private int peek(int offset) {
        return memory.peek(PcVideo.CGA_ADDRESS + (offset & (PcVideo.CGA_SIZE - 1))) & 0xff;
    }
}
