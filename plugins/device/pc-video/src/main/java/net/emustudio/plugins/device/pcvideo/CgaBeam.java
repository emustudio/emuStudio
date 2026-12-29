/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.util.Arrays;

/**
 * Draws the picture of the original CGA in the order and time in which the beam passes the screen. Changes of the memory
 * and registers are therefore visible only from the place of the beam.
 * <p>
 * The position of the beam is counted in cells of 8 dots. A character of the 80-column text has one cell.
 */
final class CgaBeam {
    static final int LINES = 262;
    static final int LINE_CELLS = 114;
    static final int LINE_DOTS = LINE_CELLS * 8;
    static final int FRAME_CELLS = LINES * LINE_CELLS;

    private static final int VISIBLE_LINES = 200, VISIBLE_CELLS = 80;
    private static final int SYNC_START = 224, SYNC_END = 240; // scanlines
    private static final int WIDTH = VISIBLE_CELLS * 8;
    private static final int CURSOR_BLINK = 8, TEXT_BLINK = 16; // frames
    private static final int NO_SNOW = -1;

    private final int[][] glyphs;
    private MemoryContext<Byte> memory;
    private int[] drawn = new int[WIDTH * VISIBLE_LINES * 2];
    private int[] finished = new int[WIDTH * VISIBLE_LINES * 2];
    private int cell;
    private int start; // the 6845 reads the display address only at the beginning of a frame
    private int snow = NO_SNOW;

    CgaBeam(int[][] glyphs) {
        this.glyphs = glyphs;
    }

    void attach(MemoryContext<Byte> memory) {
        this.memory = memory;
    }

    void reset() {
        cell = start = 0;
        snow = NO_SNOW;
        Arrays.fill(drawn, 0);
    }

    /**
     * @return CGA status register when the beam is at the cell
     */
    static int status(int cell) {
        int line = cell / LINE_CELLS;
        boolean sync = line >= SYNC_START && line < SYNC_END;
        return (sync ? 8 : 0) | (isVisible(cell) ? 0 : 1);
    }

    private static boolean isVisible(int cell) {
        return cell / LINE_CELLS < VISIBLE_LINES && cell % LINE_CELLS < VISIBLE_CELLS;
    }

    /**
     * The CPU used the display memory, so the adapter gets the byte of the CPU instead of the next character.
     */
    void disturb(int value) {
        snow = value & 0xff;
    }

    void moveTo(int target, int mode, int color, int[] crtc, int frames) {
        for (; cell < target; cell++) {
            if (isVisible(cell)) drawCell(mode, color, crtc, frames);
            snow = NO_SNOW;
        }
    }

    void finishFrame(int[] crtc) {
        int[] previous = finished;
        finished = drawn;
        drawn = previous;
        cell = 0;
        start = (crtc[12] << 8) | crtc[13];
    }

    void copyFinishedFrame(int[] pixels) {
        System.arraycopy(finished, 0, pixels, 0, finished.length);
    }

    private void drawCell(int mode, int color, int[] crtc, int frames) {
        int line = cell / LINE_CELLS;
        int column = cell % LINE_CELLS;
        int position = 2 * line * WIDTH + column * 8;
        if ((mode & PcVideo.VIDEO_ENABLED) == 0) {
            Arrays.fill(drawn, position, position + 8, 0);
        } else if ((mode & 2) != 0) {
            drawGraphics(position, line, column, mode, color);
        } else {
            drawText(position, line, column, mode, crtc, frames);
        }
        System.arraycopy(drawn, position, drawn, position + WIDTH, 8);
    }

    private void drawGraphics(int position, int line, int column, int mode, int color) {
        int dots = peek(2 * start + (line & 1) * 8192 + (line >>> 1) * 80 + column);
        if ((mode & 0x10) != 0) {
            for (int x = 0; x < 8; x++) {
                drawn[position + x] = ((dots >>> (7 - x)) & 1) != 0 ? PcVideo.RGBI[color & 15] : 0;
            }
        } else {
            int[] palette = PcVideo.palette(mode, color);
            for (int x = 0; x < 8; x++) {
                drawn[position + x] = PcVideo.RGBI[palette[(dots >>> (6 - x / 2 * 2)) & 3]];
            }
        }
    }

    private void drawText(int position, int line, int column, int mode, int[] crtc, int frames) {
        boolean wide = (mode & 1) == 0;
        int character = start + (wide ? (line >>> 3) * 40 + column / 2 : (line >>> 3) * 80 + column);
        int code, attribute;
        if (snow == NO_SNOW || wide) { // the 40-column text leaves enough time for the CPU
            code = peek(2 * character);
            attribute = peek(2 * character + 1);
        } else {
            code = attribute = snow;
        }
        boolean blinking = (mode & 0x20) != 0;
        boolean hidden = blinking && (attribute & 0x80) != 0 && (frames & TEXT_BLINK) != 0;
        int scanline = line & 7;
        int dots = hidden ? 0 : glyphs[code][scanline];
        if (isCursor(character, scanline, crtc) && (frames & CURSOR_BLINK) == 0) dots = 0xff;
        int foreground = PcVideo.RGBI[attribute & 15];
        int background = PcVideo.RGBI[(attribute >>> 4) & (blinking ? 7 : 15)];
        for (int x = 0; x < 8; x++) {
            int dot = wide ? (column & 1) * 4 + x / 2 : x;
            drawn[position + x] = (dots & (1 << dot)) != 0 ? foreground : background;
        }
    }

    private static boolean isCursor(int character, int scanline, int[] crtc) {
        int cursor = (crtc[14] << 8) | crtc[15];
        return (crtc[10] & 0x20) == 0 && ((character - cursor) & 0x1fff) == 0
                && scanline >= (crtc[10] & 31) && scanline <= (crtc[11] & 31);
    }

    private int peek(int offset) {
        return memory.peek(PcVideo.CGA_ADDRESS + (offset & (PcVideo.CGA_SIZE - 1))) & 0xff;
    }
}
