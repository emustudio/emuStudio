/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import com.formdev.flatlaf.FlatLaf;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Paint;

public enum SchemaPalette {
    LIGHT(0xffffff, 0xffffff, 0x909090, 0x000000, 0x000000, 0xffeeee, 0x000000,
            0x5d637c, 0x2158c9, 0xdddddd, 0x2158c9, 0x2158c9),
    DARK(0x2b2d30, 0x363940, 0x787e85, 0xf1f2f5, 0xc6cad5, 0x6246c7, 0xf2eaff,
            0xc0c6d4, 0x8cbcff, 0x43484e, 0x8cbcff, 0x8cbcff);

    private static final Color COMPILER_TINT = new Color(0xeeefff);
    private static final Color MEMORY_TINT = new Color(0xeeeeee);
    private static final Color DEVICE_TINT = new Color(0xe0e0e0);

    public final Color background;
    private final Color nodeFill;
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

    public Paint nodePaint(PLUGIN_TYPE type, int top, int bottom) {
        if (this == DARK) {
            return type == PLUGIN_TYPE.CPU ? cpuFill : nodeFill;
        }
        Color tint;
        switch (type) {
            case COMPILER:
                tint = COMPILER_TINT;
                break;
            case CPU:
                tint = cpuFill;
                break;
            case MEMORY:
                tint = MEMORY_TINT;
                break;
            default:
                tint = DEVICE_TINT;
                break;
        }
        return new GradientPaint(0, top, nodeFill, 0, bottom, tint);
    }

}
