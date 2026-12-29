/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import java.util.Arrays;

/**
 * Motorola 6845 CRT controller. Its counters go through the picture by characters, scanlines and rows, and programs can
 * change their limits at any time. Interlaced modes are drawn as noninterlaced ones.
 */
final class Crtc {
    private static final int TOTAL_COLUMNS = 0, COLUMNS = 1, HSYNC_COLUMN = 2, SYNC_WIDTH = 3, TOTAL_ROWS = 4,
            ADJUSTING_LINES = 5, ROWS = 6, VSYNC_ROW = 7, LAST_SCANLINE = 9, CURSOR_START = 10, CURSOR_END = 11;
    // BIOS programs these values for the text 80x25. The real registers have random values before it.
    private static final int[] TEXT_80X25 = {113, 80, 90, 10, 31, 6, 25, 28, 2, 7};
    private static final int VSYNC_LINES = 16;

    private final int[] registers = new int[18];
    private int column, row, scanline;
    private int rowAddress, nextRowAddress;
    private int adjustedLines;
    private int vsyncLines; // remaining
    private boolean adjusting; // after the last row
    private boolean columnVisible, rowVisible;

    void reset() {
        Arrays.fill(registers, 0);
        System.arraycopy(TEXT_80X25, 0, registers, 0, TEXT_80X25.length);
        registers[CURSOR_START] = 0x20;
        restart();
    }

    /**
     * Uses registers of other controller, and starts from the beginning of a frame.
     */
    void restart(Crtc other) {
        System.arraycopy(other.registers, 0, registers, 0, registers.length);
        restart();
    }

    private void restart() {
        column = vsyncLines = 0;
        startFrame();
        startLine();
    }

    int read(int register) {
        return register < registers.length ? registers[register] : 0xff;
    }

    void write(int register, int value) {
        if (register < registers.length) registers[register] = value & 0xff;
    }

    /**
     * Moves to the next character.
     */
    void step() {
        if (column == registers[TOTAL_COLUMNS]) {
            column = 0;
            finishLine();
            startLine();
        } else {
            column = (column + 1) & 0xff;
            checkLastColumn();
        }
    }

    private void startLine() {
        columnVisible = true;
        checkLastColumn();
    }

    private void checkLastColumn() {
        if (column != registers[COLUMNS]) return;
        columnVisible = false;
        if (scanline == (registers[LAST_SCANLINE] & 31)) nextRowAddress = rowAddress + column;
    }

    private void finishLine() {
        if (vsyncLines > 0) vsyncLines--;
        if (adjusting) {
            adjustedLines++;
            scanline = (scanline + 1) & 31;
            if (adjustedLines >= (registers[ADJUSTING_LINES] & 31)) startFrame();
        } else if (scanline != (registers[LAST_SCANLINE] & 31)) {
            scanline = (scanline + 1) & 31;
        } else if (row != (registers[TOTAL_ROWS] & 127)) {
            startRow((row + 1) & 127, nextRowAddress);
        } else if ((registers[ADJUSTING_LINES] & 31) == 0) {
            startFrame();
        } else {
            adjusting = true;
            adjustedLines = 0;
            startRow((row + 1) & 127, nextRowAddress);
        }
    }

    private void startFrame() {
        adjusting = false;
        rowVisible = true;
        startRow(0, startAddress());
    }

    private void startRow(int row, int address) {
        this.row = row;
        scanline = 0;
        rowAddress = nextRowAddress = address;
        if (row == (registers[ROWS] & 127)) rowVisible = false;
        if (row == (registers[VSYNC_ROW] & 127) && vsyncLines == 0) vsyncLines = VSYNC_LINES;
    }

    boolean isVisible() {
        return columnVisible && rowVisible;
    }

    boolean isHsyncStart() {
        return column == registers[HSYNC_COLUMN] && (registers[SYNC_WIDTH] & 15) != 0;
    }

    boolean isVsync() {
        return vsyncLines > 0;
    }

    boolean isVsyncStart() {
        return vsyncLines == VSYNC_LINES && column == 0;
    }

    /**
     * @return address of the character
     */
    int address() {
        return rowAddress + column;
    }

    int scanline() {
        return scanline;
    }

    int columns() {
        return registers[COLUMNS];
    }

    int rows() {
        return registers[ROWS] & 127;
    }

    int startAddress() {
        return (registers[12] & 0x3f) << 8 | registers[13];
    }

    int cursorAddress() {
        return (registers[14] & 0x3f) << 8 | registers[15];
    }

    boolean isCursorEnabled() {
        return (registers[CURSOR_START] & 0x60) != 0x20;
    }

    boolean isCursorSlow() {
        return (registers[CURSOR_START] & 0x60) == 0x60;
    }

    boolean isCursorScanline(int scanline) {
        return scanline >= (registers[CURSOR_START] & 31) && scanline <= (registers[CURSOR_END] & 31);
    }
}
