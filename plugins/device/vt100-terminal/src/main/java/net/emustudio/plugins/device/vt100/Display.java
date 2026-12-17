/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import javax.annotation.concurrent.ThreadSafe;
import java.awt.*;
import java.util.Arrays;
import java.util.List;

/**
 * Terminal screen: character and attribute cells, cursor and scrolling region.
 *
 * @see <a href="https://vt100.net/docs/vt220-rm/chapter4.html">VT220 control functions</a>
 */
@ThreadSafe
public final class Display implements Vt100Parser.Actions {
    private final Vt100Parser parser = new Vt100Parser(this);

    private int columns;
    private int rows;
    private char[] characters;
    private int[] attributes;
    private int x;
    private int y;
    private int scrollTop;
    private int scrollBottom;
    private int attribute = VideoAttribute.DEFAULT;
    private int savedX;
    private int savedY;
    private int savedAttribute = VideoAttribute.DEFAULT;
    private volatile long version;

    public static final class Frame {
        public final int columns;
        public final int rows;
        public final Point cursor;
        public final char[] characters;
        public final int[] attributes;

        private Frame(Display display) {
            this.columns = display.columns;
            this.rows = display.rows;
            this.cursor = new Point(display.x, display.y);
            this.characters = display.characters.clone();
            this.attributes = display.attributes.clone();
        }
    }

    public Display(int columns, int rows) {
        allocate(columns, rows);
    }

    synchronized void write(byte data) {
        parser.accept(data & 0xFF);
        version++;
    }

    synchronized void reset() {
        parser.cancel();
        attribute = VideoAttribute.DEFAULT;
        erase(0, characters.length);
        moveTo(0, 0);
        version++;
    }

    public synchronized void setSize(int columns, int rows) {
        if (columns != this.columns || rows != this.rows) {
            allocate(columns, rows);
            version++;
        }
    }

    public synchronized Frame frame() {
        return new Frame(this);
    }

    public long version() {
        return version;
    }

    @Override
    public void execute(int data) {
        switch (data) {
            case 0x05: // ENQ
                "answerback".chars().forEach(this::print);
                break;
            case 0x08: // BS
                moveTo(x - 1, y);
                break;
            case 0x09: // HT
                moveTo(x + 4, y);
                break;
            case 0x0A: // LF
            case 0x0B: // VT
            case 0x0C: // FF
            case 0x85: // NEL
                index();
                x = 0;
                break;
            case 0x0D: // CR
                x = 0;
                break;
            case 0x84: // IND
                index();
                break;
            case 0x88: // HTS
                print('\t');
                break;
            case 0x8D: // RI
                reverseIndex();
                break;
            default:
                break;
        }
    }

    @Override
    public void print(int data) {
        int offset = y * columns + x;
        characters[offset] = (char) data;
        attributes[offset] = attribute;
        if (++x == columns) {
            x = 0;
            index();
        }
    }

    @Override
    public void escDispatch(int data) {
        switch (data) {
            case 'D': // IND
                index();
                break;
            case 'E': // NEL
                index();
                x = 0;
                break;
            case 'M': // RI
                reverseIndex();
                break;
            case '7': // DECSC
                savedX = x;
                savedY = y;
                savedAttribute = attribute;
                break;
            case '8': // DECRC
                moveTo(savedX, savedY);
                attribute = savedAttribute;
                break;
            default:
                break;
        }
    }

    @Override
    public void csiDispatch(int data, List<Integer> params) {
        int count = param(params, 0, 1);
        switch (data) {
            case 'A': // CUU
                moveTo(x, y - count);
                break;
            case 'B': // CUD
                moveTo(x, y + count);
                break;
            case 'C': // CUF
                moveTo(x + count, y);
                break;
            case 'D': // CUB
                moveTo(x - count, y);
                break;
            case 'H': // CUP
            case 'f': // HVP
                moveTo(param(params, 1, 1) - 1, count - 1);
                break;
            case 'J': // ED
                eraseInDisplay(param(params, 0, 0));
                break;
            case 'K': // EL
                eraseInLine(param(params, 0, 0));
                break;
            case 'L': // IL
                scrollDown(y, rows - 1, count);
                x = 0;
                break;
            case 'M': // DL
                scrollUp(y, rows - 1, count);
                x = 0;
                break;
            case '@': // ICH
                insertCharacters(count);
                break;
            case 'P': // DCH
                deleteCharacters(count);
                break;
            case 'X': // ECH
                erase(cursorOffset(), Math.min(cursorOffset() + count, lineEnd()));
                break;
            case 'm': // SGR
                attribute = VideoAttribute.selectGraphicRendition(attribute, params);
                break;
            case 'r': // DECSTBM
                setScrollingRegion(count - 1, param(params, 1, rows) - 1);
                break;
            default:
                break;
        }
    }

    private void allocate(int columns, int rows) {
        this.columns = columns;
        this.rows = rows;
        this.characters = new char[columns * rows];
        this.attributes = new int[columns * rows];
        this.scrollTop = 0;
        this.scrollBottom = rows - 1;
        erase(0, characters.length);
        moveTo(0, 0);
    }

    private void moveTo(int column, int row) {
        x = Math.max(0, Math.min(column, columns - 1));
        y = Math.max(0, Math.min(row, rows - 1));
    }

    private void index() {
        if (y == scrollBottom) {
            scrollUp(scrollTop, scrollBottom, 1);
        } else if (y < rows - 1) {
            y++;
        }
    }

    private void reverseIndex() {
        if (y == scrollTop) {
            scrollDown(scrollTop, scrollBottom, 1);
        } else if (y > 0) {
            y--;
        }
    }

    private void setScrollingRegion(int top, int bottom) {
        top = Math.max(top, 0);
        bottom = Math.min(bottom, rows - 1);
        if (top < bottom) {
            scrollTop = top;
            scrollBottom = bottom;
        }
        moveTo(0, 0);
    }

    private void eraseInDisplay(int mode) {
        if (mode == 0) {
            erase(cursorOffset(), characters.length);
        } else if (mode == 1) {
            erase(0, cursorOffset() + 1);
        } else if (mode == 2) {
            erase(0, characters.length);
        }
    }

    private void eraseInLine(int mode) {
        if (mode == 0) {
            erase(cursorOffset(), lineEnd());
        } else if (mode == 1) {
            erase(lineEnd() - columns, cursorOffset() + 1);
        } else if (mode == 2) {
            erase(lineEnd() - columns, lineEnd());
        }
    }

    private void insertCharacters(int count) {
        int offset = cursorOffset();
        count = Math.min(count, lineEnd() - offset);
        copy(offset, offset + count, lineEnd() - offset - count);
        erase(offset, offset + count);
    }

    private void deleteCharacters(int count) {
        int offset = cursorOffset();
        count = Math.min(count, lineEnd() - offset);
        copy(offset + count, offset, lineEnd() - offset - count);
        erase(lineEnd() - count, lineEnd());
    }

    private void scrollUp(int top, int bottom, int count) {
        int lines = Math.min(count, bottom - top + 1);
        copy((top + lines) * columns, top * columns, (bottom + 1 - top - lines) * columns);
        erase((bottom + 1 - lines) * columns, (bottom + 1) * columns);
    }

    private void scrollDown(int top, int bottom, int count) {
        int lines = Math.min(count, bottom - top + 1);
        copy(top * columns, (top + lines) * columns, (bottom + 1 - top - lines) * columns);
        erase(top * columns, (top + lines) * columns);
    }

    private void copy(int from, int to, int length) {
        System.arraycopy(characters, from, characters, to, length);
        System.arraycopy(attributes, from, attributes, to, length);
    }

    private void erase(int from, int to) {
        Arrays.fill(characters, from, to, ' ');
        Arrays.fill(attributes, from, to, VideoAttribute.DEFAULT);
    }

    private int cursorOffset() {
        return y * columns + x;
    }

    private int lineEnd() {
        return (y + 1) * columns;
    }

    private static int param(List<Integer> params, int index, int defaultValue) {
        int value = index < params.size() ? params.get(index) : 0;
        return value == 0 ? defaultValue : value;
    }
}
