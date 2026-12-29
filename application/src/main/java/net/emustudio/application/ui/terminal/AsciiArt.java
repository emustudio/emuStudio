/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Converts a picture to colored ASCII characters.
 * <p>
 * Each character covers {@value #CELL_WIDTH} x {@value #CELL_HEIGHT} pixels of the scaled picture, and it is the one
 * with the most similar shape. If the picture contains letters of a known font, they are written as real letters. It is
 * not thread-safe.
 */
final class AsciiArt {
    static final int CELL_WIDTH = 4;
    static final int CELL_HEIGHT = 8;
    private static final int CELL_PIXELS = CELL_WIDTH * CELL_HEIGHT;
    private static final int TILE = 8;
    private static final char FIRST_GLYPH = ' ';
    private static final int FULL = 15; // a part of a cell which is fully covered by a glyph
    private static final int FIRST_LINE = 0xF; // pixels of the top edge of a cell
    private static final int FIRST_COLUMN = 0x11111111; // pixels of the left edge of a cell
    private static final int LOW_ROW = 6; // from where a horizontal line is drawn at the bottom
    private static final int MAX_CACHED_GLYPHS = 1 << 16;
    private static final int DOT_PIXELS = 3; // smaller shapes are not drawn if no character is similar

    private static final int[][] GLYPHS = loadGlyphs();
    private static final int[] GLYPH_SQUARES = Arrays.stream(GLYPHS)
            .mapToInt(glyph -> Arrays.stream(glyph).map(part -> part * part).sum())
            .toArray();
    private static final Map<Long, Character> LETTERS = loadLetters();

    private final Map<Integer, Character> glyphs = new HashMap<>(); // by the shape
    private int columns;
    private int rows;
    private char[] chars = new char[0];
    private int[] foreground = new int[0];
    private int[] background = new int[0];

    // Scaled picture, by cells; each cell has its different colors and how many pixels have them
    private int[] pixels = new int[0];
    private int[] colors = new int[0];
    private int[] counts = new int[0];
    private int[] colorCount = new int[0];

    /**
     * Converts a picture. It is stretched to the given number of characters.
     *
     * @param picture colors 0xRRGGBB, by rows
     * @param width   width of the picture
     * @param height  height of the picture
     * @param columns number of columns, at least 1
     * @param rows    number of rows, at least 1
     */
    void draw(int[] picture, int width, int height, int columns, int rows) {
        allocate(columns, rows);
        if (glyphs.size() > MAX_CACHED_GLYPHS) {
            glyphs.clear();
        }
        scale(picture, width, height);
        for (int cell = 0; cell < chars.length; cell++) {
            countColors(cell);
        }
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                drawShape(column, row);
            }
        }
        for (int y = 0; y < height / TILE; y++) {
            for (int x = 0; x < width / TILE; x++) {
                drawLetter(picture, width, height, x, y);
            }
        }
    }

    int getColumns() {
        return columns;
    }

    int getRows() {
        return rows;
    }

    char getChar(int column, int row) {
        return chars[row * columns + column];
    }

    int getForeground(int column, int row) {
        return foreground[row * columns + column];
    }

    int getBackground(int column, int row) {
        return background[row * columns + column];
    }

    private void allocate(int columns, int rows) {
        this.columns = columns;
        this.rows = rows;
        int size = columns * rows;
        if (chars.length != size) {
            chars = new char[size];
            foreground = new int[size];
            background = new int[size];
            pixels = new int[size * CELL_PIXELS];
            colors = new int[size * CELL_PIXELS];
            counts = new int[size * CELL_PIXELS];
            colorCount = new int[size];
        }
    }

    /**
     * Repeats pixels if the picture is smaller, or mixes them if it is larger.
     */
    private void scale(int[] picture, int width, int height) {
        int scaledWidth = columns * CELL_WIDTH;
        int scaledHeight = rows * CELL_HEIGHT;
        for (int y = 0; y < scaledHeight; y++) {
            int top = y * height / scaledHeight;
            int bottom = Math.max(top + 1, (y + 1) * height / scaledHeight);
            for (int x = 0; x < scaledWidth; x++) {
                int left = x * width / scaledWidth;
                int right = Math.max(left + 1, (x + 1) * width / scaledWidth);
                int cell = y / CELL_HEIGHT * columns + x / CELL_WIDTH;
                pixels[cell * CELL_PIXELS + y % CELL_HEIGHT * CELL_WIDTH + x % CELL_WIDTH] =
                        mix(picture, width, left, right, top, bottom);
            }
        }
    }

    private static int mix(int[] picture, int width, int left, int right, int top, int bottom) {
        int count = (right - left) * (bottom - top);
        if (count == 1) {
            return picture[top * width + left] & 0xFFFFFF;
        }
        int red = 0;
        int green = 0;
        int blue = 0;
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                int color = picture[y * width + x];
                red += (color >> 16) & 0xFF;
                green += (color >> 8) & 0xFF;
                blue += color & 0xFF;
            }
        }
        return (red / count) << 16 | (green / count) << 8 | blue / count;
    }

    private void countColors(int cell) {
        int start = cell * CELL_PIXELS;
        int size = 0;
        for (int i = start; i < start + CELL_PIXELS; i++) {
            int known = start;
            while (known < start + size && colors[known] != pixels[i]) {
                known++;
            }
            if (known == start + size) {
                colors[known] = pixels[i];
                counts[known] = 0;
                size++;
            }
            counts[known]++;
        }
        colorCount[cell] = size;
    }

    private void drawShape(int column, int row) {
        int cell = row * columns + column;
        int start = cell * CELL_PIXELS;
        int paper = findPaper(column, row);
        int ink = paper;
        for (int i = start; i < start + colorCount[cell]; i++) {
            if (distance(colors[i], paper) > distance(ink, paper)) {
                ink = colors[i];
            }
        }
        int shape = 0;
        for (int i = 0; i < CELL_PIXELS; i++) {
            int color = pixels[start + i];
            if (distance(color, ink) < distance(color, paper)) {
                shape |= 1 << i;
            }
        }
        background[cell] = paper;
        foreground[cell] = ink;
        chars[cell] = (shape == 0) ? ' ' : glyphs.computeIfAbsent(shape, AsciiArt::findGlyph);
    }

    /**
     * Finds the color of a cell which is the most common in its neighborhood. If each cell used its own most common color,
     * neighbors with a similar content could have opposite colors.
     */
    private int findPaper(int column, int row) {
        int cell = row * columns + column;
        int start = cell * CELL_PIXELS;
        int paper = colors[start];
        if (colorCount[cell] == 1) {
            return paper;
        }
        int best = 0;
        for (int i = start; i < start + colorCount[cell]; i++) {
            int score = 0;
            for (int y = Math.max(0, row - 1); y <= Math.min(rows - 1, row + 1); y++) {
                for (int x = Math.max(0, column - 1); x <= Math.min(columns - 1, column + 1); x++) {
                    score += count(y * columns + x, colors[i]);
                }
            }
            if (score > best) {
                best = score;
                paper = colors[i];
            }
        }
        return paper;
    }

    private int count(int cell, int color) {
        int start = cell * CELL_PIXELS;
        for (int i = start; i < start + colorCount[cell]; i++) {
            if (colors[i] == color) {
                return counts[i];
            }
        }
        return 0;
    }

    /**
     * Writes the letter which is in a tile of the picture, if there is one.
     */
    private void drawLetter(int[] picture, int width, int height, int tileX, int tileY) {
        int start = (tileY * width + tileX) * TILE;
        int first = picture[start];
        int second = first;
        long shape = 0; // pixels of the second color
        for (int y = 0; y < TILE; y++) {
            for (int x = 0; x < TILE; x++) {
                int color = picture[start + y * width + x];
                if (color != first) {
                    if (second == first) {
                        second = color;
                    } else if (color != second) {
                        return;
                    }
                    shape |= 1L << (63 - y * TILE - x);
                }
            }
        }
        Character letter = LETTERS.get(shape);
        boolean inverse = letter == null;
        if (inverse) {
            letter = LETTERS.get(~shape);
        }
        if (letter == null) {
            return;
        }
        int left = tileX * TILE * columns / width;
        int right = Math.max(left + 1, (tileX + 1) * TILE * columns / width);
        int top = tileY * TILE * rows / height;
        int bottom = (tileY + 1) * TILE * rows / height;
        int middle = (top + bottom - 1) / 2;
        if (rows * TILE < height) {
            // Some lines of the text are left out, because mixed lines would be unreadable
            middle = (2 * tileY + 1) * TILE * rows / (2 * height);
            if ((2 * middle + 1) * height / (2 * rows * TILE) != tileY) {
                return;
            }
            top = middle;
            bottom = middle + 1;
        }
        for (int row = top; row < bottom; row++) {
            for (int cell = row * columns + left; cell < row * columns + right; cell++) {
                chars[cell] = ' ';
                background[cell] = (inverse ? second : first) & 0xFFFFFF;
                foreground[cell] = (inverse ? first : second) & 0xFFFFFF;
            }
        }
        chars[middle * columns + (left + right - 1) / 2] = letter;
    }

    private static char findGlyph(int shape) {
        // Characters don't reach the edges of a cell, so letters would be more similar to parts of long lines
        for (int row = 0; row < CELL_HEIGHT; row++) {
            int line = FIRST_LINE << (row * CELL_WIDTH);
            int thickLine = line | line << CELL_WIDTH;
            if (shape == line || shape == thickLine) {
                return row < LOW_ROW ? '-' : '_';
            }
            if (isCrossing(shape, line) || isCrossing(shape, thickLine)) {
                return '+';
            }
        }
        for (int column = 0; column < CELL_WIDTH; column++) {
            if (isVerticalLine(shape, column)) {
                return '|';
            }
        }
        int best = 0;
        int bestError = Integer.MAX_VALUE;
        for (int i = 0; i < GLYPHS.length; i++) {
            // Sum of squared differences, without the part which is the same for all glyphs
            int common = 0;
            for (int bits = shape; bits != 0; bits &= bits - 1) {
                common += GLYPHS[i][Integer.numberOfTrailingZeros(bits)];
            }
            int error = GLYPH_SQUARES[i] - 2 * FULL * common;
            if (error < bestError) {
                bestError = error;
                best = i;
            }
        }
        return (best == 0 && Integer.bitCount(shape) >= DOT_PIXELS) ? '.' : (char) (FIRST_GLYPH + best);
    }

    /**
     * Tells whether the shape is a horizontal line and a vertical one, which can also end at the horizontal one.
     */
    private static boolean isCrossing(int shape, int horizontalLine) {
        if ((shape & horizontalLine) != horizontalLine) {
            return false;
        }
        int above = Integer.lowestOneBit(horizontalLine) - 1;
        int below = ~(above | horizontalLine);
        for (int column = 0; column < CELL_WIDTH; column++) {
            int line = FIRST_COLUMN << column;
            int thickLine = (column < CELL_WIDTH - 1) ? line | line << 1 : line;
            for (int vertical : new int[]{line, thickLine}) {
                int rest = shape & ~horizontalLine;
                if (rest == (vertical & ~horizontalLine) || rest == (vertical & above) || rest == (vertical & below)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isVerticalLine(int shape, int column) {
        int line = FIRST_COLUMN << column;
        return shape == line || column < CELL_WIDTH - 1 && shape == (line | line << 1);
    }

    private static int distance(int a, int b) {
        int red = ((a >> 16) & 0xFF) - ((b >> 16) & 0xFF);
        int green = ((a >> 8) & 0xFF) - ((b >> 8) & 0xFF);
        int blue = (a & 0xFF) - (b & 0xFF);
        return red * red + green * green + blue * blue;
    }

    private static int[][] loadGlyphs() {
        return readLines("glyphs.txt").stream()
                .map(line -> line.substring(2).chars().map(part -> Character.digit(part, 16)).toArray())
                .toArray(int[][]::new);
    }

    private static Map<Long, Character> loadLetters() {
        return readLines("letters.txt").stream().collect(Collectors.toMap(
                line -> Long.parseUnsignedLong(line.substring(2), 16), line -> line.charAt(0), (first, second) -> first
        ));
    }

    /**
     * Reads lines with a character, a space and hexadecimal digits. Other lines are comments.
     */
    private static List<String> readLines(String resource) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                Objects.requireNonNull(AsciiArt.class.getResourceAsStream(resource)), StandardCharsets.US_ASCII
        ))) {
            return reader.lines().filter(line -> !line.startsWith("# ") || line.matches("# [0-9A-F]+"))
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
