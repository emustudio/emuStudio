/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.ScreenBackground;
import net.emustudio.application.ui.TextScreenWidget;
import net.emustudio.emulib.ui.TextAttributes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.font.FontRenderContext;
import java.awt.font.LineMetrics;
import java.awt.geom.AffineTransform;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Screen of characters. Only changed rows are painted again.
 * <p>
 * Positions of cells are in pixels of the content, which is the text with its padding, or the picture around the text. The
 * picture is scaled to the size of the component, together with the text.
 */
final class TextScreenView extends SwingView<TextScreenWidget> {
    private static final Logger LOGGER = LoggerFactory.getLogger(TextScreenView.class);
    private static final int BLINK_MILLIS = 530;
    private static final float FONT_SIZE = 15f;
    private static final int PAD = 4;
    private static final double MIN_ROW_TO_CAPITAL = 1.4; // some fonts have no space between rows
    private static final FontRenderContext EXACT = new FontRenderContext(null, true, true);
    private static final char FIRST_BOX_CHARACTER = '\u2500';
    private static final char LAST_BOX_CHARACTER = '\u259F';

    private final Screen screen = new Screen();
    private final Timer blink = new Timer(BLINK_MILLIS, e -> blink());
    private final Font[] fonts = new Font[4];
    private final Map<Integer, Shape> outlines = new HashMap<>(); // of the font of the plugin
    private boolean outlined; // the plugin has its own font
    private TextScreenWidget.Snapshot shown;
    private TextScreenWidget.Snapshot spare;
    private boolean fontLoaded;
    private URL fontUrl;
    private ScreenBackground background;
    private ImageIcon picture; // null if there is only the text
    private int left = PAD;
    private int top = PAD;
    private int cellWidth;
    private int cellHeight;
    private int fontHeight;
    private int rowHeight; // without a picture
    private int ascent;
    private float boxHeight; // not rounded, otherwise there are gaps between box characters
    private float boxAscent;
    private boolean blinkOn = true;
    private boolean hasBlink;
    private int selectionStart = -1;
    private int selectionEnd = -1;

    TextScreenView(TextScreenWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        screen.setFocusable(true);
        screen.setOpaque(true);
        screen.setBackground(Color.BLACK);
        Selection selection = new Selection();
        screen.addMouseListener(selection);
        screen.addMouseMotionListener(selection);
        screen.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                repaintCursor();
                widget.userFocusGained();
            }

            @Override
            public void focusLost(FocusEvent e) {
                repaintCursor();
                if (!isDisposed()) {
                    widget.userFocusLost();
                }
            }
        });
    }

    @Override
    JComponent component() {
        return screen;
    }

    @Override
    void update() {
        URL newFontUrl = widget.getFont();
        boolean resized = false;
        boolean fontChanged = !fontLoaded || !Objects.equals(newFontUrl, fontUrl);
        if (fontChanged) {
            fontUrl = newFontUrl;
            fontLoaded = true;
            loadFont(newFontUrl);
            resized = true;
        }
        ScreenBackground newBackground = widget.getBackground();
        boolean backgroundChanged = newBackground != background;
        if (backgroundChanged) {
            background = newBackground;
            loadPicture(newBackground);
            resized = true;
        }
        TextScreenWidget.Snapshot next = widget.snapshot(spare);
        TextScreenWidget.Snapshot old = shown;
        spare = old;
        shown = next;
        hasBlink = hasBlink(next);
        if (!blink.isRunning()) {
            blink.start();
        }
        if (resized || old == null || old.getColumns() != next.getColumns() || old.getRows() != next.getRows()) {
            selectionStart = -1;
            selectionEnd = -1;
            placeText(next.getColumns(), next.getRows());
            screen.revalidate();
            screen.repaint();
            if (old != null && (backgroundChanged || (fontChanged && picture == null))) {
                fitWindow();
            }
            return;
        }
        for (int row = 0; row < next.getRows(); row++) {
            if (!next.sameRow(old, row)) {
                repaintRow(row);
            }
        }
        if (old.getCursorColumn() != next.getCursorColumn() || old.getCursorRow() != next.getCursorRow()
                || old.isCursorVisible() != next.isCursorVisible()) {
            repaintCell(old.getCursorColumn(), old.getCursorRow());
            repaintCursor();
        }
    }

    @Override
    void dispose() {
        super.dispose();
        blink.stop();
        widget.userFocusLost();
    }

    private void loadFont(URL url) {
        Font base = null;
        if (url != null) {
            try (InputStream in = url.openStream()) {
                base = Font.createFont(Font.TRUETYPE_FONT, in).deriveFont(FONT_SIZE);
                base = fillCell(base);
            } catch (IOException | FontFormatException e) {
                LOGGER.warn("Could not load font {} of window \"{}\"", url, widget.getWindow().getTitle(), e);
            }
        }
        outlines.clear();
        outlined = base != null;
        if (base == null) {
            base = new Font(Font.MONOSPACED, Font.PLAIN, Math.round(FONT_SIZE));
        }
        fonts[0] = base;
        fonts[1] = base.deriveFont(Font.BOLD);
        fonts[2] = base.deriveFont(Font.ITALIC);
        fonts[3] = base.deriveFont(Font.BOLD | Font.ITALIC);
        FontMetrics metrics = screen.getFontMetrics(base);
        cellWidth = Math.max(1, metrics.charWidth('M'));
        fontHeight = Math.max(1, metrics.getHeight());
        ascent = metrics.getAscent();
        LineMetrics exact = base.getLineMetrics("M", EXACT);
        boxHeight = outlined ? exact.getHeight() : fontHeight;
        boxAscent = outlined ? exact.getAscent() : ascent;
        double capital = base.createGlyphVector(metrics.getFontRenderContext(), "M").getVisualBounds().getHeight();
        rowHeight = Math.max(fontHeight, (int) Math.round(capital * MIN_ROW_TO_CAPITAL));
    }

    /**
     * Cells have a whole number of pixels, so the font is resized to have characters exactly as wide as the cell.
     */
    private static Font fillCell(Font font) {
        double advance = font.getStringBounds("M", EXACT).getWidth();
        return (advance > 0) ? font.deriveFont((float) (font.getSize2D() * Math.max(1, Math.round(advance)) / advance)) : font;
    }

    private void loadPicture(ScreenBackground from) {
        if (from == null) {
            picture = null;
            return;
        }
        picture = SwingIcons.load(from.image);
        if (picture.getIconWidth() < 1 || picture.getIconHeight() < 1) {
            LOGGER.warn("Could not load picture {} of window \"{}\"", from.image, widget.getWindow().getTitle());
            picture = null;
        }
    }

    private void placeText(int columns, int rows) {
        int width = columns * cellWidth;
        if (picture == null) {
            cellHeight = rowHeight;
            left = PAD;
            top = PAD;
            Dimension size = new Dimension(width + 2 * PAD, rows * cellHeight + 2 * PAD);
            screen.setPreferredSize(size);
            screen.setMinimumSize(size);
        } else {
            cellHeight = Math.max(fontHeight, background.height / rows);
            left = background.x + (background.width - width) / 2;
            top = background.y + (background.height - rows * cellHeight) / 2;
            screen.setPreferredSize(new Dimension(picture.getIconWidth(), picture.getIconHeight()));
            screen.setMinimumSize(new Dimension(picture.getIconWidth() / 2, picture.getIconHeight() / 2));
        }
    }

    private void fitWindow() {
        DockPane pane = DockPane.of(screen);
        SwingWindow window = (pane == null) ? null : pane.getHost();
        if (window != null) {
            window.fit(pane);
        }
    }

    /**
     * @return transformation from the content to the component
     */
    private AffineTransform contentTransform() {
        return (picture == null)
                ? new AffineTransform() : Parts.fit(screen, picture.getIconWidth(), picture.getIconHeight());
    }

    private void blink() {
        blinkOn = !blinkOn;
        if (hasBlink) {
            screen.repaint();
        } else if (screen.isFocusOwner()) {
            repaintCursor();
        }
    }

    private void repaintCursor() {
        if (shown != null) {
            repaintCell(shown.getCursorColumn(), shown.getCursorRow());
        }
    }

    private void repaintRow(int row) {
        repaintCells(0, row, shown.getColumns());
    }

    private void repaintCell(int column, int row) {
        repaintCells(column, row, 1);
    }

    private void repaintCells(int column, int row, int count) {
        Rectangle cells = new Rectangle(left + column * cellWidth, top + row * cellHeight, count * cellWidth, cellHeight);
        screen.repaint(contentTransform().createTransformedShape(cells).getBounds());
    }

    private static boolean hasBlink(TextScreenWidget.Snapshot snapshot) {
        for (int row = 0; row < snapshot.getRows(); row++) {
            for (int column = 0; column < snapshot.getColumns(); column++) {
                if (snapshot.getAttributes(column, row).getEffects().contains(TextAttributes.Effect.BLINK)) {
                    return true;
                }
            }
        }
        return false;
    }

    private int cellAt(Point point) {
        TextScreenWidget.Snapshot s = shown;
        AffineTransform transform = contentTransform();
        double x = (point.x - transform.getTranslateX()) / transform.getScaleX();
        double y = (point.y - transform.getTranslateY()) / transform.getScaleY();
        int column = Math.max(0, Math.min(s.getColumns() - 1, (int) ((x - left) / cellWidth)));
        int row = Math.max(0, Math.min(s.getRows() - 1, (int) ((y - top) / cellHeight)));
        return row * s.getColumns() + column;
    }

    private boolean isSelected(int column, int row) {
        if (selectionStart < 0) {
            return false;
        }
        int cell = row * shown.getColumns() + column;
        return cell >= Math.min(selectionStart, selectionEnd) && cell <= Math.max(selectionStart, selectionEnd);
    }

    private String selectedText() {
        TextScreenWidget.Snapshot s = shown;
        int from = (selectionStart < 0) ? 0 : Math.min(selectionStart, selectionEnd);
        int to = (selectionStart < 0) ? s.getColumns() * s.getRows() - 1 : Math.max(selectionStart, selectionEnd);
        StringBuilder text = new StringBuilder();
        StringBuilder line = new StringBuilder();
        for (int cell = from; cell <= to; cell++) {
            int column = cell % s.getColumns();
            char c = s.getChar(column, cell / s.getColumns());
            line.append(c == 0 ? ' ' : c);
            if (column == s.getColumns() - 1 || cell == to) {
                text.append(line.toString().stripTrailing());
                if (cell != to) {
                    text.append('\n');
                }
                line.setLength(0);
            }
        }
        return text.toString();
    }

    private final class Screen extends JComponent implements SwingDisplay.KeyTarget {
        private final Map<Integer, Color> colors = new HashMap<>();
        private final char[] character = new char[1];

        @Override
        public boolean hasKeyListener() {
            return widget.hasKeyListener();
        }

        @Override
        public boolean keyChanged(net.emustudio.emulib.ui.KeyEvent event) {
            return widget.userKey(event);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.clipRect(0, 0, getWidth(), getHeight());
                g2.setColor(picture == null ? Color.BLACK : UIManager.getColor("Panel.background"));
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.transform(contentTransform());
                if (picture != null) {
                    g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    // Scaled text needs it also if the desktop has no font hints
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    g2.drawImage(picture.getImage(), 0, 0, null);
                }
                if (shown != null) {
                    paintText(g2, shown);
                }
            } finally {
                g2.dispose();
            }
        }

        private void paintText(Graphics2D g2, TextScreenWidget.Snapshot s) {
            Rectangle clip = g2.getClipBounds();
            Object hints = Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints");
            if (hints instanceof Map) {
                g2.addRenderingHints((Map<?, ?>) hints);
            }
            int firstRow = Math.max(0, (clip.y - top) / cellHeight);
            int lastRow = Math.min(s.getRows() - 1, (clip.y + clip.height - top) / cellHeight);
            boolean focused = isFocusOwner();
            for (int row = firstRow; row <= lastRow; row++) {
                int y = top + row * cellHeight;
                for (int column = 0; column < s.getColumns(); column++) {
                    paintCell(g2, s, column, row, left + column * cellWidth, y, focused);
                }
            }
        }

        private void paintCell(Graphics2D g, TextScreenWidget.Snapshot s, int column, int row, int x, int y,
                               boolean focused) {
            TextAttributes attributes = s.getAttributes(column, row);
            Set<TextAttributes.Effect> effects = attributes.getEffects();
            int foreground = attributes.getForeground();
            int background = attributes.getBackground();
            if (effects.contains(TextAttributes.Effect.INVERSE) != isSelected(column, row)) {
                int swap = foreground;
                foreground = background;
                background = swap;
            }
            boolean cursor = s.isCursorVisible() && column == s.getCursorColumn() && row == s.getCursorRow();
            if (cursor && focused && blinkOn) {
                int swap = foreground;
                foreground = background;
                background = swap;
            }
            if (effects.contains(TextAttributes.Effect.DIM)) {
                foreground = blend(foreground, background);
            }
            g.setColor(color(background));
            g.fillRect(x, y, cellWidth, cellHeight);

            char c = s.getChar(column, row);
            int baseline = y + (cellHeight - fontHeight) / 2 + ascent;
            boolean hidden = effects.contains(TextAttributes.Effect.BLINK) && !blinkOn;
            Color color = color(foreground);
            g.setColor(color);
            if (!hidden && c != ' ' && c != 0) {
                int style = (effects.contains(TextAttributes.Effect.BOLD) ? 1 : 0)
                        | (effects.contains(TextAttributes.Effect.ITALIC) ? 2 : 0);
                if (cellHeight > fontHeight && c >= FIRST_BOX_CHARACTER && c <= LAST_BOX_CHARACTER) {
                    paintBoxCharacter(g, c, style, x, y);
                } else {
                    paintCharacter(g, c, style, x, baseline);
                }
            }
            if (!hidden && effects.contains(TextAttributes.Effect.UNDERLINE)) {
                g.drawLine(x, baseline + 1, x + cellWidth - 1, baseline + 1);
            }
            if (!hidden && effects.contains(TextAttributes.Effect.STRIKETHROUGH)) {
                int middle = baseline - ascent / 3;
                g.drawLine(x, middle, x + cellWidth - 1, middle);
            }
            if (cursor && !focused) {
                g.setColor(color(attributes.getForeground()));
                g.drawRect(x, y, cellWidth - 1, cellHeight - 1);
            }
        }

        /**
         * Hinting moves thin strokes of fonts which imitate a dot matrix, and some of them almost disappear. Fonts of
         * plugins are therefore drawn from their outlines.
         */
        private void paintCharacter(Graphics2D g, char c, int style, int x, int baseline) {
            if (!outlined) {
                character[0] = c;
                g.setFont(fonts[style]);
                g.drawChars(character, 0, 1, x, baseline);
                return;
            }
            Shape outline = outlines.computeIfAbsent((style << 16) | c,
                    k -> fonts[style].createGlyphVector(EXACT, String.valueOf(c)).getOutline());
            Object antialiasing = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.translate(x, baseline);
            g.fill(outline);
            // Partially covered pixels are too dark on a dark screen; this brightens them, but strokes are not wider
            g.fill(outline);
            g.translate(-x, -baseline);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, antialiasing);
        }

        /**
         * Lines and blocks fill the whole cell, so they are connected also between spread rows.
         */
        private void paintBoxCharacter(Graphics2D g, char c, int style, int x, int y) {
            AffineTransform original = g.getTransform();
            g.translate(x, y);
            g.scale(1, (double) cellHeight / boxHeight);
            g.translate(0, (double) boxAscent);
            paintCharacter(g, c, style, 0, 0);
            g.setTransform(original);
        }

        private Color color(int rgb) {
            return colors.computeIfAbsent(rgb, Color::new);
        }

        private int blend(int foreground, int background) {
            int r = (((foreground >> 16) & 0xFF) + ((background >> 16) & 0xFF)) / 2;
            int g = (((foreground >> 8) & 0xFF) + ((background >> 8) & 0xFF)) / 2;
            int b = ((foreground & 0xFF) + (background & 0xFF)) / 2;
            return (r << 16) | (g << 8) | b;
        }
    }

    private final class Selection extends MouseAdapter {
        private boolean dragging;

        @Override
        public void mousePressed(MouseEvent e) {
            screen.requestFocusInWindow();
            if (e.isPopupTrigger()) {
                popup(e);
            } else if (SwingUtilities.isLeftMouseButton(e) && shown != null) {
                dragging = true;
                if (selectionStart >= 0) {
                    selectionStart = -1;
                    selectionEnd = -1;
                    screen.repaint();
                }
                selectionEnd = cellAt(e.getPoint());
            }
        }

        @Override
        public void mouseDragged(MouseEvent e) {
            if (dragging && shown != null) {
                int cell = cellAt(e.getPoint());
                if (selectionStart < 0) {
                    selectionStart = selectionEnd;
                }
                if (cell != selectionEnd) {
                    selectionEnd = cell;
                    screen.repaint();
                }
            }
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            dragging = false;
            if (e.isPopupTrigger()) {
                popup(e);
            }
        }

        private void popup(MouseEvent e) {
            if (shown == null) {
                return;
            }
            JPopupMenu menu = new JPopupMenu();
            JMenuItem copy = menu.add("Copy");
            copy.setEnabled(selectionStart >= 0);
            copy.addActionListener(a -> copy());
            menu.add("Copy all").addActionListener(a -> {
                selectionStart = -1;
                selectionEnd = -1;
                screen.repaint();
                copy();
            });
            menu.show(screen, e.getX(), e.getY());
        }

        private void copy() {
            try {
                StringSelection text = new StringSelection(selectedText());
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(text, text);
            } catch (IllegalStateException | HeadlessException e) {
                LOGGER.warn("Could not copy text of window \"{}\"", widget.getWindow().getTitle(), e);
            }
        }
    }
}
