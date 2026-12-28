/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.emulib.plugin.PluginDescriptor;

import java.awt.*;
import java.nio.file.Path;
import java.util.Objects;
import java.util.UUID;

/**
 * Element used by abstract schema of virtual computer.
 * <p>
 * It is a graphical object representing a plug-in.
 */
public class Element {
    final static int MOUSE_TOLERANCE = 5;
    private final static int MIN_WIDTH = 138;
    private final static int MAX_TITLE_WIDTH = 132;
    private final static int MIN_HEIGHT = 54;
    private final static int PADDING = 12;
    private final static int CORNER_DIAMETER = 14;
    private final static Stroke BORDER = new BasicStroke(1);
    private final static Font TITLE_FONT = new Font("Liberation Sans", Font.BOLD, 16);
    private final static Font FILE_FONT = GuiUtils.monospaced(Font.PLAIN, 12);
    private final static String JAR = ".jar";

    private final String pluginId;
    private final PluginDescriptor.Type pluginType;
    private final String pluginName;
    private final String pluginFileName;
    private final Config pluginSettings;

    private boolean selected = false;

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

    private int leftX;
    private int topY;

    private int contentHeight;
    private int titleBaseline;
    private int fileBaseline;

    private String title;
    private boolean available = true;

    /**
     * Creates an element of a new plugin.
     */
    Element(P schemaPoint, PluginDescriptor.Type pluginType, String pluginName, String pluginFileName,
            Config pluginSettings) {
        this(schemaPoint, UUID.randomUUID().toString(), pluginType, pluginName, pluginFileName, pluginSettings);
    }

    /**
     * Creates an element of a saved plugin.
     */
    Element(P schemaPoint, PluginDescriptor.Type pluginType, PluginConfig config) {
        this(
                schemaPoint, config.getPluginId(), pluginType, config.getPluginName(), config.getPluginFile(),
                config.getPluginSettings()
        );
    }

    private Element(P schemaPoint, String pluginId, PluginDescriptor.Type pluginType, String pluginName,
                    String pluginFileName, Config pluginSettings) {
        this.pluginId = Objects.requireNonNull(pluginId);
        this.pluginType = Objects.requireNonNull(pluginType);
        this.schemaPoint = Objects.requireNonNull(schemaPoint);
        this.pluginName = Objects.requireNonNull(pluginName);
        this.pluginFileName = Objects.requireNonNull(pluginFileName);
        this.pluginSettings = Config.copy(Objects.requireNonNull(pluginSettings));
        this.title = pluginName;
    }

    /**
     * @param g       graphics
     * @param preview whether to hide the selection
     */
    public void draw(Graphics2D g, boolean preview) {
        if (!wasMeasured) {
            measure(g);
        }
        SchemaPalette palette = SchemaPalette.current();
        g.setPaint(palette.nodePaint(pluginType, topY, getBottomY()));
        g.fillRoundRect(leftX, topY, getWidth(), getHeight(), CORNER_DIAMETER, CORNER_DIAMETER);
        g.setStroke(BORDER);
        g.setColor(selected && !preview ? palette.selection : palette.nodeBorder(pluginType));
        g.drawRoundRect(leftX, topY, getWidth(), getHeight(), CORNER_DIAMETER, CORNER_DIAMETER);

        int contentTop = topY + (getHeight() - contentHeight) / 2;
        g.setFont(TITLE_FONT);
        g.setColor(palette.title(pluginType));
        g.drawString(fitTitle(g.getFontMetrics()), leftX + PADDING, contentTop + titleBaseline);
        g.setFont(FILE_FONT);
        g.setColor(palette.detail(pluginType));
        g.drawString(getIdentifier(), leftX + PADDING, contentTop + fileBaseline);
    }

    /**
     * Sets the title from the descriptor of the plugin.
     *
     * @param title title; null if the plugin cannot be read
     */
    public void setTitle(String title) {
        this.available = title != null;
        this.title = available ? title : "Plugin unavailable";
    }

    /**
     * @return title of the plugin
     */
    public String getTitle() {
        return title;
    }

    private String getIdentifier() {
        String fileName = Path.of(pluginFileName).getFileName().toString();
        return (available && fileName.endsWith(JAR))
                ? fileName.substring(0, fileName.length() - JAR.length()) : fileName;
    }

    private String fitTitle(FontMetrics metrics) {
        int space = getWidth() - 2 * PADDING;
        if (metrics.stringWidth(title) <= space) {
            return title;
        }
        int end = title.length();
        while (end > 0 && metrics.stringWidth(title.substring(0, end) + "\u2026") > space) {
            end = title.offsetByCodePoints(end, -1);
        }
        return title.substring(0, end).stripTrailing() + "\u2026";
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
        wasMeasured = false;
        this.width = Math.max(width, MIN_WIDTH);
        this.height = Math.max(height, MIN_HEIGHT);
    }

    /**
     * Perform a measurement of the box, based on given graphics. Before the element can be drawn, it has to be measured
     * out. It means, that the width and height are computed (based on font sizes that depend on the Graphics object).
     *
     * @param g Graphics object
     */
    public void measure(Graphics g) {
        FontMetrics titleMetrics = g.getFontMetrics(TITLE_FONT);
        FontMetrics fileMetrics = g.getFontMetrics(FILE_FONT);
        contentHeight = titleMetrics.getHeight() + fileMetrics.getHeight();
        titleBaseline = titleMetrics.getAscent();
        fileBaseline = titleMetrics.getHeight() + fileMetrics.getAscent();

        // a longer title of the plugin is cut, so it does not break the layout of the computer
        int titleWidth = Math.max(
                titleMetrics.stringWidth(available ? pluginName : title),
                Math.min(titleMetrics.stringWidth(title), MAX_TITLE_WIDTH)
        );
        int contentWidth = Math.max(titleWidth, fileMetrics.stringWidth(getIdentifier()));
        width = Math.max(MIN_WIDTH, contentWidth + 2 * PADDING);
        height = Math.max(MIN_HEIGHT, contentHeight + PADDING);
        leftX = schemaPoint.ix() - width / 2;
        topY = schemaPoint.iy() - height / 2;
        wasMeasured = true;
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

    public PluginDescriptor.Type getPluginType() {
        return pluginType;
    }

    public String getPluginName() {
        return pluginName;
    }

    public String getPluginFileName() {
        return pluginFileName;
    }

    /**
     * Settings of the plugin. They are a copy, so changes are written only when the schema is saved.
     *
     * @return plugin settings
     */
    public Config getPluginSettings() {
        return pluginSettings;
    }

    public String getPluginId() {
        return pluginId;
    }

    public PluginConfig save() {
        return PluginConfig.create(pluginId, pluginType, pluginName, pluginFileName, schemaPoint.toSchemaPoint(), pluginSettings);
    }

    @Override
    public String toString() {
        return pluginName + "[x=" + schemaPoint.x + ", y=" + schemaPoint.y + ", rect=" + getRectangle() + ']';
    }
}
