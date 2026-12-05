/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import com.formdev.flatlaf.FlatLaf;

import java.awt.Color;

public enum SchemaPalette {
    LIGHT(0xf4f5fb, 0xffffff, 0xb8bdd5, 0x202338, 0x545b76, 0x4528b2, 0xe8e1ff,
            0x5d637c, 0x2158c9, 0xe0e2ee, 0x2158c9, 0x2158c9),
    DARK(0x2b2d30, 0x363940, 0x787e85, 0xf1f2f5, 0xc6cad5, 0x6246c7, 0xf2eaff,
            0xc0c6d4, 0x8cbcff, 0x43484e, 0x8cbcff, 0x8cbcff);

    public final Color background;
    public final Color nodeFill;
    public final Color nodeBorder;
    public final Color label;
    public final Color detail;
    public final Color cpuFill;
    public final Color cpuDetail;
    public final Color connection;
    public final Color selection;
    public final Color grid;
    public final Color connectionHandle;
    public final Color connectionSketch;

    SchemaPalette(int background, int nodeFill, int nodeBorder, int label, int detail, int cpuFill, int cpuDetail,
                  int connection, int selection, int grid, int connectionHandle, int connectionSketch) {
        this.background = new Color(background);
        this.nodeFill = new Color(nodeFill);
        this.nodeBorder = new Color(nodeBorder);
        this.label = new Color(label);
        this.detail = new Color(detail);
        this.cpuFill = new Color(cpuFill);
        this.cpuDetail = new Color(cpuDetail);
        this.connection = new Color(connection);
        this.selection = new Color(selection);
        this.grid = new Color(grid);
        this.connectionHandle = new Color(connectionHandle);
        this.connectionSketch = new Color(connectionSketch);
    }

    public static SchemaPalette current() {
        return FlatLaf.isLafDark() ? DARK : LIGHT;
    }

}
