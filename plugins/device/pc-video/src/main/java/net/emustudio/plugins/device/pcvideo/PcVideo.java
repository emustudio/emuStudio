/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.device.pcvideo.api.VideoContext;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.event.FocusListener;
import java.awt.event.KeyListener;
import java.util.Arrays;

/**
 * IBM CGA or MDA adapter and its 6845 address, cursor and status registers.
 */
final class PcVideo implements VideoContext {
    @Override
    public String getName() {
        return isMonochrome() ? "IBM MDA" : "IBM CGA";
    }

    private static final Color[] RGBI = {
            new Color(0x000000), new Color(0x0000aa), new Color(0x00aa00), new Color(0x00aaaa),
            new Color(0xaa0000), new Color(0xaa00aa), new Color(0xaa5500), new Color(0xaaaaaa),
            new Color(0x555555), new Color(0x5555ff), new Color(0x55ff55), new Color(0x55ffff),
            new Color(0xff5555), new Color(0xff55ff), new Color(0xffff55), new Color(0xffffff)
    };
    private static final Color MDA_NORMAL = new Color(0x39c969), MDA_BRIGHT = new Color(0x8cffad);
    private final int address, memorySize;
    private final boolean monochrome;
    private final CharacterRom characterRom;
    private final int basePort;
    private final int[] crtc = new int[18];
    private int scanlineCycles, frameCycles;
    private final int visibleLines;
    private MemoryContext<Byte> memory;
    private int index, mode, color, cycle, frames;
    KeyListener keyboard;
    FocusListener keyboardFocus;

    PcVideo(boolean monochrome) {
        this.monochrome = monochrome;
        characterRom = new CharacterRom(monochrome);
        basePort = monochrome ? 0x3b0 : 0x3d0;
        address = monochrome ? 0xb0000 : 0xb8000;
        memorySize = monochrome ? 4096 : 16384;
        visibleLines = monochrome ? 350 : 200;
        setClockKhz(4773);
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
    public void setKeyboard(KeyListener keyboard, FocusListener focus) {
        this.keyboard = keyboard;
        this.keyboardFocus = focus;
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
        index = color = cycle = frames = 0;
        mode = 0;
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
    public boolean accepts(int port) {
        return (port & 0xfff0) == basePort;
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
                int ch = frame.vram[(y * frame.columns + x) * 2] & 0xff;
                text.append(characterRom.character(ch));
            }
            while (text.length() > row && text.charAt(text.length() - 1) == ' ') text.setLength(text.length() - 1);
            text.append('\n');
        }
        return text.toString();
    }

    @Override
    public BufferedImage image() {
        Frame frame = snapshot();
        if (frame.graphics) return graphics(frame);
        int xScale = !monochrome && frame.columns == 40 ? 2 : 1;
        int yScale = monochrome ? 1 : 2;
        int width = characterRom.width * xScale;
        int height = characterRom.height * yScale;
        BufferedImage image = new BufferedImage(width * frame.columns, height * 25, BufferedImage.TYPE_INT_RGB);
        if ((frame.mode & 8) == 0) return image;
        int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        int stride = image.getWidth();
        for (int i = 0; i < frame.vram.length / 2; i++) {
            int ch = frame.vram[i * 2] & 0xff;
            int attr = frame.vram[i * 2 + 1] & 0xff;
            boolean blink = (frame.mode & 0x20) != 0 && (attr & 0x80) != 0;
            boolean reverse = monochrome && (attr & 0x70) == 0x70;
            Color foreground = monochrome ? (attr & 8) != 0 ? MDA_BRIGHT : MDA_NORMAL : RGBI[attr & 15];
            Color background = monochrome ? Color.BLACK : RGBI[(attr >>> 4) & ((frame.mode & 0x20) == 0 ? 15 : 7)];
            int lit = (reverse ? background : foreground).getRGB();
            int unlit = (reverse ? foreground : background).getRGB();
            boolean visible = (!monochrome || (attr & 0x77) != 0) && (!blink || !frame.blinkPhase);
            int[] glyph = characterRom.glyph(ch);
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

    private static BufferedImage graphics(Frame frame) {
        boolean highResolution = (frame.mode & 0x10) != 0;
        int width = highResolution ? 640 : 320;
        BufferedImage image = new BufferedImage(width, 200, BufferedImage.TYPE_INT_RGB);
        if ((frame.mode & 8) == 0) return image;
        int intensity = (frame.color & 0x10) == 0 ? 0 : 8;
        int set = (frame.mode & 4) != 0 ? 1 : (frame.color & 0x20) != 0 ? 3 : 2;
        int[] palette = {frame.color & 15, set + intensity, 4 + (set == 3 ? 1 : 0) + intensity,
                6 + (set == 2 ? 0 : 1) + intensity};
        for (int y = 0; y < 200; y++) {
            int row = (y & 1) * 8192 + (y >>> 1) * 80;
            for (int x = 0; x < width; x++) {
                int code;
                if (highResolution) {
                    code = ((frame.vram[row + x / 8] >>> (7 - x % 8)) & 1) != 0 ? frame.color & 15 : 0;
                } else {
                    code = palette[(frame.vram[row + x / 4] >>> (6 - 2 * (x % 4))) & 3];
                }
                image.setRGB(x, y, RGBI[code].getRGB());
            }
        }
        return image;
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
