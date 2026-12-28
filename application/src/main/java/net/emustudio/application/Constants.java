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
package net.emustudio.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.awt.font.TextAttribute;
import java.io.InputStream;
import java.util.Map;
import java.util.Objects;

public class Constants {
    private static final Logger LOGGER = LoggerFactory.getLogger(Constants.class);

    public static final int FONT_DEFAULT_SIZE = 12;
    public static final Font FONT_MONOSPACED = new Font(Font.MONOSPACED, Font.PLAIN, FONT_DEFAULT_SIZE);
    public static final Font FONT_COMMON = new Font(Font.DIALOG, Font.PLAIN, FONT_DEFAULT_SIZE);
    public static final Font FONT_TITLE_BORDER = new Font(Font.SANS_SERIF, Font.BOLD, FONT_DEFAULT_SIZE);
    public static final Font FONT_CODE = loadFontResource(
            "/net/emustudio/application/gui/FiraCode-Regular.ttf", 13);

    // "Label.disabledForeground" is white in some looks and feels
    public static final Color HINT_COLOR = new Color(0x666666);
    public static final Color ERROR_COLOR = new Color(0xb00020);

    public static final Color DEBUGTABLE_COLOR_ROW_EVEN = new Color(241, 245, 250);
    public static final Color DEBUGTABLE_COLOR_ROW_ODD = Color.WHITE;
    public static final Color DEBUGTABLE_COLOR_TABLE_GRID = new Color(0xd9d9d9);
    public static final Color DEBUGTABLE_COLOR_CURRENT_INSTRUCTION = Color.RED;

    public static final Color TOKEN_COMMENT = new Color(0, 128, 0);
    public static final Color TOKEN_RESERVED = Color.BLACK;
    public static final Color TOKEN_IDENTIFIER = Color.BLACK;
    public static final Color TOKEN_LITERAL = new Color(0, 0, 128);
    public static final Color TOKEN_LABEL = new Color(0, 128, 128);
    public static final Color TOKEN_REGISTER = new Color(128, 0, 0);
    public static final Color TOKEN_PREPROCESSOR = new Color(80, 80, 80);
    public static final Color TOKEN_SEPARATOR = Color.BLACK;
    public static final Color TOKEN_OPERATOR = new Color(0, 0, 128);
    public static final Color TOKEN_ERROR = Color.RED;

    private static Font loadFontResource(String path, int size) {
        try (InputStream in = Constants.class.getResourceAsStream(path)) {
            Font font = Font
                    .createFont(Font.TRUETYPE_FONT, Objects.requireNonNull(in))
                    .deriveFont(Font.PLAIN, size)
                    .deriveFont(Map.of(TextAttribute.KERNING, TextAttribute.KERNING_ON));
            GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(font);
            return font;
        } catch (Exception e) {
            LOGGER.warn("Could not load font {}", path, e);
            return new Font(Font.MONOSPACED, Font.PLAIN, size);
        }
    }
}
