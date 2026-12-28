/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application;

import com.formdev.flatlaf.FlatLaf;

import java.awt.*;

/**
 * Colors with a meaning, for the light and the dark theme. Read them when painting, because the theme can change.
 */
public enum Palette {
    LIGHT(0x666666, 0xb00020, 0x9a5b00, 0x0b57d0, 0xfff2b3, 0xffd0d5, 0x009933, 0x2e9e44, 0x4a4a4a),
    DARK(0xadb2b8, 0xff8a80, 0xe5b567, 0x8cbcff, 0x4f4416, 0x623944, 0x4cc466, 0x4cc466, 0x25272a);

    public final Color hint;
    public final Color error;
    public final Color warning;
    public final Color highlight;
    public final Color highlightBackground;
    public final Color currentInstruction;
    public final Color runState;
    public final Color lampOn;
    public final Color lampOff;

    Palette(int hint, int error, int warning, int highlight, int highlightBackground, int currentInstruction,
            int runState, int lampOn, int lampOff) {
        this.hint = new Color(hint);
        this.error = new Color(error);
        this.warning = new Color(warning);
        this.highlight = new Color(highlight);
        this.highlightBackground = new Color(highlightBackground);
        this.currentInstruction = new Color(currentInstruction);
        this.runState = new Color(runState);
        this.lampOn = new Color(lampOn);
        this.lampOff = new Color(lampOff);
    }

    public static Palette current() {
        return FlatLaf.isLafDark() ? DARK : LIGHT;
    }
}
