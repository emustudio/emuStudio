/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import com.formdev.flatlaf.FlatLaf;

import java.awt.Color;

public enum SchemaPalette {
    LIGHT(0xffffff, 0xffffff, 0x909090, 0x000000, 0x333333, 0x0000ff, 0xdddddd, 0xc0c0c0, 0x808080),
    DARK(0x2b2d30, 0x45484c, 0x787e85, 0xe7e9ec, 0xb7bdc5, 0x8cbcff, 0x43484e, 0x8b939c, 0x8cbcff);

    public final Color background;
    public final Color nodeHighlight;
    public final Color nodeBorder;
    public final Color label;
    public final Color connection;
    public final Color selection;
    public final Color grid;
    public final Color connectionHandle;
    public final Color connectionSketch;

    SchemaPalette(int background, int nodeHighlight, int nodeBorder, int label, int connection, int selection,
                  int grid, int connectionHandle, int connectionSketch) {
        this.background = new Color(background);
        this.nodeHighlight = new Color(nodeHighlight);
        this.nodeBorder = new Color(nodeBorder);
        this.label = new Color(label);
        this.connection = new Color(connection);
        this.selection = new Color(selection);
        this.grid = new Color(grid);
        this.connectionHandle = new Color(connectionHandle);
        this.connectionSketch = new Color(connectionSketch);
    }

    public static SchemaPalette current() {
        return FlatLaf.isLafDark() ? DARK : LIGHT;
    }

    public Color nodeFill(Color lightFill) {
        return this == LIGHT ? lightFill
                : new Color(lightFill.getRed() / 4, lightFill.getGreen() / 4, lightFill.getBlue() / 4);
    }
}
