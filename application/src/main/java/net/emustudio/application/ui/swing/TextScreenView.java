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
package net.emustudio.application.ui.swing;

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
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Screen of characters. Only changed rows are painted again.
 */
final class TextScreenView extends SwingView<TextScreenWidget> {
    private static final Logger LOGGER = LoggerFactory.getLogger(TextScreenView.class);
    private static final int BLINK_MILLIS = 530;
    private static final float FONT_SIZE = 15f;
    private static final int PAD = 4;

    private final Screen screen = new Screen();
    private final Timer blink = new Timer(BLINK_MILLIS, e -> blink());
    private final Font[] fonts = new Font[4];
    private TextScreenWidget.Snapshot shown;
    private TextScreenWidget.Snapshot spare;
    private boolean fontLoaded;
    private URL fontUrl;
    private int cellWidth;
    private int cellHeight;
    private int ascent;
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
        if (!fontLoaded || !Objects.equals(newFontUrl, fontUrl)) {
            fontUrl = newFontUrl;
            fontLoaded = true;
            loadFont(newFontUrl);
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
            Dimension size = new Dimension(next.getColumns() * cellWidth + 2 * PAD, next.getRows() * cellHeight + 2 * PAD);
            screen.setPreferredSize(size);
            screen.setMinimumSize(size);
            screen.revalidate();
            screen.repaint();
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
            } catch (IOException | FontFormatException e) {
                LOGGER.warn("Could not load font {} of window \"{}\"", url, widget.getWindow().getTitle(), e);
            }
        }
        if (base == null) {
            base = new Font(Font.MONOSPACED, Font.PLAIN, Math.round(FONT_SIZE));
        }
        fonts[0] = base;
        fonts[1] = base.deriveFont(Font.BOLD);
        fonts[2] = base.deriveFont(Font.ITALIC);
        fonts[3] = base.deriveFont(Font.BOLD | Font.ITALIC);
        FontMetrics metrics = screen.getFontMetrics(base);
        cellWidth = Math.max(1, metrics.charWidth('M'));
        cellHeight = Math.max(1, metrics.getHeight());
        ascent = metrics.getAscent();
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
        screen.repaint(0, PAD + row * cellHeight, screen.getWidth(), cellHeight);
    }

    private void repaintCell(int column, int row) {
        screen.repaint(PAD + column * cellWidth, PAD + row * cellHeight, cellWidth, cellHeight);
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
        int column = Math.max(0, Math.min(s.getColumns() - 1, (point.x - PAD) / cellWidth));
        int row = Math.max(0, Math.min(s.getRows() - 1, (point.y - PAD) / cellHeight));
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
            Graphics2D g2 = (Graphics2D) g;
            Rectangle clip = g2.getClipBounds();
            if (clip == null) {
                clip = new Rectangle(0, 0, getWidth(), getHeight());
            }
            g2.setColor(Color.BLACK);
            g2.fill(clip);
            TextScreenWidget.Snapshot s = shown;
            if (s == null) {
                return;
            }
            Object hints = Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints");
            if (hints instanceof Map) {
                g2.addRenderingHints((Map<?, ?>) hints);
            }
            int firstRow = Math.max(0, (clip.y - PAD) / cellHeight);
            int lastRow = Math.min(s.getRows() - 1, (clip.y + clip.height - PAD) / cellHeight);
            boolean focused = isFocusOwner();
            for (int row = firstRow; row <= lastRow; row++) {
                int y = PAD + row * cellHeight;
                for (int column = 0; column < s.getColumns(); column++) {
                    paintCell(g2, s, column, row, PAD + column * cellWidth, y, focused);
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
            boolean hidden = effects.contains(TextAttributes.Effect.BLINK) && !blinkOn;
            Color color = color(foreground);
            g.setColor(color);
            if (!hidden && c != ' ' && c != 0) {
                int style = (effects.contains(TextAttributes.Effect.BOLD) ? 1 : 0)
                        | (effects.contains(TextAttributes.Effect.ITALIC) ? 2 : 0);
                g.setFont(fonts[style]);
                character[0] = c;
                g.drawChars(character, 0, 1, x, y + ascent);
            }
            if (!hidden && effects.contains(TextAttributes.Effect.UNDERLINE)) {
                g.drawLine(x, y + ascent + 1, x + cellWidth - 1, y + ascent + 1);
            }
            if (!hidden && effects.contains(TextAttributes.Effect.STRIKETHROUGH)) {
                int middle = y + ascent - ascent / 3;
                g.drawLine(x, middle, x + cellWidth - 1, middle);
            }
            if (cursor && !focused) {
                g.setColor(color(attributes.getForeground()));
                g.drawRect(x, y, cellWidth - 1, cellHeight - 1);
            }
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
