/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.plugin.memory.MemoryContext;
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
    private static final int HOLD_FRAMES = 4;
    private static final char[] CP437 = cp437();

    private final boolean monochrome;
    private final int basePort, address, memorySize, visibleLines, cellWidth, cellHeight, width, height;
    private final int[][] glyphs;
    private final int[] crtc = new int[18];
    private final CgaBeam beam; // null if the picture is smooth
    private MemoryContext<Byte> memory;
    private int scanlineCycles, frameCycles;
    private int index, mode, color, cycle, frames;
    // BIOS turns the video off for about a frame when it scrolls. The last picture stays, so it does not flicker.
    private Frame held; // null if the video is on, or off for a longer time
    private int holdFrames;
    private boolean frameFinished; // by the beam, and not drawn yet

    /**
     * @param monochrome true for MDA and false for CGA
     * @param flicker    true if CGA has the timing, flicker and snow of the original one
     */
    PcVideo(boolean monochrome, boolean flicker) {
        this.monochrome = monochrome;
        basePort = monochrome ? 0x3b0 : 0x3d0;
        address = monochrome ? 0xb0000 : CGA_ADDRESS;
        memorySize = monochrome ? 4096 : CGA_SIZE;
        visibleLines = monochrome ? 350 : 200;
        cellWidth = monochrome ? 9 : 8;
        cellHeight = monochrome ? 14 : 8;
        width = monochrome ? 720 : 640;
        height = monochrome ? 350 : 400;
        glyphs = loadCharacterRom(monochrome ? "MDA9.F14" : "CGA.F08");
        beam = flicker && !monochrome ? new CgaBeam(glyphs) : null;
        setClockKhz(4773);
    }

    private void drawGraphics(Frame frame, int[] pixels) {
        boolean highResolution = (frame.mode & 0x10) != 0;
        int[] palette = palette(frame.mode, frame.color);
        for (int y = 0; y < 200; y++) {
            int row = (y & 1) * 8192 + (y >>> 1) * 80;
            int start = 2 * y * width;
            for (int column = 0; column < width; column++) {
                int code;
                int x = highResolution ? column : column / 2;
                if (highResolution) {
                    code = ((frame.vram[row + x / 8] >>> (7 - x % 8)) & 1) != 0 ? frame.color & 15 : 0;
                } else {
                    code = palette[(frame.vram[row + x / 4] >>> (6 - 2 * (x % 4))) & 3];
                }
                pixels[start + column] = RGBI[code];
            }
            System.arraycopy(pixels, start, pixels, start + width, width);
        }
    }

    static int[] palette(int mode, int color) {
        int intensity = (color & 0x10) == 0 ? 0 : 8;
        int[] colors = (mode & 4) != 0 ? new int[]{3, 4, 7} // Burst off: cyan, red, white.
                : (color & 0x20) != 0 ? new int[]{3, 5, 7} : new int[]{2, 4, 6};
        return new int[]{color & 15, colors[0] + intensity, colors[1] + intensity, colors[2] + intensity};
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
        if (beam != null) {
            scanlineCycles = Math.max(1, Math.round((float) frequencyKhz * CgaBeam.LINE_DOTS / CGA_DOT_CLOCK_KHZ));
            frameCycles = scanlineCycles * CgaBeam.LINES;
            return;
        }
        scanlineCycles = Math.max(1, (int) (frequencyKhz * (monochrome ? 54L : 64L) / 1000));
        frameCycles = scanlineCycles * (monochrome ? 370 : 262);
    }

    void attach(MemoryContext<Byte> memory) {
        this.memory = memory;
        if (beam != null) beam.attach(memory);
    }

    synchronized void reset() {
        Arrays.fill(crtc, 0);
        index = mode = color = cycle = frames = 0;
        held = null;
        frameFinished = false;
        if (beam != null) beam.reset();
        crtc[10] = 0x20;
    }

    @Override
    public synchronized void advance(int cycles) {
        cycle += cycles;
        while (cycle >= frameCycles) {
            if (beam != null) finishFrame();
            cycle -= frameCycles;
            frames++;
            if (held != null && --holdFrames == 0) held = null;
        }
        if (beam != null) beam.moveTo(beamCell(), mode, color, crtc, frames);
    }

    private void finishFrame() {
        beam.moveTo(CgaBeam.FRAME_CELLS, mode, color, crtc, frames);
        beam.finishFrame(crtc);
        frameFinished = true;
        notifyAll();
    }

    private int beamCell() {
        return cycle / scanlineCycles * CgaBeam.LINE_CELLS
                + cycle % scanlineCycles * CgaBeam.LINE_CELLS / scanlineCycles;
    }

    @Override
    public synchronized int memoryWaitStates() {
        if (beam == null) return 0;
        // The CGA lets the CPU use its memory only once per 16 dots
        int dots = cycle % scanlineCycles * CgaBeam.LINE_DOTS / scanlineCycles;
        int waitingDots = -dots & 15;
        return 3 + (waitingDots * scanlineCycles + CgaBeam.LINE_DOTS - 1) / CgaBeam.LINE_DOTS;
    }

    @Override
    public synchronized void memoryAccessed(int value) {
        if (beam != null) beam.disturb(value);
    }

    /**
     * @return true if the picture has the timing, flicker and snow of the original CGA. Then every frame should be drawn.
     */
    boolean isFlickering() {
        return beam != null;
    }

    /**
     * Waits until the beam finishes a frame which was not drawn yet.
     *
     * @param timeoutMillis how long to wait, because a paused computer does not draw frames
     */
    synchronized void awaitFrame(long timeoutMillis) throws InterruptedException {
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
                return index < crtc.length ? crtc[index] : 0xff;
            case 0xa:
                if (beam != null) return CgaBeam.status(beamCell());
                boolean verticalBlank = cycle >= visibleLines * scanlineCycles;
                boolean horizontalBlank = cycle % scanlineCycles >= scanlineCycles * 4 / 5;
                if (monochrome) return 0xf0 | (verticalBlank ? 8 : 0) | (horizontalBlank ? 1 : 0);
                return (verticalBlank ? 8 : 0) | (verticalBlank || horizontalBlank ? 1 : 0);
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
                if (index < crtc.length) crtc[index] = value;
                break;
            case 8:
                if ((value & VIDEO_ENABLED) != 0) {
                    held = null;
                } else if ((mode & VIDEO_ENABLED) != 0) {
                    held = snapshot();
                    holdFrames = HOLD_FRAMES;
                }
                mode = value;
                break;
            case 9:
                color = value;
                break;
            default:
                break;
        }
    }

    private synchronized Frame snapshot() {
        if (held != null) return held;
        boolean graphics = !monochrome && (mode & 2) != 0;
        int columns = monochrome || (mode & 1) != 0 ? 80 : 40;
        int start = ((crtc[12] << 8) | crtc[13]) * 2;
        int cursor = (((crtc[14] << 8) | crtc[15]) * 2 - start) & (memorySize - 1);
        if ((crtc[10] & 0x20) != 0) cursor = -2;
        byte[] vram = new byte[graphics ? memorySize : 25 * columns * 2];
        for (int i = 0; i < vram.length; i++) vram[i] = memory.peek(address + ((start + i) & (memorySize - 1)));
        return new Frame(vram, mode, color, columns, graphics, cursor / 2, crtc[10] & 31, crtc[11] & 31,
                (frames & 16) != 0);
    }

    String text() {
        Frame frame = snapshot();
        if (frame.graphics || (frame.mode & VIDEO_ENABLED) == 0) return "";
        StringBuilder text = new StringBuilder();
        for (int y = 0; y < 25; y++) {
            int row = text.length();
            for (int x = 0; x < frame.columns; x++) {
                text.append(CP437[frame.vram[(y * frame.columns + x) * 2] & 0xff]);
            }
            while (text.length() > row && text.charAt(text.length() - 1) == ' ') text.setLength(text.length() - 1);
            text.append('\n');
        }
        return text.toString();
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
     * If the picture flickers, it is the last frame finished by the beam. If there is no new one, the computer is paused
     * and the picture shows the current content of the memory.
     *
     * @param pixels colors {@code 0xRRGGBB} of {@link #width()} x {@link #height()} pixels
     */
    void draw(int[] pixels) {
        if (drawFinishedFrame(pixels)) return;
        Frame frame = snapshot();
        if ((frame.mode & VIDEO_ENABLED) == 0) {
            Arrays.fill(pixels, BLACK);
        } else if (frame.graphics) {
            drawGraphics(frame, pixels);
        } else {
            drawText(frame, pixels);
        }
    }

    private synchronized boolean drawFinishedFrame(int[] pixels) {
        if (!frameFinished) return false;
        frameFinished = false;
        beam.copyFinishedFrame(pixels);
        return true;
    }

    private void drawText(Frame frame, int[] pixels) {
        int xScale = !monochrome && frame.columns == 40 ? 2 : 1;
        int yScale = monochrome ? 1 : 2;
        int charWidth = cellWidth * xScale;
        int charHeight = cellHeight * yScale;
        for (int i = 0; i < frame.vram.length / 2; i++) {
            int ch = frame.vram[i * 2] & 0xff;
            int attr = frame.vram[i * 2 + 1] & 0xff;
            boolean blink = (frame.mode & 0x20) != 0 && (attr & 0x80) != 0;
            boolean reverse = monochrome && (attr & 0x70) == 0x70;
            int foreground = monochrome ? (attr & 8) != 0 ? MDA_BRIGHT : MDA_NORMAL : RGBI[attr & 15];
            int background = monochrome ? BLACK : RGBI[(attr >>> 4) & ((frame.mode & 0x20) == 0 ? 15 : 7)];
            int lit = reverse ? background : foreground;
            int unlit = reverse ? foreground : background;
            boolean visible = (!monochrome || (attr & 0x77) != 0) && (!blink || !frame.blinkPhase);
            int[] glyph = glyphs[ch];
            int start = (i / frame.columns) * charHeight * width + (i % frame.columns) * charWidth;
            for (int y = 0; y < charHeight; y++) {
                int scanline = y / yScale;
                boolean cursor = i == frame.cursor && !frame.blinkPhase
                        && scanline >= frame.cursorStart && scanline <= frame.cursorEnd;
                boolean underline = visible && monochrome && (attr & 7) == 1 && y == charHeight - 2;
                for (int x = 0; x < charWidth; x++) {
                    boolean glyphPixel = visible && (glyph[scanline] & (1 << (x / xScale))) != 0;
                    pixels[start + y * width + x] = cursor || underline || glyphPixel ? lit : unlit;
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

    private static final class Frame {
        final byte[] vram;
        final int mode, color, columns, cursor, cursorStart, cursorEnd;
        final boolean graphics, blinkPhase;

        Frame(byte[] vram, int mode, int color, int columns, boolean graphics, int cursor, int cursorStart,
              int cursorEnd, boolean blinkPhase) {
            this.vram = vram;
            this.mode = mode;
            this.color = color;
            this.columns = columns;
            this.graphics = graphics;
            this.cursor = cursor;
            this.cursorStart = cursorStart;
            this.cursorEnd = cursorEnd;
            this.blinkPhase = blinkPhase;
        }
    }
}
