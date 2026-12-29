/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.jcip.annotations.Immutable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text being edited, with a caret, a selection and a history of changes. It knows nothing about drawing.
 * <p>
 * The text keeps its tabs, its line separator and the missing or present end of the last line. If the line separators
 * are mixed, the first one is used for all lines. It is used only in the UI thread.
 */
public final class EditorText {
    private static final Pattern LINE_END = Pattern.compile("\r\n|\n|\r");

    private final Deque<Edit> undo = new ArrayDeque<>();
    private final Deque<Edit> redo = new ArrayDeque<>();
    private List<String> lines = split("");
    private String lineSeparator = System.lineSeparator();
    private Position caret = Position.START;
    private Position anchor = Position.START; // the other end of the selection
    private Edit saved; // the last change in the saved text; null if there was none
    private boolean typing; // whether the next typed character belongs to the last change
    private String clipboard = "";
    private Runnable onChange = () -> {
    };

    /**
     * Place between two characters.
     */
    @Immutable
    public static final class Position implements Comparable<Position> {
        static final Position START = new Position(0, 0);

        private final int line;
        private final int column;

        /**
         * @param line   index of the line, from 0
         * @param column number of chars before the position in the line
         */
        public Position(int line, int column) {
            this.line = line;
            this.column = column;
        }

        public int getLine() {
            return line;
        }

        public int getColumn() {
            return column;
        }

        @Override
        public int compareTo(Position other) {
            return (line != other.line) ? Integer.compare(line, other.line) : Integer.compare(column, other.column);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Position && compareTo((Position) o) == 0;
        }

        @Override
        public int hashCode() {
            return Objects.hash(line, column);
        }

        @Override
        public String toString() {
            return line + ":" + column;
        }
    }

    /**
     * @param onChange called after the text, the caret or the selection changes
     */
    void onChange(Runnable onChange) {
        this.onChange = Objects.requireNonNull(onChange);
    }

    /**
     * Replaces everything by another text, which is not a change made by the user. The history is forgotten.
     *
     * @param text text of a file
     */
    public void load(String text) {
        Matcher lineEnd = LINE_END.matcher(text);
        lineSeparator = lineEnd.find() ? lineEnd.group() : System.lineSeparator();
        lines = split(text);
        undo.clear();
        redo.clear();
        saved = null;
        moveTo(Position.START, false);
    }

    /**
     * @return whole text with the original line separators
     */
    public String getText() {
        return String.join(lineSeparator, lines);
    }

    public int getLineCount() {
        return lines.size();
    }

    public String getLine(int line) {
        return lines.get(line);
    }

    public Position getCaret() {
        return caret;
    }

    /**
     * @return start of the selection, or the caret if nothing is selected
     */
    public Position getSelectionStart() {
        return (anchor.compareTo(caret) < 0) ? anchor : caret;
    }

    /**
     * @return end of the selection, or the caret if nothing is selected
     */
    public Position getSelectionEnd() {
        return (anchor.compareTo(caret) < 0) ? caret : anchor;
    }

    public boolean hasSelection() {
        return !anchor.equals(caret);
    }

    /**
     * @return true if the text differs from the loaded or saved one
     */
    public boolean isDirty() {
        return undo.peek() != saved;
    }

    /**
     * Remembers that the current text is saved.
     */
    public void setSaved() {
        saved = undo.peek();
        typing = false;
        onChange.run();
    }

    /**
     * Moves the caret; a position out of the text is moved to the nearest one.
     *
     * @param position new position
     * @param select   whether the selection is extended to the position; otherwise nothing will be selected
     */
    public void moveTo(Position position, boolean select) {
        int line = Math.max(0, Math.min(position.line, lines.size() - 1));
        int column = Math.max(0, Math.min(position.column, lines.get(line).length()));
        caret = new Position(line, column);
        if (!select) {
            anchor = caret;
        }
        typing = false;
        onChange.run();
    }

    /**
     * Moves the caret by one character. A selection which is not being extended is left at its side.
     */
    public void moveLeft(boolean select) {
        moveTo((hasSelection() && !select) ? getSelectionStart() : before(caret), select);
    }

    /**
     * Moves the caret by one character. A selection which is not being extended is left at its side.
     */
    public void moveRight(boolean select) {
        moveTo((hasSelection() && !select) ? getSelectionEnd() : after(caret), select);
    }

    /**
     * Moves the caret to the previous start of a word.
     */
    public void moveWordLeft(boolean select) {
        int column = caret.column;
        if (column == 0) {
            moveTo(before(caret), select);
            return;
        }
        String line = lines.get(caret.line);
        while (column > 0 && !isWord(line.charAt(column - 1))) {
            column--;
        }
        while (column > 0 && isWord(line.charAt(column - 1))) {
            column--;
        }
        moveTo(new Position(caret.line, column), select);
    }

    /**
     * Moves the caret to the next start of a word.
     */
    public void moveWordRight(boolean select) {
        String line = lines.get(caret.line);
        int column = caret.column;
        if (column == line.length()) {
            moveTo(after(caret), select);
            return;
        }
        while (column < line.length() && isWord(line.charAt(column))) {
            column++;
        }
        while (column < line.length() && !isWord(line.charAt(column))) {
            column++;
        }
        moveTo(new Position(caret.line, column), select);
    }

    public void selectAll() {
        anchor = Position.START;
        moveTo(getEnd(), true);
    }

    /**
     * Writes a text instead of the selection. Characters typed one after another in one line are undone together.
     *
     * @param text text; it can have more lines
     */
    public void insert(String text) {
        boolean continues = typing && !hasSelection();
        Edit edit = edit(getSelectionStart(), getSelectionEnd(), text);
        if (continues) {
            undo.pop();
            Edit previous = undo.pop();
            undo.push(new Edit(previous.start, previous.removed, previous.inserted + edit.inserted));
        }
        typing = edit.inserted.indexOf('\n') < 0;
        onChange.run();
    }

    /**
     * Deletes the selection, or the character before the caret.
     */
    public void backspace() {
        delete(hasSelection() ? getSelectionStart() : before(caret), getSelectionEnd());
    }

    /**
     * Deletes the selection, or the character after the caret.
     */
    public void delete() {
        delete(getSelectionStart(), hasSelection() ? getSelectionEnd() : after(caret));
    }

    /**
     * Copies the selection to a clipboard, which only this editor uses.
     */
    public void copy() {
        if (hasSelection()) {
            clipboard = getText(getSelectionStart(), getSelectionEnd());
        }
    }

    public void cut() {
        if (hasSelection()) {
            copy();
            delete();
        }
    }

    public void paste() {
        if (!clipboard.isEmpty()) {
            typing = false;
            insert(clipboard);
            typing = false;
        }
    }

    public boolean canUndo() {
        return !undo.isEmpty();
    }

    public boolean canRedo() {
        return !redo.isEmpty();
    }

    public void undo() {
        if (canUndo()) {
            Edit edit = undo.pop();
            replace(edit.start, endOf(edit.start, edit.inserted), edit.removed);
            redo.push(edit);
            onChange.run();
        }
    }

    public void redo() {
        if (canRedo()) {
            Edit edit = redo.pop();
            replace(edit.start, endOf(edit.start, edit.removed), edit.inserted);
            undo.push(edit);
            onChange.run();
        }
    }

    /**
     * Selects the next occurrence of a text after the caret, and continues from the beginning after the last one. Case
     * is ignored.
     *
     * @param text searched text, in one line
     * @return false if the text is not found
     */
    public boolean find(String text) {
        if (text.isEmpty()) {
            return false;
        }
        Pattern pattern = searchPattern(text);
        for (int i = 0; i <= lines.size(); i++) {
            int line = (caret.line + i) % lines.size();
            Matcher matcher = pattern.matcher(lines.get(line));
            if (matcher.find((i == 0) ? caret.column : 0)) {
                anchor = new Position(line, matcher.start());
                moveTo(new Position(line, matcher.end()), true);
                return true;
            }
        }
        return false;
    }

    /**
     * Replaces all occurrences of a text, as one change. Case is ignored.
     *
     * @param text        searched text, in one line
     * @param replacement text which replaces it
     * @return number of replaced occurrences
     */
    public int replaceAll(String text, String replacement) {
        if (text.isEmpty()) {
            return 0;
        }
        Matcher matcher = searchPattern(text).matcher(String.join("\n", lines));
        StringBuilder replaced = new StringBuilder();
        int count = 0;
        while (matcher.find()) {
            matcher.appendReplacement(replaced, Matcher.quoteReplacement(replacement));
            count++;
        }
        if (count > 0) {
            matcher.appendTail(replaced);
            Position place = caret;
            edit(Position.START, getEnd(), replaced.toString());
            moveTo(place, false);
        }
        return count;
    }

    private static Pattern searchPattern(String text) {
        return Pattern.compile(Pattern.quote(text), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private void delete(Position start, Position end) {
        if (!start.equals(end)) {
            edit(start, end, "");
            onChange.run();
        }
    }

    private Edit edit(Position start, Position end, String text) {
        Edit edit = new Edit(start, getText(start, end), String.join("\n", split(text)));
        replace(start, end, edit.inserted);
        undo.push(edit);
        redo.clear();
        return edit;
    }

    /**
     * Replaces a text without remembering it. The caret will be after the new text.
     */
    private void replace(Position start, Position end, String text) {
        List<String> inserted = split(text);
        int last = inserted.size() - 1;
        int column = inserted.get(last).length() + ((last == 0) ? start.column : 0);
        inserted.set(last, inserted.get(last) + lines.get(end.line).substring(end.column));
        inserted.set(0, lines.get(start.line).substring(0, start.column) + inserted.get(0));
        lines.subList(start.line, end.line + 1).clear();
        lines.addAll(start.line, inserted);
        caret = new Position(start.line + last, column);
        anchor = caret;
        typing = false;
    }

    /**
     * @return text with lines separated by a line feed
     */
    private String getText(Position start, Position end) {
        if (start.line == end.line) {
            return lines.get(start.line).substring(start.column, end.column);
        }
        StringBuilder text = new StringBuilder(lines.get(start.line).substring(start.column));
        for (int line = start.line + 1; line < end.line; line++) {
            text.append('\n').append(lines.get(line));
        }
        return text.append('\n').append(lines.get(end.line), 0, end.column).toString();
    }

    private static List<String> split(String text) {
        return new ArrayList<>(Arrays.asList(LINE_END.split(text, -1)));
    }

    /**
     * @param text text with lines separated by a line feed
     */
    private static Position endOf(Position start, String text) {
        int lineFeed = text.lastIndexOf('\n');
        if (lineFeed < 0) {
            return new Position(start.line, start.column + text.length());
        }
        int lineFeeds = (int) text.chars().filter(c -> c == '\n').count();
        return new Position(start.line + lineFeeds, text.length() - lineFeed - 1);
    }

    private Position getEnd() {
        int last = lines.size() - 1;
        return new Position(last, lines.get(last).length());
    }

    private Position before(Position position) {
        if (position.column > 0) {
            return new Position(position.line, lines.get(position.line).offsetByCodePoints(position.column, -1));
        }
        return (position.line == 0)
                ? position
                : new Position(position.line - 1, lines.get(position.line - 1).length());
    }

    private Position after(Position position) {
        String line = lines.get(position.line);
        if (position.column < line.length()) {
            return new Position(position.line, line.offsetByCodePoints(position.column, 1));
        }
        return (position.line == lines.size() - 1) ? position : new Position(position.line + 1, 0);
    }

    private static boolean isWord(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    /**
     * Text which was replaced by another one. Lines are separated by a line feed.
     */
    @Immutable
    private static final class Edit {
        final Position start;
        final String removed;
        final String inserted;

        Edit(Position start, String removed, String inserted) {
            this.start = start;
            this.removed = removed;
            this.inserted = inserted;
        }
    }
}
