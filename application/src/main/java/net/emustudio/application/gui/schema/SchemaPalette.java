/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import com.formdev.flatlaf.FlatLaf;
import net.emustudio.emulib.plugin.PluginDescriptor;

import java.awt.*;

/**
 * Colors of the schema for the light and the dark theme. Read them when painting, because the theme can change.
 */
public enum SchemaPalette {
    LIGHT(0xffffff, 0xffffff, 0xffeeee, 0x909090, 0x000000, 0x000000, 0x000000, 0x5d637c, 0x2158c9, 0xdddddd, 0x914e00),
    DARK(0x2b2d30, 0x363940, 0x6246c7, 0x787e85, 0xf1f2f5, 0xc6cad5, 0xf2eaff, 0xc0c6d4, 0x8cbcff, 0x43484e, 0xffc35b);

    private static final Color COMPILER_TINT = new Color(0xeeefff);
    private static final Color MEMORY_TINT = new Color(0xeeeeee);
    private static final Color DEVICE_TINT = new Color(0xe0e0e0);
    private static final int PORT_BACKGROUND_ALPHA = 220;

    public final Color background;
    private final Color nodeBorder;
    public final Color label;
    private final Color detail;
    private final Color cpuDetail;
    public final Color connection;
    public final Color selection;
    public final Color grid;
    public final Color warning;
    public final Color portBackground;
    private final Color nodeFill;
    private final Color cpuFill;

    SchemaPalette(int background, int nodeFill, int cpuFill, int nodeBorder, int label, int detail,
                  int cpuDetail, int connection, int selection, int grid, int warning) {
        this.background = new Color(background);
        this.nodeFill = new Color(nodeFill);
        this.cpuFill = new Color(cpuFill);
        this.nodeBorder = new Color(nodeBorder);
        this.label = new Color(label);
        this.detail = new Color(detail);
        this.cpuDetail = new Color(cpuDetail);
        this.connection = new Color(connection);
        this.selection = new Color(selection);
        this.grid = new Color(grid);
        this.warning = new Color(warning);
        this.portBackground = new Color((PORT_BACKGROUND_ALPHA << 24) | background, true);
    }

    public static SchemaPalette current() {
        return FlatLaf.isLafDark() ? DARK : LIGHT;
    }

    /**
     * @param type   plugin type of the element
     * @param top    y of the top of the element
     * @param bottom y of the bottom of the element
     * @return fill of the element
     */
    public Paint nodePaint(PluginDescriptor.Type type, int top, int bottom) {
        if (this == DARK) {
            return isDarkCpu(type) ? cpuFill : nodeFill;
        }
        return new GradientPaint(0, top, nodeFill, 0, bottom, tint(type));
    }

    /**
     * @param type plugin type of the element
     * @return border of the element
     */
    public Color nodeBorder(PluginDescriptor.Type type) {
        return isDarkCpu(type) ? cpuFill : nodeBorder;
    }

    /**
     * @param type plugin type of the element
     * @return color of the title of the element
     */
    public Color title(PluginDescriptor.Type type) {
        return isDarkCpu(type) ? Color.WHITE : label;
    }

    /**
     * @param type plugin type of the element
     * @return color of the text below the title of the element
     */
    public Color detail(PluginDescriptor.Type type) {
        return (type == PluginDescriptor.Type.CPU) ? cpuDetail : detail;
    }

    private boolean isDarkCpu(PluginDescriptor.Type type) {
        return this == DARK && type == PluginDescriptor.Type.CPU;
    }

    private Color tint(PluginDescriptor.Type type) {
        switch (type) {
            case COMPILER:
                return COMPILER_TINT;
            case CPU:
                return cpuFill;
            case MEMORY:
                return MEMORY_TINT;
            default:
                return DEVICE_TINT;
        }
    }
}
