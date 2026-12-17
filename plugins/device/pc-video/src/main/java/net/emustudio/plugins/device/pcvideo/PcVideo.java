/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.Arrays;

/**
 * IBM CGA or MDA adapter with its character ROM and 6845 address, cursor and status registers.
 */
final class PcVideo implements VideoContext {
    private static final int[] RGBI = {
            0x000000, 0x0000aa, 0x00aa00, 0x00aaaa, 0xaa0000, 0xaa00aa, 0xaa5500, 0xaaaaaa,
            0x555555, 0x5555ff, 0x55ff55, 0x55ffff, 0xff5555, 0xff55ff, 0xffff55, 0xffffff
    };
    private static final int BLACK = 0x000000, MDA_NORMAL = 0x39c969, MDA_BRIGHT = 0x8cffad;
    private static final char[] CP437 = cp437();

    private final boolean monochrome;
    private final int basePort, address, memorySize, visibleLines, cellWidth, cellHeight;
    private final int[][] glyphs;
    private final int[] crtc = new int[18];
    private MemoryContext<Byte> memory;
    private int scanlineCycles, frameCycles;
    private int index, mode, color, cycle, frames;

    PcVideo(boolean monochrome) {
        this.monochrome = monochrome;
        basePort = monochrome ? 0x3b0 : 0x3d0;
        address = monochrome ? 0xb0000 : 0xb8000;
        memorySize = monochrome ? 4096 : 16384;
        visibleLines = monochrome ? 350 : 200;
        cellWidth = monochrome ? 9 : 8;
        cellHeight = monochrome ? 14 : 8;
        glyphs = loadCharacterRom(monochrome ? "MDA9.F14" : "CGA.F08");
        setClockKhz(4773);
    }

    private static BufferedImage graphics(Frame frame) {
        boolean highResolution = (frame.mode & 0x10) != 0;
        int width = highResolution ? 640 : 320;
        BufferedImage image = new BufferedImage(width, 200, BufferedImage.TYPE_INT_RGB);
        if ((frame.mode & 8) == 0) return image;
        int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        int intensity = (frame.color & 0x10) == 0 ? 0 : 8;
        int[] colors = (frame.mode & 4) != 0 ? new int[]{3, 4, 7} // Burst off: cyan, red, white.
                : (frame.color & 0x20) != 0 ? new int[]{3, 5, 7} : new int[]{2, 4, 6};
        int[] palette = {frame.color & 15, colors[0] + intensity, colors[1] + intensity, colors[2] + intensity};
        for (int y = 0; y < 200; y++) {
            int row = (y & 1) * 8192 + (y >>> 1) * 80;
            for (int x = 0; x < width; x++) {
                int code;
                if (highResolution) {
                    code = ((frame.vram[row + x / 8] >>> (7 - x % 8)) & 1) != 0 ? frame.color & 15 : 0;
                } else {
                    code = palette[(frame.vram[row + x / 4] >>> (6 - 2 * (x % 4))) & 3];
                }
                pixels[y * width + x] = RGBI[code];
            }
        }
        return image;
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
    public String getName() {
        return monochrome ? "IBM MDA" : "IBM CGA";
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
        scanlineCycles = Math.max(1, (int) (frequencyKhz * (monochrome ? 54L : 64L) / 1000));
        frameCycles = scanlineCycles * (monochrome ? 370 : 262);
    }

    void attach(MemoryContext<Byte> memory) {
        this.memory = memory;
    }

    synchronized void reset() {
        Arrays.fill(crtc, 0);
        index = mode = color = cycle = frames = 0;
        crtc[10] = 0x20;
    }

    @Override
    public synchronized void advance(int cycles) {
        cycle += cycles;
        if (cycle >= frameCycles) {
            cycle %= frameCycles;
            frames++;
        }
    }

    @Override
    public boolean canRead(int port) {
        return decodes(port);
    }

    @Override
    public boolean canWrite(int port) {
        return decodes(port);
    }

    private boolean decodes(int port) {
        // The printer adapter owns the three MDA printer registers.
        return (port & 0xfff0) == basePort && !(port >= 0x3bc && port <= 0x3be);
    }

    @Override
    public synchronized Integer readData(int port) {
        switch (port & 0xf) {
            case 1:
            case 3:
            case 5:
            case 7:
                return index < crtc.length ? crtc[index] : 0xff;
            case 0xa:
                boolean verticalBlank = cycle >= visibleLines * scanlineCycles;
                boolean horizontalBlank = cycle % scanlineCycles >= scanlineCycles * 4 / 5;
                if (monochrome) return 0xf0 | (verticalBlank ? 8 : 0) | (horizontalBlank ? 1 : 0);
                return (verticalBlank ? 8 : 0) | (verticalBlank || horizontalBlank ? 1 : 0);
            default:
                return 0xff;
        }
    }

    @Override
    public synchronized void writeData(int port, Integer value) {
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
        if (frame.graphics || (frame.mode & 8) == 0) return "";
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

    /**
     * Render a snapshot of the current display.
     *
     * @return new RGB image of the visible frame
     */
    BufferedImage image() {
        Frame frame = snapshot();
        if (frame.graphics) return graphics(frame);
        int xScale = !monochrome && frame.columns == 40 ? 2 : 1;
        int yScale = monochrome ? 1 : 2;
        int width = cellWidth * xScale;
        int height = cellHeight * yScale;
        BufferedImage image = new BufferedImage(width * frame.columns, height * 25, BufferedImage.TYPE_INT_RGB);
        if ((frame.mode & 8) == 0) return image;
        int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        int stride = image.getWidth();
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
            int start = (i / frame.columns) * height * stride + (i % frame.columns) * width;
            for (int y = 0; y < height; y++) {
                int scanline = y / yScale;
                boolean cursor = i == frame.cursor && !frame.blinkPhase
                        && scanline >= frame.cursorStart && scanline <= frame.cursorEnd;
                boolean underline = visible && monochrome && (attr & 7) == 1 && y == height - 2;
                for (int x = 0; x < width; x++) {
                    boolean glyphPixel = visible && (glyph[scanline] & (1 << (x / xScale))) != 0;
                    pixels[start + y * stride + x] = cursor || underline || glyphPixel ? lit : unlit;
                }
            }
        }
        return image;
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
