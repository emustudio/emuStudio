/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.schema;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.WindowOptions;
import net.emustudio.emulib.plugin.PluginDescriptor;

import java.awt.*;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Element used by abstract schema of virtual computer.
 * <p>
 * It is a graphical object representing a plug-in.
 */
public class Element {
    private final static int MOUSE_TOLERANCE = 5;
    private final static int MIN_WIDTH = 138;
    private final static int MAX_TITLE_WIDTH = 132;
    private final static int MIN_HEIGHT = 54;
    private final static int PADDING = 12;
    private final static int CORNER_DIAMETER = 14;
    private final static Stroke BORDER = new BasicStroke(1);
    private final static Font TITLE_FONT = new Font("Liberation Sans", Font.BOLD, 16);
    private final static Font FILE_FONT = GuiUtils.monospaced(Font.PLAIN, 12);
    private final static String JAR = ".jar";

    private final PluginConfig config;
    private final PluginDescriptor.Type pluginType;
    private final String pluginName;
    private final String pluginFileName;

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
    private int minWidth = MIN_WIDTH;
    private int minHeight = MIN_HEIGHT;

    private int leftX;
    private int topY;

    private FontMetrics titleMetrics;
    private FontMetrics fileMetrics;
    private int contentHeight;
    private int singleLineHeight; // minimum height if the title had just one line
    private int titleBaseline;
    private int fileBaseline;

    private String title;
    private boolean available = true;

    /**
     * Creates an element of a new plugin.
     */
    Element(P schemaPoint, PluginDescriptor.Type pluginType, String pluginName, String pluginFileName,
            Config pluginSettings) {
        this(schemaPoint, pluginType, PluginConfig.create(
                UUID.randomUUID().toString(), pluginType, pluginName, pluginFileName, schemaPoint.toSchemaPoint(),
                pluginSettings
        ));
    }

    /**
     * Creates an element of a saved plugin. The configuration is copied, so changes are written only when the schema is
     * saved.
     */
    Element(P schemaPoint, PluginDescriptor.Type pluginType, PluginConfig config) {
        this.config = config.copy();
        this.schemaPoint = Objects.requireNonNull(schemaPoint);
        this.pluginType = Objects.requireNonNull(pluginType);
        this.pluginName = Objects.requireNonNull(config.getPluginName());
        this.pluginFileName = Objects.requireNonNull(config.getPluginFile());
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
        int baseline = contentTop + titleBaseline;
        for (String line : getTitleLines(g.getFontMetrics())) {
            g.drawString(line, leftX + PADDING, baseline);
            baseline += g.getFontMetrics().getHeight();
        }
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

    private List<String> getTitleLines(FontMetrics metrics) {
        int space = getWidth() - 2 * PADDING;
        List<String> lines = new ArrayList<>();
        String line = "";
        for (String word : title.split(" ")) {
            String longer = line.isEmpty() ? word : line + " " + word;
            if (!line.isEmpty() && metrics.stringWidth(longer) > space) {
                lines.add(line);
                line = word;
            } else {
                line = longer;
            }
        }
        lines.add(line);
        return lines;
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

    /**
     * Moves a border. The opposite one stays in place.
     *
     * @param border moved border
     * @param point  new place of the border
     */
    void resize(Border border, Point point) {
        int newWidth = getWidth();
        int newHeight = getHeight();
        switch (border) {
            case TOP:
                newHeight = getBottomY() - point.y;
                break;
            case BOTTOM:
                newHeight = point.y - topY;
                break;
            case LEFT:
                newWidth = getRightX() - point.x;
                break;
            case RIGHT:
                newWidth = point.x - leftX;
                break;
        }
        newWidth = Math.max(minWidth, newWidth);
        newHeight = Math.max(minHeight, newHeight);
        config.setSchemaSize(newWidth, newHeight);

        int left = (border == Border.LEFT) ? getRightX() - newWidth : leftX;
        int top = (border == Border.TOP) ? getBottomY() - newHeight : topY;
        schemaPoint = P.of(left + newWidth / 2, top + newHeight / 2);
        updateBounds();
    }

    /**
     * Moves the bottom border down if the title needs more lines after the width changed. It is assumed that the element
     * is measured already.
     */
    void growToContent() {
        measureContent();
        if (minHeight > getHeight()) {
            config.setSchemaSize(getWidth(), minHeight);
            schemaPoint = P.of(getX(), topY + minHeight / 2);
            updateBounds();
        }
    }

    private void updateBounds() {
        width = Math.max(minWidth, config.getSchemaWidth());
        height = Math.max(minHeight, config.getSchemaHeight());
        leftX = schemaPoint.ix() - width / 2;
        topY = schemaPoint.iy() - height / 2;
    }

    /**
     * Perform a measurement of the box, based on given graphics. Before the element can be drawn, it has to be measured
     * out. It means, that the width and height are computed (based on font sizes that depend on the Graphics object).
     *
     * @param g Graphics object
     */
    void measure(Graphics g) {
        titleMetrics = g.getFontMetrics(TITLE_FONT);
        fileMetrics = g.getFontMetrics(FILE_FONT);

        // a longer title of the plugin is broken into lines, so it does not break the layout of the computer
        int titleWidth = Math.max(
                titleMetrics.stringWidth(available ? pluginName : title),
                Math.min(titleMetrics.stringWidth(title), MAX_TITLE_WIDTH)
        );
        titleWidth = Math.max(titleWidth, Stream.of(title.split(" ")).mapToInt(titleMetrics::stringWidth).max().orElse(0));
        int contentWidth = Math.max(titleWidth, fileMetrics.stringWidth(getIdentifier()));
        minWidth = Math.max(MIN_WIDTH, contentWidth + 2 * PADDING);
        updateBounds(); // lines of the title depend on the width
        measureContent();
        updateBounds();
        wasMeasured = true;
    }

    private void measureContent() {
        int titleHeight = getTitleLines(titleMetrics).size() * titleMetrics.getHeight();
        contentHeight = titleHeight + fileMetrics.getHeight();
        titleBaseline = titleMetrics.getAscent();
        fileBaseline = titleHeight + fileMetrics.getAscent();
        minHeight = Math.max(MIN_HEIGHT, contentHeight + PADDING);
        singleLineHeight = Math.max(MIN_HEIGHT, titleMetrics.getHeight() + fileMetrics.getHeight() + PADDING);
    }

    /**
     * @return by how much the element is higher than its saved size, because its title has more lines
     */
    int getTitleGrowth() {
        return getHeight() - Math.max(singleLineHeight, config.getSchemaHeight());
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
     * Finds the border at a point, with a tolerance.
     *
     * @param point point
     * @return border by which the element can be resized; empty if there is none
     */
    Optional<Border> borderAt(Point point) {
        if (!wasMeasured) {
            return Optional.empty();
        }
        boolean besideX = point.x >= leftX && point.x <= getRightX();
        boolean besideY = point.y >= topY && point.y <= getBottomY();
        if (besideX && isNear(point.y, getBottomY())) {
            return Optional.of(Border.BOTTOM);
        } else if (besideY && isNear(point.x, leftX)) {
            return Optional.of(Border.LEFT);
        } else if (besideY && isNear(point.x, getRightX())) {
            return Optional.of(Border.RIGHT);
        } else if (besideX && isNear(point.y, topY)) {
            return Optional.of(Border.TOP);
        }
        return Optional.empty();
    }

    private static boolean isNear(int position, int border) {
        return Math.abs(position - border) <= MOUSE_TOLERANCE;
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
        return config.getPluginSettings();
    }

    /**
     * @return true if plugins of this type can have a window
     */
    public boolean canHaveWindow() {
        return pluginType == PluginDescriptor.Type.MEMORY || pluginType == PluginDescriptor.Type.DEVICE;
    }

    /**
     * Options of the plugin window. They are a copy, as the settings are.
     *
     * @return window options
     */
    public WindowOptions getWindowOptions() {
        return new WindowOptions(config.getConfig());
    }

    public String getPluginId() {
        return config.getPluginId();
    }

    public PluginConfig save() {
        PluginConfig saved = config.copy();
        saved.setSchemaPoint(schemaPoint.toSchemaPoint());
        return saved;
    }

    @Override
    public String toString() {
        return pluginName + "[x=" + schemaPoint.x + ", y=" + schemaPoint.y + ", rect=" + getRectangle() + ']';
    }

    enum Border {
        TOP(Cursor.N_RESIZE_CURSOR), BOTTOM(Cursor.S_RESIZE_CURSOR),
        LEFT(Cursor.W_RESIZE_CURSOR), RIGHT(Cursor.E_RESIZE_CURSOR);

        private final int cursor;

        Border(int cursor) {
            this.cursor = cursor;
        }

        Cursor getCursor() {
            return Cursor.getPredefinedCursor(cursor);
        }

        boolean isHorizontal() {
            return this == LEFT || this == RIGHT;
        }

        /**
         * @return -1 if the element grows to the left or up, 1 if to the right or down
         */
        int getDirection() {
            return (this == LEFT || this == TOP) ? -1 : 1;
        }
    }
}
