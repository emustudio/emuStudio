/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.ui.TextAttributes;
import net.emustudio.emulib.ui.TextAttributes.Effect;
import net.emustudio.emulib.ui.TextScreen;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;

import java.io.IOException;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

/**
 * IBM CGA or MDA adapter with its character ROM and 6845 address, cursor and status registers.
 */
final class PcVideo implements VideoContext {
    static final int[] RGBI = {
            0x000000, 0x0000aa, 0x00aa00, 0x00aaaa, 0xaa0000, 0xaa00aa, 0xaa5500, 0xaaaaaa,
            0x555555, 0x5555ff, 0x55ff55, 0x55ffff, 0xff5555, 0xff55ff, 0xffff55, 0xffffff
    };
    private static final int BLACK = 0, MDA_NORMAL = 0x39c969, MDA_BRIGHT = 0x8cffad;
    static final int VIDEO_ENABLED = 8;
    static final int CGA_ADDRESS = 0xb8000, CGA_SIZE = 16384;
    private static final int CGA_DOT_CLOCK_KHZ = 14318;
    private static final int MDA_COLUMNS = 80, MDA_ROWS = 25, MDA_VISIBLE_LINES = 350, MDA_LINES = 370;
    private static final int MAX_TEXT_ROWS = 30;
    private static final char[] CP437 = cp437();

    private final boolean monochrome, flicker;
    private final int basePort, address, memorySize, cellWidth, cellHeight, width, height;
    private final int[][] glyphs;
    private final Crtc crtc = new Crtc();
    private final CgaBeam beam; // null if MDA
    private MemoryContext<Byte> memory;
    private int scanlineCycles;
    private int index, mode;
    private int cycle, frames; // of MDA
    private long dotRemainder; // of CGA, in 1 / scanlineCycles of a dot
    private boolean frameFinished; // by the beam, and not drawn yet

    /**
     * @param monochrome true for MDA and false for CGA
     * @param flicker    true if CGA has the timing, flicker and snow of the original one
     */
    PcVideo(boolean monochrome, boolean flicker) {
        this.monochrome = monochrome;
        this.flicker = flicker && !monochrome;
        basePort = monochrome ? 0x3b0 : 0x3d0;
        address = monochrome ? 0xb0000 : CGA_ADDRESS;
        memorySize = monochrome ? 4096 : CGA_SIZE;
        cellWidth = monochrome ? 9 : 8;
        cellHeight = monochrome ? 14 : 8;
        width = monochrome ? 720 : 640;
        height = monochrome ? 350 : 400;
        glyphs = loadCharacterRom(monochrome ? "MDA9.F14" : "CGA.F08");
        beam = monochrome ? null : new CgaBeam(crtc, glyphs, flicker);
        setClockKhz(4773);
    }

    private static char[] cp437() {
        byte[] bytes = new byte[256];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) i;
        char[] result = new String(bytes, Charset.forName("IBM437")).toCharArray();
        " ☺☻♥♦♣♠•◘○◙♂♀♪♫☼►◄↕‼¶§▬↨↑↓→←∟↔▲▼".getChars(0, 32, result, 0);
        result[127] = '⌂';
        return result;
    }

    @Override
    public int memoryAddress() {
        return address;
    }

    @Override
    public int memorySize() {
        return memorySize;
    }

    @Override
    public boolean isMonochrome() {
        return monochrome;
    }

    @Override
    public void setClockKhz(int frequencyKhz) {
        scanlineCycles = Math.max(1, monochrome ? (int) (frequencyKhz * 54L / 1000)
                : Math.round((float) frequencyKhz * CgaBeam.LINE_DOTS / CGA_DOT_CLOCK_KHZ));
    }

    void attach(MemoryContext<Byte> memory) {
        this.memory = memory;
        if (beam != null) beam.attach(memory);
    }

    synchronized void reset() {
        index = mode = cycle = frames = 0;
        dotRemainder = 0;
        frameFinished = false;
        crtc.reset();
        if (beam != null) beam.reset();
    }

    @Override
    public synchronized void advance(int cycles) {
        if (beam == null) {
            cycle += cycles;
            int frameCycles = MDA_LINES * scanlineCycles;
            frames += cycle / frameCycles;
            cycle %= frameCycles;
            return;
        }
        dotRemainder += (long) cycles * CgaBeam.LINE_DOTS;
        int dots = (int) (dotRemainder / scanlineCycles);
        dotRemainder %= scanlineCycles;
        if (beam.advance(dots)) {
            frameFinished = true;
            notifyAll();
        }
    }

    @Override
    public synchronized int memoryWaitStates() {
        if (!flicker) return 0;
        return 3 + (beam.waitingDots() * scanlineCycles + CgaBeam.LINE_DOTS - 1) / CgaBeam.LINE_DOTS;
    }

    @Override
    public synchronized void memoryAccessed(int value) {
        if (flicker) beam.disturb(value);
    }

    /**
     * @return true if the picture has the timing, flicker and snow of the original CGA. Then every frame should be drawn.
     */
    boolean isFlickering() {
        return flicker;
    }

    /**
     * Waits until the beam of the CGA finishes a frame which was not drawn yet.
     *
     * @param timeoutMillis how long to wait, because a paused computer does not draw frames
     */
    synchronized void awaitFrame(long timeoutMillis) throws InterruptedException {
        if (beam == null) return;
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        long rest;
        while (!frameFinished && (rest = end - System.nanoTime()) > 0) {
            TimeUnit.NANOSECONDS.timedWait(this, rest);
        }
    }

    @Override
    public boolean decodesPort(int port) {
        // The printer adapter owns the three MDA printer registers.
        return (port & 0xfff0) == basePort && !(port >= 0x3bc && port <= 0x3be);
    }

    @Override
    public synchronized Integer read(int port) {
        switch (port & 0xf) {
            case 1:
            case 3:
            case 5:
            case 7:
                return crtc.read(index);
            case 0xa:
                if (beam != null) return beam.status();
                boolean verticalBlank = cycle >= MDA_VISIBLE_LINES * scanlineCycles;
                boolean horizontalBlank = cycle % scanlineCycles >= scanlineCycles * 4 / 5;
                return 0xf0 | (verticalBlank ? 8 : 0) | (horizontalBlank ? 1 : 0);
            default:
                return 0xff;
        }
    }

    @Override
    public synchronized void write(int port, Integer value) {
        switch (port & 0xf) {
            case 0:
            case 2:
            case 4:
            case 6:
                index = value & 31;
                break;
            case 1:
            case 3:
            case 5:
            case 7:
                crtc.write(index, value);
                break;
            case 8:
                mode = value;
                if (beam != null) beam.setMode(value);
                break;
            case 9:
                if (beam != null) beam.setColor(value);
                break;
            default:
                break;
        }
    }

    synchronized String text() {
        boolean visible = monochrome ? (mode & VIDEO_ENABLED) != 0 : beam.showsText();
        if (!visible) return "";
        int columns = monochrome ? MDA_COLUMNS : crtc.columns();
        int rows = monochrome ? MDA_ROWS : crtc.rows();
        StringBuilder text = new StringBuilder();
        for (int y = 0; y < rows; y++) {
            int row = text.length();
            for (int x = 0; x < columns; x++) {
                text.append(CP437[peek(2 * (crtc.startAddress() + y * columns + x))]);
            }
            while (text.length() > row && text.charAt(text.length() - 1) == ' ') text.setLength(text.length() - 1);
            text.append('\n');
        }
        return text.toString();
    }

    /**
     * Tells whether the picture has rows of readable characters. Some programs draw graphics by a text mode with more rows,
     * which show only parts of characters.
     */
    synchronized boolean isTextMode() {
        return monochrome || beam.isTextMode() && textColumns() > 0 && textRows() > 0 && textRows() <= MAX_TEXT_ROWS;
    }

    synchronized int textColumns() {
        return monochrome ? MDA_COLUMNS : crtc.columns();
    }

    synchronized int textRows() {
        return monochrome ? MDA_ROWS : crtc.rows();
    }

    /**
     * Writes characters of a text mode, with their colors and the cursor.
     *
     * @param screen screen of {@link #textColumns()} x {@link #textRows()} characters
     */
    synchronized void drawText(TextScreen screen) {
        if (!(monochrome ? (mode & VIDEO_ENABLED) != 0 : beam.showsText())) {
            screen.clear(TextAttributes.DEFAULT);
            screen.cursorVisible(false);
            return;
        }
        int start = crtc.startAddress();
        int columns = textColumns();
        int rows = textRows();
        StringBuilder text = new StringBuilder();
        for (int y = 0; y < rows; y++) {
            int from = 0;
            int attribute = peek(2 * (start + y * columns) + 1);
            for (int x = 0; x < columns; x++) {
                int next = peek(2 * (start + y * columns + x) + 1);
                if (next != attribute) {
                    screen.put(from, y, text.toString(), textAttributes(attribute));
                    text.setLength(0);
                    from = x;
                    attribute = next;
                }
                text.append(isHidden(next) ? ' ' : CP437[peek(2 * (start + y * columns + x))]);
            }
            screen.put(from, y, text.toString(), textAttributes(attribute));
            text.setLength(0);
        }
        int cursor = (crtc.cursorAddress() - start) & (memorySize / 2 - 1);
        boolean cursorVisible = crtc.isCursorEnabled() && cursor < columns * rows;
        screen.cursorVisible(cursorVisible);
        if (cursorVisible) screen.cursor(cursor % columns, cursor / columns);
    }

    private boolean isHidden(int attribute) {
        return monochrome && (attribute & 0x77) == 0;
    }

    private TextAttributes textAttributes(int attribute) {
        boolean blinkingAllowed = (mode & 0x20) != 0;
        boolean blinking = blinkingAllowed && (attribute & 0x80) != 0;
        TextAttributes attributes = TextAttributes.DEFAULT;
        if (monochrome) {
            boolean reverse = (attribute & 0x70) == 0x70;
            int color = (attribute & 8) != 0 ? MDA_BRIGHT : MDA_NORMAL;
            attributes = attributes.withForeground(reverse ? BLACK : color).withBackground(reverse ? color : BLACK);
            if ((attribute & 7) == 1) {
                return blinking ? attributes.withEffects(Effect.UNDERLINE, Effect.BLINK)
                        : attributes.withEffects(Effect.UNDERLINE);
            }
        } else {
            attributes = attributes.withForeground(RGBI[attribute & 15])
                    .withBackground(RGBI[(attribute >>> 4) & (blinkingAllowed ? 7 : 15)]);
        }
        return blinking ? attributes.withEffects(Effect.BLINK) : attributes;
    }

    private int peek(int offset) {
        return memory.peek(address + (offset & (memorySize - 1))) & 0xff;
    }

    int width() {
        return width;
    }

    int height() {
        return height;
    }

    /**
     * Renders the visible frame. All modes have the same size; the CGA draws each scanline twice.
     * <p>
     * The picture of the CGA is the last frame finished by the beam. If there is no new one, the computer is paused and
     * the picture shows the current content of the memory.
     *
     * @param pixels colors {@code 0xRRGGBB} of {@link #width()} x {@link #height()} pixels
     */
    synchronized void draw(int[] pixels) {
        if (frameFinished) {
            frameFinished = false;
            beam.copyFinishedFrame(pixels);
        } else if (beam != null) {
            beam.drawStill(pixels);
        } else if ((mode & VIDEO_ENABLED) == 0) {
            Arrays.fill(pixels, BLACK);
        } else {
            drawMda(pixels);
        }
    }

    private void drawMda(int[] pixels) {
        int start = crtc.startAddress();
        int cursorCell = crtc.isCursorEnabled() ? (crtc.cursorAddress() - start) & (memorySize / 2 - 1) : -1;
        boolean blinkPhase = (frames & 16) != 0;
        for (int i = 0; i < MDA_COLUMNS * MDA_ROWS; i++) {
            int[] glyph = glyphs[peek(2 * (start + i))];
            int attr = peek(2 * (start + i) + 1);
            boolean blink = (mode & 0x20) != 0 && (attr & 0x80) != 0;
            boolean reverse = (attr & 0x70) == 0x70;
            int foreground = (attr & 8) != 0 ? MDA_BRIGHT : MDA_NORMAL;
            int lit = reverse ? BLACK : foreground;
            int unlit = reverse ? foreground : BLACK;
            boolean visible = (attr & 0x77) != 0 && (!blink || !blinkPhase);
            int cell = i / MDA_COLUMNS * cellHeight * width + i % MDA_COLUMNS * cellWidth;
            for (int y = 0; y < cellHeight; y++) {
                boolean cursor = i == cursorCell && !blinkPhase && crtc.isCursorScanline(y);
                boolean underline = visible && (attr & 7) == 1 && y == cellHeight - 2;
                for (int x = 0; x < cellWidth; x++) {
                    boolean glyphPixel = visible && (glyph[y] & (1 << x)) != 0;
                    pixels[cell + y * width + x] = cursor || underline || glyphPixel ? lit : unlit;
                }
            }
        }
    }

    private int[][] loadCharacterRom(String file) {
        try (var input = PcVideo.class.getResourceAsStream(file)) {
            if (input == null) throw new IOException("Missing " + file);
            byte[] rom = input.readAllBytes();
            if (rom.length != 256 * cellHeight) throw new IOException("Invalid size of " + file);
            int[][] rows = new int[256][cellHeight];
            for (int code = 0; code < 256; code++) {
                for (int y = 0; y < cellHeight; y++) {
                    // ROM rows store the leftmost dot in the high bit.
                    int dots = Integer.reverse(rom[code * cellHeight + y] & 0xff) >>> 24;
                    // The MDA repeats the eighth dot in the ninth column of box and block characters.
                    boolean extend = monochrome && code >= 0xc0 && code <= 0xdf;
                    rows[code][y] = extend ? dots | ((dots & 0x80) << 1) : dots;
                }
            }
            return rows;
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot load IBM character ROM " + file, failure);
        }
    }
}
