/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile.attributeAddress;
import static net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile.bitmapAddress;

/**
 * Picture of the ZX Spectrum: the bitmap and attributes in the memory, and the border around them.
 * <p>
 * The emulation thread draws it as the CPU cycles pass, by cells of 8 pixels, so programs can change colours while the
 * picture is drawn. The border of Pentagon changes by 2 pixels. When the CPU does not run, other threads draw the whole
 * picture at once.
 */
@ThreadSafe
public class Screen {
    public static final int MAX_BORDER_SIZE = 48;
    public static final int FLASH_FRAMES = 16;
    public static final int RESET_BORDER = 7;

    static final int CELL_PIXELS = 8;
    private static final int CELL_CYCLES = 4;
    private static final int CELL_DRAW_CYCLE = 2; // the ULA takes the colour in the third cycle of a cell
    private static final int PIXELS_PER_CYCLE = CELL_PIXELS / CELL_CYCLES;
    private static final int FINE_BORDER_LEAD = 3; // Pentagon takes the colour of the border so many cycles ahead
    private static final int BORDER_CELLS = MAX_BORDER_SIZE / CELL_PIXELS;
    private static final int PAPER_CELLS = ModelProfile.SCREEN_WIDTH / CELL_PIXELS;
    private static final int LINE_CELLS = PAPER_CELLS + 2 * BORDER_CELLS;
    private static final int TIMEX_SCREEN = 0x2000; // distance of the second screen of Timex
    private static final int NORMAL = 0xD8;
    private static final int BRIGHT = 0xFF;

    private final ZxSpectrumBus bus;
    private final ModelProfile profile;
    private final int borderSize;
    private final int topLine;
    private final int bottomLine;
    private final int scale; // Timex has lines of 512 pixels, so each pixel of others takes 2 x 2
    private final int width;
    private final int height;
    private final int pictureStart; // position in the frame, where the first line of the picture starts
    @GuardedBy("this")
    private final int[] pixels;
    @GuardedBy("this")
    private KeyboardOverlay overlay; // null if it is hidden
    @GuardedBy("this")
    private int[] overlaidPixels; // enlarged picture with the overlay
    private final AtomicInteger frames = new AtomicInteger();
    private volatile int border = RESET_BORDER;
    private volatile int timexControl;
    private volatile PixelScreen target;
    private volatile Consumer<int[]> recorder;

    /**
     * Creates the screen.
     *
     * @param bus        bus with the memory
     * @param borderSize width of the border in pixels, a multiple of 8 up to {@value #MAX_BORDER_SIZE}. The border above
     *                   and below is smaller if the model has fewer lines there.
     */
    public Screen(ZxSpectrumBus bus, int borderSize) {
        if (borderSize < 0 || borderSize > MAX_BORDER_SIZE || borderSize % CELL_PIXELS != 0) {
            throw new IllegalArgumentException("Border size must be a multiple of " + CELL_PIXELS + " from 0 to "
                    + MAX_BORDER_SIZE + ", but is " + borderSize);
        }
        this.bus = bus;
        this.profile = bus.getProfile();
        this.borderSize = borderSize;
        this.topLine = Math.max(0, profile.linesBeforeScreen - borderSize);
        this.bottomLine = Math.min(profile.frameLines,
                profile.linesBeforeScreen + ModelProfile.SCREEN_HEIGHT + borderSize);
        this.scale = profile.paging == ModelProfile.Paging.TIMEX ? 2 : 1;
        this.width = (ModelProfile.SCREEN_WIDTH + 2 * borderSize) * scale;
        this.height = (bottomLine - topLine) * scale;
        this.pictureStart = profile.firstPixelTstate - profile.linesBeforeScreen * profile.lineTstates
                - BORDER_CELLS * CELL_CYCLES;
        this.pixels = new int[width * height];
    }

    /**
     * Returns the colour of the Spectrum. Bright black is black.
     *
     * @param index  colour 0 - 7: bit 0 is blue, bit 1 red and bit 2 green
     * @param bright true for the bright version
     * @return colour 0xRRGGBB
     */
    public static int colour(int index, boolean bright) {
        int intensity = bright ? BRIGHT : NORMAL;
        int red = (index & 2) != 0 ? intensity : 0;
        int green = (index & 4) != 0 ? intensity : 0;
        int blue = (index & 1) != 0 ? intensity : 0;
        return (red << 16) | (green << 8) | blue;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public int getBorder() {
        return border;
    }

    /**
     * Sets the colour of the border.
     *
     * @param colour colour 0 - 7, other bits are ignored
     */
    public void setBorder(int colour) {
        border = colour & 7;
    }

    public int getTimexControl() {
        return timexControl;
    }

    /**
     * Sets the video mode of Timex.
     *
     * @param control bits 0 - 2: mode, bits 3 - 5: colours of the mode with 512 pixels
     */
    public void setTimexControl(int control) {
        timexControl = control;
    }

    public boolean isFlashInverted() {
        return (frames.get() / FLASH_FRAMES) % 2 == 1;
    }

    /**
     * Sets the border colour, the video mode and the flash as after power on.
     */
    public void reset() {
        border = RESET_BORDER;
        timexControl = 0;
        frames.set(0);
    }

    /**
     * Sets the widget which shows the picture. The widget gets the size of the picture, which is larger with a keyboard.
     *
     * @param target widget, or null if there is none
     */
    public synchronized void attach(PixelScreen target) {
        if (target != null && target != this.target) {
            resize(target);
        }
        this.target = target;
    }

    public boolean isAttached() {
        return target != null;
    }

    /**
     * Shows or hides a keyboard over the picture. The widget gets an enlarged picture then, so the keyboard is readable.
     * Recorded frames do not have the keyboard.
     *
     * @param overlay keyboard, or null to hide it
     */
    public synchronized void setOverlay(KeyboardOverlay overlay) {
        int zoom = overlay == null ? 1 : overlay.getZoom(width);
        this.overlay = overlay;
        this.overlaidPixels = overlay == null ? null : new int[width * zoom * height * zoom];
        PixelScreen current = target;
        if (current != null) {
            resize(current);
        }
        show();
    }

    @GuardedBy("this")
    private void resize(PixelScreen target) {
        int zoom = overlay == null ? 1 : overlay.getZoom(width);
        target.resize(width * zoom, height * zoom);
    }

    /**
     * Sets a consumer of each finished frame. The emulation thread calls it.
     *
     * @param recorder gets pixels 0xRRGGBB by rows, in an array which is reused; or null
     */
    public void setRecorder(Consumer<int[]> recorder) {
        this.recorder = recorder;
    }

    /**
     * Draws the part of the picture which the beam passed.
     *
     * @param frameCycle current position in the frame
     * @param cycles     how many cycles passed
     */
    public void passedCycles(int frameCycle, long cycles) {
        if (target == null && recorder == null) {
            return;
        }
        int count = (int) Math.min(cycles, profile.frameTstates);
        int start = Math.floorMod(frameCycle - count - pictureStart, profile.frameTstates);
        if (profile.hasFineBorder()) {
            drawFineBorder(start, count);
        }
        int firstDraw = start + Math.floorMod(CELL_DRAW_CYCLE - start, CELL_CYCLES);
        if (firstDraw < start + count) {
            synchronized (this) {
                for (int position = firstDraw; position < start + count; position += CELL_CYCLES) {
                    int inFrame = position % profile.frameTstates;
                    int line = inFrame / profile.lineTstates;
                    int cell = inFrame % profile.lineTstates / CELL_CYCLES;
                    if (!profile.hasFineBorder() || isPaper(line, cell)) {
                        drawCell(line, cell, profile.hasSnow());
                    }
                }
            }
        }
    }

    private synchronized void drawFineBorder(int start, int count) {
        for (int i = 0; i < count; i++) {
            int position = (start + i + FINE_BORDER_LEAD) % profile.frameTstates;
            int line = position / profile.lineTstates;
            int cycle = position % profile.lineTstates;
            int left = cycle * PIXELS_PER_CYCLE - MAX_BORDER_SIZE + borderSize;
            if (line >= topLine && line < bottomLine && left >= 0 && left < width
                    && !isPaper(line, cycle / CELL_CYCLES)) {
                int from = (line - topLine) * width + left;
                Arrays.fill(pixels, from, from + PIXELS_PER_CYCLE, borderColour());
            }
        }
    }

    private boolean isPaper(int line, int cell) {
        int y = line - profile.linesBeforeScreen;
        int column = cell - BORDER_CELLS;
        return y >= 0 && y < ModelProfile.SCREEN_HEIGHT && column >= 0 && column < PAPER_CELLS;
    }

    /**
     * Counts a finished frame. Every {@value #FLASH_FRAMES} frames, ink and paper of flashing characters swap.
     */
    public void nextFrame() {
        frames.incrementAndGet();
        Consumer<int[]> current = recorder;
        if (current != null) {
            synchronized (this) {
                current.accept(pixels);
            }
        }
    }

    /**
     * Shows the picture on the widget, if there is one.
     */
    public synchronized void show() {
        PixelScreen current = target;
        if (current != null) {
            current.draw(overlay == null ? pixels : drawOverlay());
        }
    }

    @GuardedBy("this")
    private int[] drawOverlay() {
        int zoom = overlay.getZoom(width);
        int zoomedWidth = width * zoom;
        for (int y = 0; y < height; y++) {
            int start = y * zoom * zoomedWidth;
            for (int x = 0; x < zoomedWidth; x++) {
                overlaidPixels[start + x] = pixels[y * width + x / zoom];
            }
            for (int row = 1; row < zoom; row++) {
                System.arraycopy(overlaidPixels, start, overlaidPixels, start + row * zoomedWidth, zoomedWidth);
            }
        }
        overlay.draw(overlaidPixels, zoomedWidth, height * zoom);
        return overlaidPixels;
    }

    /**
     * Draws the whole picture by the current memory, and shows it.
     */
    public synchronized void redraw() {
        for (int line = topLine; line < bottomLine; line++) {
            for (int cell = 0; cell < LINE_CELLS; cell++) {
                drawCell(line, cell, false);
            }
        }
        show();
    }

    @GuardedBy("this")
    private void drawCell(int line, int cell, boolean snow) {
        int left = cell * CELL_PIXELS - MAX_BORDER_SIZE + borderSize;
        if (line < topLine || line >= bottomLine || left < 0 || left * scale >= width) {
            return;
        }
        int start = ((line - topLine) * width + left) * scale;
        if (isPaper(line, cell)) {
            int y = line - profile.linesBeforeScreen;
            int column = cell - BORDER_CELLS;
            if (snow) {
                int fetched = bus.fetchScreen(y, column);
                drawColours(start, fetched >>> 8, fetched & 0xFF);
            } else {
                drawPaper(start, y, column);
            }
        } else {
            Arrays.fill(pixels, start, start + CELL_PIXELS * scale, borderColour());
        }
        for (int row = 1; row < scale; row++) {
            System.arraycopy(pixels, start, pixels, start + row * width, CELL_PIXELS * scale);
        }
    }

    private int borderColour() {
        int control = timexControl;
        return isHighResolution(control) ? colour(highResolutionPaper(control), true) : colour(border, false);
    }

    private static boolean isHighResolution(int control) {
        return (control & 4) != 0;
    }

    private static int highResolutionPaper(int control) {
        return (control >>> 3) & 7;
    }

    @GuardedBy("this")
    private void drawPaper(int start, int y, int column) {
        int control = timexControl;
        int mode = control & 7;
        int screen = mode == 1 || mode == 3 ? TIMEX_SCREEN : 0;
        int bitmapAddress = bitmapAddress(y, column) + screen;
        int attributeAddress = attributeAddress(y, column) + screen;
        int bitmap = read(bitmapAddress);

        if (isHighResolution(control)) {
            int right;
            switch (mode) {
                case 4:
                    right = read(attributeAddress);
                    break;
                case 5:
                    right = read(attributeAddress + TIMEX_SCREEN);
                    break;
                case 6:
                    right = read(bitmapAddress + TIMEX_SCREEN);
                    break;
                default:
                    right = bitmap;
            }
            int paper = highResolutionPaper(control);
            drawDots(start, bitmap << 8 | right, 16, 1, colour(7 - paper, true), colour(paper, true));
            return;
        }

        int attribute;
        switch (mode) {
            case 2:
                attribute = read(bitmapAddress + TIMEX_SCREEN); // each line of a character has its colours
                break;
            case 3:
                attribute = bitmap;
                break;
            default:
                attribute = read(attributeAddress);
        }
        drawColours(start, bitmap, attribute);
    }

    @GuardedBy("this")
    private void drawColours(int start, int bitmap, int attribute) {
        boolean bright = (attribute & 0x40) != 0;
        int ink = colour(attribute & 7, bright);
        int paper = colour((attribute >> 3) & 7, bright);
        boolean swap = (attribute & 0x80) != 0 && isFlashInverted();
        drawDots(start, bitmap, 8, scale, swap ? paper : ink, swap ? ink : paper);
    }

    private int read(int address) {
        return bus.readScreenMemory(address) & 0xFF;
    }

    @GuardedBy("this")
    private void drawDots(int start, int dots, int count, int dotWidth, int ink, int paper) {
        int position = start;
        for (int bit = 1 << (count - 1); bit != 0; bit >>= 1) {
            int colour = (dots & bit) != 0 ? ink : paper;
            for (int i = 0; i < dotWidth; i++) {
                pixels[position++] = colour;
            }
        }
    }
}
