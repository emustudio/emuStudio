/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.gui2.TextGUI;
import com.googlecode.lanterna.gui2.TextGUIGraphics;
import net.emustudio.application.ui.PixelScreenWidget;
import net.emustudio.emulib.ui.KeyEvent;

import java.util.Arrays;

/**
 * Picture of a pixel screen, drawn by characters as {@link AsciiArt}. It uses all space it gets.
 */
class PixelScreenView extends ScreenView<PixelScreenWidget> {
    private static final TerminalSize SMALLEST = new TerminalSize(16, 6);
    // Usual size of the frame of the window, a toolbar and the hint
    private static final int OTHER_COLUMNS = 4;
    private static final int OTHER_ROWS = 5;

    private final AsciiArt art = new AsciiArt();
    private int[] pixels = new int[0];
    private int[] newPixels = new int[0];
    private int width;
    private int height;
    private int newWidth;
    private int newHeight;
    private long frame = -1;
    private boolean converted;

    PixelScreenView(PixelScreenWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
    }

    @Override
    boolean keyChanged(KeyEvent event) {
        return widget.hasKeyListener() && widget.userKey(event);
    }

    @Override
    boolean hasKeyListener() {
        return widget.hasKeyListener();
    }

    @Override
    void focusChanged(boolean focused) {
        if (focused) {
            widget.userFocusGained();
        } else {
            widget.userFocusLost();
        }
    }

    @Override
    void update() {
        long current = widget.read(frame, (width, height) -> {
            newWidth = width;
            newHeight = height;
            if (newPixels.length != width * height) {
                newPixels = new int[width * height];
            }
            return newPixels;
        });
        if (current == frame) {
            return;
        }
        frame = current;
        if (newWidth == width && newHeight == height && Arrays.equals(newPixels, pixels)) {
            return;
        }
        int[] old = pixels;
        pixels = newPixels;
        newPixels = old;
        width = newWidth;
        height = newHeight;
        converted = false;
        redraw();
    }

    @Override
    TerminalSize preferredSize() {
        TextGUI gui = component().getTextGUI();
        if (gui == null || gui.getScreen() == null) {
            return SMALLEST;
        }
        TerminalSize terminal = gui.getScreen().getTerminalSize();
        return fit(new TerminalSize(
                Math.max(SMALLEST.getColumns(), terminal.getColumns() - OTHER_COLUMNS),
                Math.max(SMALLEST.getRows(), terminal.getRows() - OTHER_ROWS)
        ));
    }

    @Override
    TerminalPosition cursor(TerminalSize size) {
        return null;
    }

    @Override
    void drawScreen(TextGUIGraphics graphics) {
        graphics.setForegroundColor(color(0));
        graphics.setBackgroundColor(color(0));
        graphics.fill(' ');
        TerminalSize available = graphics.getSize();
        if (width == 0 || available.getColumns() == 0 || available.getRows() == 0) {
            return;
        }
        TerminalSize size = fit(available);
        if (!converted || art.getColumns() != size.getColumns() || art.getRows() != size.getRows()) {
            art.draw(pixels, width, height, size.getColumns(), size.getRows());
            converted = true;
        }
        int left = (available.getColumns() - size.getColumns()) / 2;
        int top = (available.getRows() - size.getRows()) / 2;
        for (int row = 0; row < size.getRows(); row++) {
            for (int column = 0; column < size.getColumns(); column++) {
                graphics.setForegroundColor(color(art.getForeground(column, row)));
                graphics.setBackgroundColor(color(art.getBackground(column, row)));
                graphics.setCharacter(left + column, top + row, art.getChar(column, row));
            }
        }
    }

    /**
     * Returns the largest size with the ratio of sides of the picture.
     */
    private TerminalSize fit(TerminalSize available) {
        long columnsOfHeight = (long) AsciiArt.CELL_HEIGHT * widget.getWidth();
        long rowsOfWidth = (long) AsciiArt.CELL_WIDTH * widget.getHeight();
        int columns = (int) Math.min(available.getColumns(), available.getRows() * columnsOfHeight / rowsOfWidth);
        int rows = (int) Math.min(available.getRows(), available.getColumns() * rowsOfWidth / columnsOfHeight);
        return new TerminalSize(Math.max(1, columns), Math.max(1, rows));
    }
}
