/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.ssem.display;

import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TextAttributes;
import net.emustudio.emulib.ui.TextScreen;

import java.net.URL;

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
