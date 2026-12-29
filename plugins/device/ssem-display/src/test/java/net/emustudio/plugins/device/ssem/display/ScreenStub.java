/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ssem.display;

import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TextAttributes;
import net.emustudio.emulib.ui.TextScreen;

import java.net.URL;
import java.util.function.Consumer;

/**
 * Screen which remembers what was written.
 */
public class ScreenStub implements TextScreen {
    final char[][] characters;
    final TextAttributes[][] attributes;
    int puts;
    boolean cursorVisible = true;

    public ScreenStub(int columns, int rows) {
        characters = new char[rows][columns];
        attributes = new TextAttributes[rows][columns];
    }

    @Override
    public void put(int column, int row, char character, TextAttributes attributes) {
        puts++;
        this.characters[row][column] = character;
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
    }

    @Override
    public void scroll(int firstRow, int lastRow, int rows, TextAttributes attributes) {
    }

    @Override
    public void cursor(int column, int row) {
    }

    @Override
    public void cursorVisible(boolean visible) {
        cursorVisible = visible;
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
