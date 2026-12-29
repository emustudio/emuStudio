/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.TextAttributes;
import net.emustudio.emulib.ui.TextScreen;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.net.URL;
import java.util.Arrays;
import java.util.Objects;

/**
 * A screen of characters. Characters out of the screen are ignored.
 */
@ThreadSafe
public final class TextScreenWidget extends AbstractWidget<TextScreen> implements TextScreen {
    private volatile KeyListener onKey;

    @GuardedBy("this")
    private int columns;
    @GuardedBy("this")
    private int rows;
    @GuardedBy("this")
    private char[] chars;
    @GuardedBy("this")
    private TextAttributes[] attributes;
    @GuardedBy("this")
    private int cursorColumn;
    @GuardedBy("this")
    private int cursorRow;
    @GuardedBy("this")
    private boolean cursorVisible = true;
    @GuardedBy("this")
    private URL font;
    @GuardedBy("this")
    private Background background;

    TextScreenWidget(AbstractWidget<?> parent, int columns, int rows) {
        super(Objects.requireNonNull(parent));
        allocate(columns, rows);
    }

    @Override
    public void put(int column, int row, char character, TextAttributes attributes) {
        Objects.requireNonNull(attributes);
        synchronized (this) {
            if (column < 0 || column >= columns || row < 0 || row >= rows) {
                return;
            }
            int index = row * columns + column;
            chars[index] = character;
            this.attributes[index] = attributes;
        }
        changed();
    }

    @Override
    public void put(int column, int row, String text, TextAttributes attributes) {
        Objects.requireNonNull(attributes);
        synchronized (this) {
            if (row < 0 || row >= rows) {
                return;
            }
            for (int i = 0; i < text.length(); i++) {
                int c = column + i;
                if (c >= 0 && c < columns) {
                    int index = row * columns + c;
                    chars[index] = text.charAt(i);
                    this.attributes[index] = attributes;
                }
            }
        }
        changed();
    }

    @Override
    public void clear(TextAttributes attributes) {
        Objects.requireNonNull(attributes);
        synchronized (this) {
            fill(0, rows, attributes);
        }
        changed();
    }

    @Override
    public void scroll(int firstRow, int lastRow, int rows, TextAttributes attributes) {
        Objects.requireNonNull(attributes);
        synchronized (this) {
            int first = Math.max(0, firstRow);
            int last = Math.min(this.rows - 1, lastRow);
            if (first > last || rows == 0) {
                return;
            }
            int height = last - first + 1;
            int moved = Math.abs(rows);
            if (moved >= height) {
                fill(first, last + 1, attributes);
            } else if (rows > 0) {
                move(first + moved, first, height - moved);
                fill(last + 1 - moved, last + 1, attributes);
            } else {
                move(first, first + moved, height - moved);
                fill(first, first + moved, attributes);
            }
        }
        changed();
    }

    @Override
    public void cursor(int column, int row) {
        synchronized (this) {
            cursorColumn = column;
            cursorRow = row;
        }
        changed();
    }

    @Override
    public void cursorVisible(boolean visible) {
        synchronized (this) {
            cursorVisible = visible;
        }
        changed();
    }

    @Override
    public void resize(int columns, int rows) {
        synchronized (this) {
            allocate(columns, rows);
        }
        layoutChanged();
    }

    @Override
    public TextScreen font(URL font) {
        synchronized (this) {
            this.font = font;
        }
        layoutChanged();
        return this;
    }

    @Override
    public TextScreen background(URL image, int x, int y, int width, int height) {
        Background newBackground = new Background(image, x, y, width, height);
        synchronized (this) {
            this.background = newBackground;
        }
        layoutChanged();
        return this;
    }

    @Override
    public TextScreen onKey(KeyListener listener) {
        this.onKey = listener;
        return this;
    }

    /**
     * @return font; null for the default one
     */
    public synchronized URL getFont() {
        return font;
    }

    /**
     * @return picture around the text; null if there is none
     */
    public synchronized Background getBackground() {
        return background;
    }

    /**
     * Copies the screen.
     *
     * @param reuse an earlier snapshot, which can be overwritten; can be null
     * @return the current content
     */
    public synchronized Snapshot snapshot(Snapshot reuse) {
        Snapshot snapshot = (reuse != null && reuse.chars.length == chars.length) ? reuse : new Snapshot(chars.length);
        snapshot.columns = columns;
        snapshot.rows = rows;
        System.arraycopy(chars, 0, snapshot.chars, 0, chars.length);
        System.arraycopy(attributes, 0, snapshot.attributes, 0, attributes.length);
        snapshot.cursorColumn = cursorColumn;
        snapshot.cursorRow = cursorRow;
        snapshot.cursorVisible = cursorVisible;
        return snapshot;
    }

    /**
     * Tells whether the plugin listens to keys of the screen.
     *
     * @return true if there is a key listener
     */
    public boolean hasKeyListener() {
        return onKey != null;
    }

    /**
     * Reports a key to the plugin. Called on the UI thread.
     *
     * @param event key event
     * @return true if the plugin used the key
     */
    public boolean userKey(KeyEvent event) {
        KeyListener listener = onKey;
        return listener != null && Callbacks.get(getWindow(), () -> listener.keyChanged(event), false);
    }

    /**
     * Tells the plugin that the screen got the focus. Called on the UI thread.
     */
    public void userFocusGained() {
        KeyListener listener = onKey;
        if (listener != null) {
            Callbacks.run(getWindow(), listener::focusGained);
        }
    }

    /**
     * Tells the plugin that the screen lost the focus or closed, so releases of held keys will not come. Called on the UI
     * thread.
     */
    public void userFocusLost() {
        KeyListener listener = onKey;
        if (listener != null) {
            Callbacks.run(getWindow(), listener::focusLost);
        }
    }

    @GuardedBy("this")
    private void allocate(int columns, int rows) {
        if (columns < 1 || rows < 1) {
            throw new IllegalArgumentException("A text screen needs at least 1 column and 1 row");
        }
        this.columns = columns;
        this.rows = rows;
        this.chars = new char[Math.multiplyExact(columns, rows)];
        this.attributes = new TextAttributes[chars.length];
        fill(0, rows, TextAttributes.DEFAULT);
        cursorColumn = Math.min(cursorColumn, columns - 1);
        cursorRow = Math.min(cursorRow, rows - 1);
    }

    @GuardedBy("this")
    private void fill(int fromRow, int toRow, TextAttributes with) {
        Arrays.fill(chars, fromRow * columns, toRow * columns, ' ');
        Arrays.fill(attributes, fromRow * columns, toRow * columns, with);
    }

    @GuardedBy("this")
    private void move(int fromRow, int toRow, int count) {
        System.arraycopy(chars, fromRow * columns, chars, toRow * columns, count * columns);
        System.arraycopy(attributes, fromRow * columns, attributes, toRow * columns, count * columns);
    }

    /**
     * A picture with an area for the text.
     */
    public static final class Background {
        public final URL image;
        public final int x;
        public final int y;
        public final int width;
        public final int height;

        private Background(URL image, int x, int y, int width, int height) {
            if (width < 1 || height < 1) {
                throw new IllegalArgumentException("The area for the text needs at least 1 pixel");
            }
            this.image = Objects.requireNonNull(image);
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }
    }

    /**
     * Content of the screen at one time.
     */
    public static final class Snapshot {
        private final char[] chars;
        private final TextAttributes[] attributes;
        private int columns;
        private int rows;
        private int cursorColumn;
        private int cursorRow;
        private boolean cursorVisible;

        Snapshot(int size) {
            this.chars = new char[size];
            this.attributes = new TextAttributes[size];
        }

        public int getColumns() {
            return columns;
        }

        public int getRows() {
            return rows;
        }

        public char getChar(int column, int row) {
            return chars[row * columns + column];
        }

        public TextAttributes getAttributes(int column, int row) {
            return attributes[row * columns + column];
        }

        public int getCursorColumn() {
            return cursorColumn;
        }

        public int getCursorRow() {
            return cursorRow;
        }

        public boolean isCursorVisible() {
            return cursorVisible;
        }

        /**
         * Tells whether a row is the same as in another snapshot.
         *
         * @param other other snapshot of the same size
         * @param row   row
         * @return true if characters and attributes are the same
         */
        public boolean sameRow(Snapshot other, int row) {
            int from = row * columns;
            int to = from + columns;
            return Arrays.equals(chars, from, to, other.chars, from, to)
                    && Arrays.equals(attributes, from, to, other.attributes, from, to);
        }
    }
}
