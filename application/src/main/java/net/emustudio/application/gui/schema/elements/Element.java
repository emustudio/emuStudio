/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema.elements;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.gui.components.P;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.gui.schema.SchemaPalette;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;

import java.awt.*;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * An element that represents a plugin in the computer schema.
 */
public abstract class Element {
    final static int MOUSE_TOLERANCE = 5;
    private final static int MIN_WIDTH = 138;
    private final static int MIN_HEIGHT = 54;
    private final static int PADDING = 12;
    private final static int CORNER_DIAMETER = 14;
    private final static Stroke BORDER = new BasicStroke(1);
    private final static Font PLUGIN_NAME_FONT = EmuStudioGui.FONT_TITLE_BORDER.deriveFont(Font.BOLD, 16f);
    private final static Font PLUGIN_ID_FONT = EmuStudioGui.FONT_MONOSPACED.deriveFont(12f);

    private final String pluginId;
    private final PLUGIN_TYPE pluginType;
    private final String pluginName;
    private final Optional<String> schemaLabel;
    private final String pluginFileName;
    private final String pluginIdentifier;
    private final Config pluginSettings;

    protected boolean selected = false;

    /**
     * This variable holds true, if the element size has been measured. The measurement process means the computation of
     * the width and height, and the correction of the X and Y positions within the schema canvas.
     * <p>
     * The measurement is realized manually, by external call of the measure() method.
     */
    private boolean wasMeasured = false;

    private P schemaPoint;

    private int width;
    private int height;
    private int minimumWidth = MIN_WIDTH;
    private int minimumHeight = MIN_HEIGHT;
    private int customWidth;
    private int customHeight;

    private int leftX;
    private int topY;

    private int contentHeight;
    private int nameBaseline;
    private int detailsBaseline;

    public Element(P schemaPoint, String pluginId, PLUGIN_TYPE pluginType, String pluginName,
                   String pluginFileName, Config pluginSettings) {
        this(schemaPoint, pluginId, pluginType, pluginName, pluginFileName, pluginSettings, Optional.empty());
    }

    protected Element(PluginConfig config) {
        this(P.of(config.getSchemaPoint()), config.getPluginId(), config.getPluginType(), config.getPluginName(),
                config.getPluginFile(), config.getPluginSettings(), config.getSchemaLabel());
        customWidth = config.getSchemaWidth();
        customHeight = config.getSchemaHeight();
    }

    private Element(P schemaPoint, String pluginId, PLUGIN_TYPE pluginType, String pluginName,
                    String pluginFileName, Config pluginSettings, Optional<String> schemaLabel) {
        this.pluginId = Objects.requireNonNull(pluginId);
        this.pluginType = Objects.requireNonNull(pluginType);
        this.schemaPoint = Objects.requireNonNull(schemaPoint);
        this.pluginName = Objects.requireNonNull(pluginName);
        this.schemaLabel = schemaLabel;
        this.pluginFileName = Objects.requireNonNull(pluginFileName);
        String fileName = Path.of(pluginFileName).getFileName().toString();
        this.pluginIdentifier = fileName.endsWith(".jar")
                ? fileName.substring(0, fileName.length() - ".jar".length())
                : fileName;
        this.pluginSettings = Objects.requireNonNull(pluginSettings);
    }

    public void draw(Graphics2D g, boolean preview, SchemaPalette palette) {
        if (!wasMeasured) {
            measure(g);
        }
        boolean cpu = pluginType == PLUGIN_TYPE.CPU;
        g.setColor(cpu ? palette.cpuFill : palette.nodeFill);
        g.fillRoundRect(leftX, topY, width, height, CORNER_DIAMETER, CORNER_DIAMETER);
        g.setStroke(BORDER);
        g.setColor(selected && !preview ? palette.selection : cpu ? palette.cpuFill : palette.nodeBorder);
        g.drawRoundRect(leftX, topY, width, height, CORNER_DIAMETER, CORNER_DIAMETER);
        int contentTop = topY + (height - contentHeight) / 2;
        g.setFont(PLUGIN_NAME_FONT);
        g.setColor(cpu ? Color.WHITE : palette.label);
        g.drawString(schemaLabel.orElse(pluginName), leftX + PADDING, contentTop + nameBaseline);
        g.setFont(PLUGIN_ID_FONT);
        g.setColor(cpu ? palette.cpuDetail : palette.detail);
        g.drawString(pluginIdentifier, leftX + PADDING, contentTop + detailsBaseline);
    }

    public void move(P newLocation) {
        if (wasMeasured) {
            int diffX = newLocation.ix() - schemaPoint.ix();
            int diffY = newLocation.iy() - schemaPoint.iy();

            schemaPoint = newLocation;

            // do not break internal state of the element
            leftX += diffX;
            topY += diffY;
        }
    }

    public void setSize(int width, int height) {
        customWidth = Math.max(width, minimumWidth);
        customHeight = Math.max(height, minimumHeight);
        updateBounds();
    }

    /**
     * Perform a measurement of the box, based on given graphics. Before the element can be drawn, it has to be measured
     * out. It means, that the width and height are computed (based on font sizes that depend on the Graphics object).
     *
     * @param g Graphics object
     */
    public void measure(Graphics g) {
        FontMetrics name = g.getFontMetrics(PLUGIN_NAME_FONT);
        FontMetrics details = g.getFontMetrics(PLUGIN_ID_FONT);
        contentHeight = name.getHeight() + details.getHeight();
        nameBaseline = name.getAscent();
        detailsBaseline = name.getHeight() + details.getAscent();
        int contentWidth = Math.max(name.stringWidth(schemaLabel.orElse(pluginName)), details.stringWidth(pluginIdentifier));
        minimumWidth = Math.max(MIN_WIDTH, contentWidth + 2 * PADDING);
        minimumHeight = Math.max(MIN_HEIGHT, contentHeight + PADDING);
        updateBounds();
        wasMeasured = true;
    }

    private void updateBounds() {
        width = Math.max(minimumWidth, customWidth);
        height = Math.max(minimumHeight, customHeight);
        leftX = getX() - width / 2;
        topY = getY() - height / 2;
    }

    public int getWidth() {
        return (width == 0) ? MIN_WIDTH : width;
    }

    public int getHeight() {
        return (height == 0) ? MIN_HEIGHT : height;
    }


    public int getX() {
        return schemaPoint.ix();
    }

    public int getY() {
        return schemaPoint.iy();
    }

    public P getSchemaPoint() {
        return schemaPoint;
    }

    private int getBottomY() {
        return topY + getHeight();
    }

    private int getRightX() {
        return leftX + getWidth();
    }

    public boolean isSelected() {
        return selected;
    }

    public void setSelected(boolean selected) {
        this.selected = selected;
    }

    /**
     * Determines whether a selection area crosses or overlays this element. It is assumed that the element is measured
     * already.
     * <p>
     * The following four conditions must be true: 1. selection.Xleft <= element.Xright 2. selection.Xright >=
     * element.Xleft 3. selection.Ytop <= element.Ybottom 4. selection.Ybottom >= element.Ytop
     *
     * @param selectionStart the selection start point
     * @param selectionEnd   the selection end point
     * @return true if the element is crossing
     */
    public boolean crossesArea(Point selectionStart, Point selectionEnd) {
        if (!wasMeasured) {
            return false;
        }
        int xR = getRightX();
        int yB = getBottomY();

        return (selectionStart.x <= xR) && (selectionEnd.x >= leftX)
                && (selectionStart.y <= yB) && (selectionEnd.y >= topY);
    }

    /**
     * Determine if a point crosses north (top) border of this element.
     * <p>
     * Used for resizing. It uses a tolerance.
     *
     * @param borderPoint the point for the testing
     * @return true if mouse is crossing a top border of this element, false otherwise.
     */
    public boolean crossesTopBorder(Point borderPoint) {
        if ((!wasMeasured) || (borderPoint == null)) {
            return false;
        }
        int xR = getRightX();
        int yB = topY + MOUSE_TOLERANCE;
        return ((borderPoint.x >= leftX) && (borderPoint.x <= xR) && (borderPoint.y <= yB) && (borderPoint.y >= topY - MOUSE_TOLERANCE));
    }

    /**
     * Determine if a point crosses south (bottom) border of this element.
     * <p>
     * Used for resizing. It uses a tolerance.
     *
     * @param borderPoint the point for the testing
     * @return true if mouse is crossing a bottom border of this element, false otherwise.
     */
    public boolean crossesBottomBorder(Point borderPoint) {
        if (!wasMeasured || (borderPoint == null)) {
            return false;
        }
        int xR = getRightX();
        int yT = getBottomY() - MOUSE_TOLERANCE;
        int yB = getBottomY() + MOUSE_TOLERANCE;
        return ((borderPoint.x >= leftX) && (borderPoint.x <= xR) && (borderPoint.y <= yB) && (borderPoint.y >= yT));
    }

    /**
     * Determine if a point crosses west (left) border of this element.
     * <p>
     * Used for resizing. It uses a tolerance.
     *
     * @param borderPoint the point for the testing
     * @return true if mouse is crossing a left border of this element; false otherwise.
     */
    public boolean crossesLeftBorder(Point borderPoint) {
        if ((!wasMeasured) || (borderPoint == null)) {
            return false;
        }
        int xR = leftX + MOUSE_TOLERANCE;
        int yB = getBottomY();
        return ((borderPoint.x >= leftX - MOUSE_TOLERANCE) && (borderPoint.x <= xR) && (borderPoint.y <= yB) && (borderPoint.y >= topY));
    }

    /**
     * Determine if a point crosses east (right) border of this element.
     * <p>
     * Used for resizing. It uses a tolerance.
     *
     * @param borderPoint the point for the testing
     * @return true if mouse is crossing a right border of this element; false otherwise.
     */
    public boolean crossesRightBorder(Point borderPoint) {
        if ((!wasMeasured) || (borderPoint == null)) {
            return false;
        }
        int xL = getRightX() - MOUSE_TOLERANCE;
        int xR = getRightX() + MOUSE_TOLERANCE;
        int yB = getBottomY();
        return ((borderPoint.x >= xL) && (borderPoint.x <= xR) && (borderPoint.y <= yB) && (borderPoint.y >= topY));
    }

    public Rectangle getRectangle() {
        return new Rectangle(getX() - getWidth() / 2, getY() - getHeight() / 2, getWidth(), getHeight());
    }

    public String getPluginId() {
        return pluginId;
    }

    public PluginConfig save() {
        PluginConfig config = PluginConfig.create(
                pluginId, pluginType, pluginName, pluginFileName, schemaPoint.toSchemaPoint(), pluginSettings);
        schemaLabel.ifPresent(config::setSchemaLabel);
        if (customWidth > 0 && customHeight > 0) {
            config.setSchemaSize(customWidth, customHeight);
        }
        return config;
    }

    @Override
    public String toString() {
        return pluginName + "[x=" + schemaPoint.x + ", y=" + schemaPoint.y + ", rect=" + getRectangle() + ']';
    }
}
