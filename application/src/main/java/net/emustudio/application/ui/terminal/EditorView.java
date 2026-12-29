/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TerminalTextUtils;
import com.googlecode.lanterna.TextCharacter;
import com.googlecode.lanterna.TextColor;
import com.googlecode.lanterna.graphics.ThemeStyle;
import com.googlecode.lanterna.gui2.AbstractInteractableComponent;
import com.googlecode.lanterna.gui2.Component;
import com.googlecode.lanterna.gui2.InteractableRenderer;
import com.googlecode.lanterna.gui2.TextBox;
import com.googlecode.lanterna.gui2.TextGUIGraphics;
import com.googlecode.lanterna.input.KeyStroke;
import net.emustudio.application.ui.EditorText;
import net.emustudio.application.ui.EditorText.Position;
import net.emustudio.application.ui.EditorWidget;

/**
 * Editor of a source code. Tab writes a tab, so the focus leaves the editor with Shift+Tab or Escape.
 * <p>
 * Lanterna has its own multi-line text box, but it drops tabs and cannot select a text.
 */
class EditorView extends TerminalView<EditorWidget> {
    private static final int TAB_SIZE = 4;
    private static final char UNPRINTABLE = '?';
    private static final TerminalSize PREFERRED_SIZE = new TerminalSize(40, 8);

    private final EditorText text;
    private final Editor editor = new Editor();

    EditorView(EditorWidget widget, TerminalScheduler scheduler) {
        super(widget, scheduler);
        this.text = widget.getText();
    }

    @Override
    Component component() {
        return editor;
    }

    @Override
    boolean fillsWidth() {
        return true;
    }

    @Override
    boolean fillsHeight() {
        return true;
    }

    @Override
    void update() {
        editor.invalidate();
    }

    @Override
    boolean usesKey(KeyStroke key) {
        if (key.isAltDown()) {
            return false;
        }
        switch (key.getKeyType()) {
            case Character:
                return !key.isCtrlDown() || isSelectAll(key);
            case Enter:
            case Backspace:
            case Delete:
            case Tab:
            case ArrowLeft:
            case ArrowRight:
            case ArrowUp:
            case ArrowDown:
            case Home:
            case End:
            case PageUp:
            case PageDown:
                return true;
            default:
                return false;
        }
    }

    private static boolean isSelectAll(KeyStroke key) {
        return key.isCtrlDown() && Character.toLowerCase(key.getCharacter()) == 'a';
    }

    /**
     * @return number of terminal columns before a position in the line
     */
    private static int terminalColumn(String line, int column) {
        int result = 0;
        for (int i = 0; i < column; i += Character.charCount(line.codePointAt(i))) {
            result += width(line.codePointAt(i), result);
        }
        return result;
    }

    /**
     * @return position in the line which is the nearest one to the terminal column from the left
     */
    private static int textColumn(String line, int terminalColumn) {
        int shown = 0;
        int i = 0;
        while (i < line.length()) {
            int c = line.codePointAt(i);
            shown += width(c, shown);
            if (shown > terminalColumn) {
                break;
            }
            i += Character.charCount(c);
        }
        return i;
    }

    private static int width(int c, int terminalColumn) {
        if (c == '\t') {
            return TAB_SIZE - terminalColumn % TAB_SIZE;
        }
        return (Character.isBmpCodePoint(c) && TerminalTextUtils.isCharDoubleWidth((char) c)) ? 2 : 1;
    }

    private static char printable(int c) {
        if (c == '\t') {
            return ' ';
        }
        if (!Character.isBmpCodePoint(c)) {
            return UNPRINTABLE;
        }
        switch (Character.getType(c)) {
            case Character.CONTROL:
            case Character.SURROGATE:
            case Character.FORMAT:
            case Character.NON_SPACING_MARK:
            case Character.ENCLOSING_MARK:
                return UNPRINTABLE; // it would not take exactly one place in the terminal
            default:
                return (char) c;
        }
    }

    private final class Editor extends AbstractInteractableComponent<Editor> {
        private int firstLine;
        private int firstColumn; // in terminal columns
        private int wantedColumn = -1; // terminal column kept while the caret moves up and down; -1 for the current one

        @Override
        protected Result handleKeyStroke(KeyStroke key) {
            if (!usesKey(key)) {
                switch (key.getKeyType()) {
                    case Escape:
                        return Result.MOVE_FOCUS_NEXT;
                    case ReverseTab:
                        return Result.MOVE_FOCUS_PREVIOUS;
                    default:
                        return Result.UNHANDLED;
                }
            }
            boolean select = key.isShiftDown();
            boolean ctrl = key.isCtrlDown();
            Position caret = text.getCaret();
            int wanted = -1;
            switch (key.getKeyType()) {
                case ArrowUp:
                    wanted = moveVertically(-1, select);
                    break;
                case ArrowDown:
                    wanted = moveVertically(1, select);
                    break;
                case PageUp:
                    wanted = moveVertically(-page(), select);
                    break;
                case PageDown:
                    wanted = moveVertically(page(), select);
                    break;
                case ArrowLeft:
                    if (ctrl) {
                        text.moveWordLeft(select);
                    } else {
                        text.moveLeft(select);
                    }
                    break;
                case ArrowRight:
                    if (ctrl) {
                        text.moveWordRight(select);
                    } else {
                        text.moveRight(select);
                    }
                    break;
                case Home:
                    text.moveTo(new Position(ctrl ? 0 : caret.getLine(), 0), select);
                    break;
                case End:
                    text.moveTo(new Position(ctrl ? Integer.MAX_VALUE : caret.getLine(), Integer.MAX_VALUE), select);
                    break;
                case Enter:
                    text.insert("\n");
                    break;
                case Tab:
                    text.insert("\t");
                    break;
                case Backspace:
                    text.backspace();
                    break;
                case Delete:
                    text.delete();
                    break;
                default:
                    if (isSelectAll(key)) {
                        text.selectAll();
                    } else {
                        text.insert(key.getCharacter().toString());
                    }
                    break;
            }
            wantedColumn = wanted;
            return Result.HANDLED;
        }

        private int page() {
            return Math.max(1, getSize().getRows() - 1);
        }

        private int moveVertically(int lines, boolean select) {
            Position caret = text.getCaret();
            int wanted = (wantedColumn < 0)
                    ? terminalColumn(text.getLine(caret.getLine()), caret.getColumn())
                    : wantedColumn;
            int line = Math.max(0, Math.min(caret.getLine() + lines, text.getLineCount() - 1));
            text.moveTo(new Position(line, textColumn(text.getLine(line), wanted)), select);
            return wanted;
        }

        /**
         * Scrolls the text so the caret is visible.
         *
         * @return place of the caret in the component
         */
        private TerminalPosition scrollToCaret() {
            Position caret = text.getCaret();
            int column = terminalColumn(text.getLine(caret.getLine()), caret.getColumn());
            firstLine = scroll(firstLine, caret.getLine(), getSize().getRows());
            firstColumn = scroll(firstColumn, column, getSize().getColumns());
            return new TerminalPosition(column - firstColumn, caret.getLine() - firstLine);
        }

        private int scroll(int first, int shown, int size) {
            return Math.max(0, Math.min(shown, Math.max(first, shown - Math.max(1, size) + 1)));
        }

        @Override
        protected InteractableRenderer<Editor> createDefaultRenderer() {
            return new InteractableRenderer<>() {
                @Override
                public TerminalPosition getCursorLocation(Editor component) {
                    return scrollToCaret();
                }

                @Override
                public TerminalSize getPreferredSize(Editor component) {
                    return PREFERRED_SIZE;
                }

                @Override
                public void drawComponent(TextGUIGraphics graphics, Editor component) {
                    scrollToCaret();
                    ThemeStyle style = component.getTheme().getDefinition(TextBox.class).getNormal();
                    graphics.applyThemeStyle(style);
                    graphics.fill(' ');
                    int rows = Math.min(graphics.getSize().getRows(), text.getLineCount() - firstLine);
                    for (int row = 0; row < rows; row++) {
                        drawLine(graphics, row, style);
                    }
                }
            };
        }

        private void drawLine(TextGUIGraphics graphics, int row, ThemeStyle style) {
            int lineIndex = firstLine + row;
            String line = text.getLine(lineIndex);
            int end = firstColumn + graphics.getSize().getColumns();
            int column = 0;
            for (int i = 0; i < line.length() && column < end; ) {
                int c = line.codePointAt(i);
                int width = width(c, column);
                boolean selected = isSelected(new Position(lineIndex, i));
                boolean whole = column >= firstColumn && column + width <= end;
                if (c != '\t' && whole) {
                    draw(graphics, column, row, printable(c), selected, style);
                } else if (selected) {
                    for (int blank = Math.max(column, firstColumn); blank < Math.min(column + width, end); blank++) {
                        draw(graphics, blank, row, ' ', true, style);
                    }
                }
                column += width;
                i += Character.charCount(c);
            }
            if (column >= firstColumn && column < end && isSelected(new Position(lineIndex, line.length()))) {
                draw(graphics, column, row, ' ', true, style); // the end of the line
            }
        }

        private boolean isSelected(Position position) {
            return text.getSelectionStart().compareTo(position) <= 0 && position.compareTo(text.getSelectionEnd()) < 0;
        }

        private void draw(TextGUIGraphics graphics, int column, int row, char c, boolean selected, ThemeStyle style) {
            TextColor foreground = selected ? style.getBackground() : style.getForeground();
            TextColor background = selected ? style.getForeground() : style.getBackground();
            graphics.setCharacter(column - firstColumn, row, TextCharacter.fromCharacter(c, foreground, background)[0]);
        }
    }
}
