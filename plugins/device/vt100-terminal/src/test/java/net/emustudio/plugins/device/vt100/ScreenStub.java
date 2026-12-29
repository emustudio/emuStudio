/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TextAttributes;
import net.emustudio.emulib.ui.TextScreen;

import java.net.URL;
import java.util.Arrays;
import java.util.function.Consumer;

/**
 * Screen which remembers what was written.
 */
public class ScreenStub implements TextScreen {
    final char[][] characters;
    final TextAttributes[][] attributes;
    int cursorColumn;
    int cursorRow;
    KeyListener keyListener;

    public ScreenStub(int columns, int rows) {
        characters = new char[rows][columns];
        this.attributes = new TextAttributes[rows][columns];
        clear(TextAttributes.DEFAULT);
    }

    String line(int row) {
        return new String(characters[row]).stripTrailing();
    }

    @Override
    public void put(int column, int row, char character, TextAttributes attributes) {
        characters[row][column] = character;
        this.attributes[row][column] = attributes;
    }

    @Override
    public void put(int column, int row, String text, TextAttributes attributes) {
        for (int i = 0; i < text.length(); i++) {
            put(column + i, row, text.charAt(i), attributes);
        }
    }

    @Override
    public void clear(TextAttributes attributes) {
        for (int r = 0; r < characters.length; r++) {
            blank(r, attributes);
        }
    }

    @Override
    public void scroll(int firstRow, int lastRow, int rows, TextAttributes attributes) {
        int step = (rows > 0) ? 1 : -1;
        for (int r = (rows > 0) ? firstRow : lastRow; r >= firstRow && r <= lastRow; r += step) {
            int source = r + rows;
            if (source >= firstRow && source <= lastRow) {
                characters[r] = characters[source].clone();
                this.attributes[r] = this.attributes[source].clone();
            } else {
                blank(r, attributes);
            }
        }
    }

    private void blank(int row, TextAttributes attributes) {
        Arrays.fill(characters[row], ' ');
        Arrays.fill(this.attributes[row], attributes);
    }

    @Override
    public void cursor(int column, int row) {
        cursorColumn = column;
        cursorRow = row;
    }

    @Override
    public void cursorVisible(boolean visible) {
    }

    @Override
    public void resize(int columns, int rows) {
    }

    @Override
    public TextScreen font(URL font) {
        return this;
    }

    @Override
    public TextScreen onKey(KeyListener listener) {
        keyListener = listener;
        return this;
    }

    @Override
    public TextScreen onFocus(Consumer<Boolean> listener) {
        return this;
    }

    @Override
    public TextScreen grow() {
        return this;
    }

    @Override
    public TextScreen style(Style... styles) {
        return this;
    }

    @Override
    public TextScreen tooltip(String text) {
        return this;
    }

    @Override
    public TextScreen enabled(boolean enabled) {
        return this;
    }

    @Override
    public TextScreen visible(boolean visible) {
        return this;
    }

    @Override
    public void focus() {
    }
}
