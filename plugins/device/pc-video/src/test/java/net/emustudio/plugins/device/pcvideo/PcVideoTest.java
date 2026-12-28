/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import org.junit.Test;

import java.awt.image.BufferedImage;
import java.util.Arrays;

import static net.emustudio.plugins.device.pcvideo.VideoTestMemory.videoMemory;
import static org.junit.Assert.*;

public class PcVideoTest {
    private static final int CGA_BASE = 0x3d0;
    private static final int MDA_BASE = 0x3b0;
    private static final int CGA_MEMORY = 0xb8000;
    private static final int MDA_MEMORY = 0xb0000;
    private static final int BLACK = 0xff000000;
    private static final int WHITE = 0xffffffff;

    private static PcVideo attachedVideo(boolean monochrome, int address, byte[] vram) {
        PcVideo video = new PcVideo(monochrome);
        video.attach(videoMemory(address, vram));
        video.reset();
        return video;
    }

    private static void writeCrtc(PcVideo video, int basePort, int register, int value) {
        video.write(basePort + 4, register);
        video.write(basePort + 5, value);
    }

    private static void setDisplayStart(PcVideo video, int basePort, int wordAddress) {
        writeCrtc(video, basePort, 12, wordAddress >>> 8);
        writeCrtc(video, basePort, 13, wordAddress & 0xff);
    }

    private static void advanceCgaFrames(PcVideo video, int frames) {
        for (int frame = 0; frame < frames; frame++) {
            video.advance(16_768); // One frame at 1 MHz.
        }
    }

    private static BufferedImage image(PcVideo video) {
        BufferedImage image = new BufferedImage(video.width(), video.height(), BufferedImage.TYPE_INT_RGB);
        int[] pixels = new int[video.width() * video.height()];
        Arrays.fill(pixels, 0x123456); // draw() must replace every pixel
        video.draw(pixels);
        image.setRGB(0, 0, video.width(), video.height(), pixels, 0, video.width());
        return image;
    }

    /**
     * Every second dot and scanline of the CGA graphics 320x200.
     */
    private static BufferedImage lowResolution(PcVideo video) {
        BufferedImage image = image(video);
        BufferedImage half = new BufferedImage(320, 200, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 200; y++) {
            for (int x = 0; x < 320; x++) {
                assertSolidColor(image, 2 * x, 2 * y, 2, 2, image.getRGB(2 * x, 2 * y));
                half.setRGB(x, y, image.getRGB(2 * x, 2 * y));
            }
        }
        return half;
    }

    private static int[] pixels(BufferedImage image, int x, int y, int width, int height) {
        return image.getRGB(x, y, width, height, null, 0, width);
    }

    private static boolean containsColor(BufferedImage image, int x, int y, int width, int height, int color) {
        for (int pixel : pixels(image, x, y, width, height)) {
            if (pixel == color) return true;
        }
        return false;
    }

    private static void assertSolidColor(BufferedImage image, int x, int y, int width, int height, int color) {
        for (int row = y; row < y + height; row++) {
            for (int column = x; column < x + width; column++) {
                int actual = image.getRGB(column, row);
                if (actual != color) {
                    fail(String.format("Pixel at (%d, %d) expected #%08x but was #%08x", column, row, color, actual));
                }
            }
        }
    }

    @Test
    public void adaptersClaimOnlyTheirOwnPortRanges() {
        PcVideo cga = new PcVideo(false);
        PcVideo mda = new PcVideo(true);

        for (PcVideo video : new PcVideo[]{cga, mda}) {
            int base = video.isMonochrome() ? MDA_BASE : CGA_BASE;
            for (int port = 0x380; port < 0x400; port++) {
                boolean decoded = port >= base && port <= base + 0xf && !(port >= 0x3bc && port <= 0x3be);
                assertEquals("Port 0x" + Integer.toHexString(port), decoded, video.decodesPort(port));
            }
        }
    }

    @Test
    public void mirroredCrtcPortsShareARegisterIndexAndMaskItToFiveBits() {
        PcVideo video = new PcVideo(false);
        video.reset();
        video.write(0x3d0, 0xf1); // Select register 17, the last implemented register.
        video.write(0x3d3, 0xa5);
        video.write(0x3d4, 12);
        video.write(0x3d7, 0x12);

        video.write(0x3d2, 17);
        int lastRegister = video.read(0x3d5);
        video.write(0x3d6, 12);
        int startAddressHigh = video.read(0x3d1);

        assertEquals(0xa5, lastRegister);
        assertEquals(0x12, startAddressHigh);
    }

    @Test
    public void unsupportedRegisterAndPortAccessesLeaveCrtcDataIntact() {
        PcVideo video = new PcVideo(true);
        video.reset();
        writeCrtc(video, MDA_BASE, 17, 0x5a);

        video.write(0x3b4, 18);
        video.write(0x3b5, 0xa5);
        int unsupportedRegister = video.read(0x3b5);
        video.write(0x3b4, 17);
        video.write(0x3bb, 0x70);
        int unsupportedPort = video.read(0x3bb);
        int lastRegister = video.read(0x3b5);

        assertEquals(0xff, unsupportedRegister);
        assertEquals(0xff, unsupportedPort);
        assertEquals(0x5a, lastRegister);
    }

    @Test
    public void cgaStatusMarksHorizontalAndVerticalBlankingAtTheirBoundaries() {
        PcVideo video = new PcVideo(false);
        video.setClockKhz(1_000); // 64 cycles per scanline and 262 scanlines per frame.
        video.reset();

        // Cross the horizontal blanking threshold on the first scanline.
        video.advance(50);
        int beforeHorizontalBlank = video.read(0x3da);
        video.advance(1);
        int horizontalBlank = video.read(0x3da);
        video.advance(13);
        int nextScanline = video.read(0x3da);

        assertEquals(0x00, beforeHorizontalBlank);
        assertEquals(0x01, horizontalBlank);
        assertEquals(0x00, nextScanline);

        // Enter vertical blanking after 200 visible scanlines, then wrap the frame.
        video.advance(12_799 - 64);
        int lastVisibleCycle = video.read(0x3da);
        video.advance(1);
        int verticalBlank = video.read(0x3da);
        video.advance(3_967);
        int lastCycle = video.read(0x3da);
        video.advance(1);
        int newFrame = video.read(0x3da);

        assertEquals(0x01, lastVisibleCycle);
        assertEquals(0x09, verticalBlank);
        assertEquals(0x09, lastCycle);
        assertEquals(0x00, newFrame);
    }

    @Test
    public void mdaStatusKeepsHorizontalBlankingSeparateDuringVerticalBlanking() {
        PcVideo video = new PcVideo(true);
        video.setClockKhz(1_000); // 54 cycles per scanline and 370 scanlines per frame.
        video.reset();
        video.advance(18_899);

        // The last visible cycle is horizontally blank. The next line is vertically blank.
        int lastVisibleCycle = video.read(0x3ba);
        video.advance(1);
        int verticalBlank = video.read(0x3ba);
        video.advance(42);
        int beforeHorizontalBlank = video.read(0x3ba);
        video.advance(1);
        int bothBlank = video.read(0x3ba);

        assertEquals(0xf1, lastVisibleCycle);
        assertEquals(0xf8, verticalBlank);
        assertEquals(0xf8, beforeHorizontalBlank);
        assertEquals(0xf9, bothBlank);

        // Cross the frame boundary and keep 43 cycles of overshoot.
        video.advance(1_080);
        int newFrameHorizontalBlank = video.read(0x3ba);

        assertEquals(0xf1, newFrameHorizontalBlank);
    }

    @Test
    public void resetRestoresTheCrtcDefaultsAndTimingAndBlanksText() {
        byte[] vram = new byte[16_384];
        vram[2] = 'A';
        vram[3] = 0x0f;
        PcVideo video = attachedVideo(false, CGA_MEMORY, vram);
        video.setClockKhz(1_000);
        video.write(0x3d8, 0x08);
        setDisplayStart(video, CGA_BASE, 1);
        writeCrtc(video, CGA_BASE, 10, 0);
        video.advance(12_800);

        video.reset();
        int selectedRegister = video.read(0x3d5);
        int status = video.read(0x3da);
        String text = video.text();
        video.write(0x3d4, 10);
        int cursorStart = video.read(0x3d5);
        video.write(0x3d4, 13);
        int startAddressLow = video.read(0x3d5);

        assertEquals(0x00, selectedRegister);
        assertEquals(0x00, status);
        assertEquals("", text);
        assertEquals(0x20, cursorStart);
        assertEquals(0x00, startAddressLow);
    }

    @Test
    public void fortyColumnTextDecodesCp437AndTrimsOnlyTrailingSpaces() {
        byte[] vram = new byte[16_384];
        vram[0] = ' ';
        vram[2] = 0x01; // Smiley from the PC display's control-character glyphs.
        vram[4] = ' ';
        vram[6] = (byte) 0x82; // é in CP437.
        vram[7] = 0x5f;
        vram[78] = 0x7f; // House glyph in the final column.
        vram[80] = 'B';
        PcVideo video = attachedVideo(false, CGA_MEMORY, vram);
        video.write(0x3d8, 0x08);

        String text = video.text();

        assertEquals(" ☺ é" + " ".repeat(35) + "⌂\nB\n" + "\n".repeat(23), text);
    }

    @Test
    public void cgaTextUsesEightyColumnsWhenTheColumnBitIsSet() {
        byte[] vram = new byte[16_384];
        vram[158] = 'X';
        vram[160] = 'Y';
        PcVideo video = attachedVideo(false, CGA_MEMORY, vram);
        video.write(0x3d8, 0x09);

        String text = video.text();

        assertEquals(" ".repeat(79) + "X\nY\n" + "\n".repeat(23), text);
    }

    @Test
    public void cgaDisplayStartIsAWordAddressAndWrapsAtTheEndOfVideoMemory() {
        byte[] vram = new byte[16_384];
        vram[0x3ffe] = 'A';
        vram[0] = 'B';
        PcVideo video = attachedVideo(false, CGA_MEMORY, vram);
        video.write(0x3d8, 0x08);
        setDisplayStart(video, CGA_BASE, 0x1fff);

        String text = video.text();

        assertEquals("AB\n" + "\n".repeat(24), text);
    }

    @Test
    public void mdaUsesEightyColumnTextAndWrapsInsideItsFourKilobyteWindow() {
        byte[] vram = new byte[4_096];
        vram[0x0ffe] = 'A';
        vram[156] = 'Z';
        vram[158] = 'B';
        PcVideo video = attachedVideo(true, MDA_MEMORY, vram);
        video.write(0x3b8, 0x0a); // CGA's graphics bit does not select graphics on MDA.
        setDisplayStart(video, MDA_BASE, 0x07ff);

        String text = video.text();

        assertEquals("A" + " ".repeat(78) + "Z\nB\n" + "\n".repeat(23), text);
    }

    @Test
    public void disabledTextBlanksPixelsAndSuppressesTheTextDump() {
        byte[] vram = new byte[16_384];
        vram[0] = 'A';
        vram[1] = (byte) 0xff;
        PcVideo video = attachedVideo(false, CGA_MEMORY, vram);
        video.write(0x3d8, 0x01);

        BufferedImage image = image(video);
        String text = video.text();

        assertEquals(640, image.getWidth());
        assertEquals(400, image.getHeight());
        assertSolidColor(image, 0, 0, 640, 400, BLACK);
        assertEquals("", text);
    }

    @Test
    public void fortyColumnTextDoublesTheGlyphWidthAndScanlineHeight() {
        byte[] vram = new byte[16_384];
        vram[0] = 'A';
        vram[1] = 0x1f;
        PcVideo video = attachedVideo(false, CGA_MEMORY, vram);

        video.write(0x3d8, 0x09);
        BufferedImage eightyColumns = image(video);
        video.write(0x3d8, 0x08);
        BufferedImage fortyColumns = image(video);

        assertEquals(640, fortyColumns.getWidth());
        assertEquals(400, fortyColumns.getHeight());
        assertTrue(containsColor(eightyColumns, 0, 0, 8, 16, WHITE));
        assertTrue(containsColor(eightyColumns, 0, 0, 8, 16, 0xff0000aa));
        for (int y = 0; y < 16; y += 2) {
            for (int x = 0; x < 8; x++) {
                int expectedColor = eightyColumns.getRGB(x, y);
                assertSolidColor(eightyColumns, x, y, 1, 2, expectedColor);
                assertSolidColor(fortyColumns, x * 2, y, 2, 2, expectedColor);
            }
        }
    }

    @Test
    public void cgaTextAttributeBitSevenSelectsBrightBackgroundWhenBlinkingIsOff() {
        byte[] vram = new byte[16_384];
        vram[0] = ' ';
        vram[1] = (byte) 0x9f;
        PcVideo video = attachedVideo(false, CGA_MEMORY, vram);

        video.write(0x3d8, 0x09);
        BufferedImage brightBackground = image(video);
        video.write(0x3d8, 0x29);
        BufferedImage blinkingEnabled = image(video);

        assertSolidColor(brightBackground, 0, 0, 8, 16, 0xff5555ff);
        assertSolidColor(blinkingEnabled, 0, 0, 8, 16, 0xff0000aa);
    }

    @Test
    public void cgaBlinkHidesOnlyMarkedCharactersAndShowsThemAgain() {
        byte[] vram = new byte[16_384];
        vram[0] = 'A';
        vram[1] = (byte) 0x9f;
        vram[2] = 'A';
        vram[3] = 0x1f;
        PcVideo video = attachedVideo(false, CGA_MEMORY, vram);
        video.setClockKhz(1_000);
        video.write(0x3d8, 0x29);

        BufferedImage visiblePhase = image(video);

        assertArrayEquals(pixels(visiblePhase, 8, 0, 8, 16), pixels(visiblePhase, 0, 0, 8, 16));
        assertTrue(containsColor(visiblePhase, 0, 0, 8, 16, WHITE));

        // At frame 16, the marked cell keeps its background while its neighbor stays visible.
        advanceCgaFrames(video, 16);
        BufferedImage hiddenPhase = image(video);

        assertSolidColor(hiddenPhase, 0, 0, 8, 16, 0xff0000aa);
        assertArrayEquals(pixels(visiblePhase, 8, 0, 8, 16), pixels(hiddenPhase, 8, 0, 8, 16));

        // At frame 32, the marked glyph returns.
        advanceCgaFrames(video, 16);
        BufferedImage nextVisiblePhase = image(video);

        assertArrayEquals(pixels(visiblePhase, 0, 0, 8, 16), pixels(nextVisiblePhase, 0, 0, 8, 16));
    }

    @Test
    public void cursorUsesTheWrappedDisplayAddressAndInclusiveScanlineRange() {
        byte[] vram = new byte[16_384];
        vram[0] = ' ';
        vram[1] = 0x0f;
        PcVideo video = attachedVideo(false, CGA_MEMORY, vram);
        video.setClockKhz(1_000);
        video.write(0x3d8, 0x09);
        setDisplayStart(video, CGA_BASE, 0x1fff);
        writeCrtc(video, CGA_BASE, 14, 0);
        writeCrtc(video, CGA_BASE, 15, 0);
        writeCrtc(video, CGA_BASE, 10, 2);
        writeCrtc(video, CGA_BASE, 11, 3);

        // The cursor at VRAM word zero appears in the second cell after wrapping.
        BufferedImage cursorVisible = image(video);

        assertSolidColor(cursorVisible, 0, 0, 8, 16, BLACK);
        assertSolidColor(cursorVisible, 8, 0, 8, 4, BLACK);
        assertSolidColor(cursorVisible, 8, 4, 8, 4, WHITE);
        assertSolidColor(cursorVisible, 8, 8, 8, 8, BLACK);

        // The cursor blinks even when text attributes do not blink.
        advanceCgaFrames(video, 16);
        BufferedImage cursorHidden = image(video);

        assertSolidColor(cursorHidden, 8, 0, 8, 16, BLACK);
    }

    @Test
    public void cgaTextUsesTheCharacterRomTopScanline() {
        byte[] vram = new byte[16_384];
        vram[0] = (byte) 0x83; // â, whose circumflex starts on scanline zero.
        vram[1] = 0x0f;
        PcVideo video = attachedVideo(false, CGA_MEMORY, vram);
        writeCrtc(video, CGA_BASE, 10, 0x20); // Hide the cursor.
        video.write(0x3d8, 0x09);

        BufferedImage image = image(video);
        int[] scanlines = new int[8];
        for (int y = 0; y < scanlines.length; y++) {
            for (int x = 0; x < 8; x++) {
                scanlines[y] = (scanlines[y] << 1) | (image.getRGB(x, y * 2) == BLACK ? 0 : 1);
            }
        }

        assertArrayEquals(new int[]{0x7e, 0xc3, 0x3c, 0x06, 0x3e, 0x66, 0x3f, 0x00}, scanlines);
    }

    @Test
    public void mdaTextRendersNormalBrightReverseAndInvisibleAttributes() {
        byte[] vram = new byte[4_096];
        vram[0] = 'A';
        vram[1] = 0x07;
        vram[2] = 'A';
        vram[3] = 0x0f;
        vram[4] = 'A';
        vram[5] = 0x70;
        vram[6] = 'A';
        vram[7] = 0x08;
        PcVideo video = attachedVideo(true, MDA_MEMORY, vram);
        video.write(0x3b8, 0x08);

        BufferedImage image = image(video);
        int[] normal = pixels(image, 0, 0, 9, 14);
        int[] bright = pixels(image, 9, 0, 9, 14);
        int[] reverse = pixels(image, 18, 0, 9, 14);

        assertEquals(720, image.getWidth());
        assertEquals(350, image.getHeight());
        assertTrue(containsColor(image, 0, 0, 9, 14, 0xff39c969));
        assertTrue(containsColor(image, 0, 0, 9, 14, BLACK));
        assertSolidColor(image, 27, 0, 9, 14, BLACK);
        for (int pixel = 0; pixel < normal.length; pixel++) {
            boolean background = normal[pixel] == BLACK;
            assertEquals("Bright text at cell pixel " + pixel, background ? BLACK : 0xff8cffad, bright[pixel]);
            assertEquals("Reverse video at cell pixel " + pixel, background ? 0xff39c969 : BLACK, reverse[pixel]);
        }
    }

    @Test
    public void mdaTextUsesRomScanlinesAndJoinsBoxDrawingCells() {
        byte[] vram = new byte[4_096];
        vram[0] = 'M';
        vram[1] = 0x07;
        vram[2] = vram[4] = (byte) 0xc4;
        vram[3] = vram[5] = 0x07;
        PcVideo video = attachedVideo(true, MDA_MEMORY, vram);
        writeCrtc(video, MDA_BASE, 10, 0x20); // Hide the cursor.
        video.write(0x3b8, 0x08);

        BufferedImage image = image(video);
        int[] scanlines = new int[14];
        for (int y = 0; y < scanlines.length; y++) {
            for (int x = 0; x < 9; x++) {
                scanlines[y] = (scanlines[y] << 1) | (image.getRGB(x, y) == BLACK ? 0 : 1);
            }
        }

        assertArrayEquals(new int[]{0, 0, 0x186, 0x1ce, 0x1fe, 0x1b6, 0x186, 0x186, 0x186, 0x186, 0x186, 0, 0, 0},
                scanlines);
        assertSolidColor(image, 9, 6, 18, 1, BLACK);
        assertSolidColor(image, 9, 7, 18, 1, 0xff39c969);
        assertSolidColor(image, 9, 8, 18, 1, BLACK);
    }

    @Test
    public void mdaUnderlineFillsThePenultimateScanlineOfABlankCharacter() {
        byte[] vram = new byte[4_096];
        vram[0] = ' ';
        vram[1] = 0x01;
        vram[2] = ' ';
        vram[3] = 0x07;
        PcVideo video = attachedVideo(true, MDA_MEMORY, vram);
        video.write(0x3b8, 0x08);

        BufferedImage image = image(video);

        assertSolidColor(image, 0, 0, 9, 12, BLACK);
        assertSolidColor(image, 0, 12, 9, 1, 0xff39c969);
        assertSolidColor(image, 0, 13, 9, 1, BLACK);
        assertSolidColor(image, 9, 0, 9, 14, BLACK);
    }

    @Test
    public void cgaLowResolutionGraphicsDecodePackedPixelsFromBothScanlineBanks() {
        byte[] vram = new byte[16_384];
        vram[0] = 0x1b; // Pixel codes 0, 1, 2, 3 from left to right.
        vram[0x2000] = (byte) 0xe4; // Reverse the order on the first odd line.
        vram[80] = 0x40; // First pixel on the second even line.
        vram[0x3f3f] = 0x02; // Last pixel on the last odd line.
        PcVideo video = attachedVideo(false, CGA_MEMORY, vram);
        video.write(0x3d8, 0x0a);
        video.write(0x3d9, 0x01); // Blue background with the green, red and brown palette.

        BufferedImage image = lowResolution(video);
        String text = video.text();

        assertArrayEquals(new int[]{0xff0000aa, 0xff00aa00, 0xffaa0000, 0xffaa5500}, pixels(image, 0, 0, 4, 1));
        assertArrayEquals(new int[]{0xffaa5500, 0xffaa0000, 0xff00aa00, 0xff0000aa}, pixels(image, 0, 1, 4, 1));
        assertEquals(0xff00aa00, image.getRGB(0, 2));
        assertEquals(0xffaa0000, image.getRGB(319, 199));
        assertEquals("", text);
    }

    @Test
    public void cgaPaletteSelectAndIntensityChangeTheThreeNonzeroPixelColors() {
        byte[] vram = new byte[16_384];
        vram[0] = 0x1b;
        PcVideo video = attachedVideo(false, CGA_MEMORY, vram);
        video.write(0x3d8, 0x0a);

        video.write(0x3d9, 0x25);
        BufferedImage normalPalette = lowResolution(video);
        video.write(0x3d9, 0x35);
        BufferedImage brightPalette = lowResolution(video);

        assertArrayEquals(new int[]{0xffaa00aa, 0xff00aaaa, 0xffaa00aa, 0xffaaaaaa}, pixels(normalPalette, 0, 0, 4, 1));
        assertArrayEquals(new int[]{0xffaa00aa, 0xff55ffff, 0xffff55ff, WHITE}, pixels(brightPalette, 0, 0, 4, 1));
    }

    @Test
    public void cgaBurstDisableOverridesThePaletteSelectBit() {
        byte[] vram = new byte[16_384];
        vram[0] = 0x1b;
        PcVideo video = attachedVideo(false, CGA_MEMORY, vram);
        video.write(0x3d9, 0x35);

        video.write(0x3d8, 0x0e);
        BufferedImage image = lowResolution(video);

        assertArrayEquals(new int[]{0xffaa00aa, 0xff55ffff, 0xffff5555, WHITE}, pixels(image, 0, 0, 4, 1));
    }

    @Test
    public void cgaHighResolutionGraphicsUseOneBitPerPixelAndTheSelectedForeground() {
        byte[] vram = new byte[16_384];
        vram[0] = (byte) 0x81;
        vram[1] = 0x40;
        vram[0x2000 + 79] = 0x01;
        PcVideo video = attachedVideo(false, CGA_MEMORY, vram);
        video.write(0x3d8, 0x1a);
        video.write(0x3d9, 0x3e);

        BufferedImage image = image(video);

        assertEquals(640, image.getWidth());
        assertEquals(400, image.getHeight());
        int foreground = 0xffffff55;
        assertArrayEquals(new int[]{foreground, BLACK, BLACK, BLACK, BLACK, BLACK, BLACK, foreground, BLACK, foreground},
                pixels(image, 0, 0, 10, 1));
        assertEquals(foreground, image.getRGB(639, 2));
        assertEquals(BLACK, image.getRGB(638, 2));
    }

    @Test
    public void disabledGraphicsKeepsItsResolutionAndBlanksThePixels() {
        byte[] vram = new byte[16_384];
        vram[0] = (byte) 0xff;
        PcVideo video = attachedVideo(false, CGA_MEMORY, vram);
        video.write(0x3d8, 0x12);
        video.write(0x3d9, 0x0f);

        BufferedImage image = image(video);

        assertEquals(640, image.getWidth());
        assertEquals(400, image.getHeight());
        assertSolidColor(image, 0, 0, 640, 400, BLACK);
    }
}
