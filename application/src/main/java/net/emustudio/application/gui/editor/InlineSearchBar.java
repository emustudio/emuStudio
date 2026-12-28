/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.ui.swing.SwingIcons;
import org.fife.ui.rsyntaxtextarea.TextEditorPane;

import javax.swing.*;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.Position;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;


/**
 * Find and replace in the active editor: in the selected text, or in the whole file if nothing is selected.
 */
public final class InlineSearchBar extends JPanel {
    private static final Object SEARCH_SCOPE = new Object();

    final JTextField find, replace;
    final JToggleButton matchCase, word, regex, preserve;
    private final JLabel count = new JLabel("0 results");
    private final JToggleButton replacementToggle;
    private final List<Component> replacementControls;
    private final Supplier<REditor> active;
    private boolean updatingSelection;
    private REditor replacementCountEditor;

    InlineSearchBar(Supplier<REditor> active) {
        super(new BorderLayout());
        this.active = active;
        count.setFont(count.getFont().deriveFont(count.getFont().getSize2D() * 0.85f));

        find = searchField("Find", "Find text", 18);
        replace = searchField("Replace with", "Replacement text", 14);
        matchCase = toggle("match-case.svg", "Match case");
        word = toggle("whole-word.svg", "Whole word");
        regex = toggle("regex.svg", "Regex");
        preserve = toggle("preserve-case.svg", "Preserve case");
        replacementToggle = toggle("show-replacement.svg", "Show replacement controls");
        replacementToggle.addActionListener(e -> setReplacementVisible(replacementToggle.isSelected()));
        JButton replaceOne = button("replace.svg", "Replace", this::replaceCurrent);
        JButton replaceAll = button("replace-all.svg", "Replace All", this::replaceAll);

        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.setLayout(new GridBagLayout());
        toolbar.getAccessibleContext().setAccessibleName("Find and replace");
        add(toolbar, BorderLayout.CENTER);
        addRow(toolbar, 0, replacementToggle, find, matchCase, word, regex,
                button("move-up.svg", "Previous match", () -> next(false)),
                button("move-down.svg", "Next match", () -> next(true)));
        GridBagConstraints last = constraints(8, 0);
        last.weightx = 0.5; // the text fields do not need the whole width
        last.anchor = GridBagConstraints.LINE_END;
        toolbar.add(button("close.svg", "Close search", this::hideSearch), last);
        GridBagConstraints status = constraints(1, 1);
        status.gridwidth = GridBagConstraints.REMAINDER;
        status.fill = GridBagConstraints.HORIZONTAL;
        toolbar.add(count, status);
        addRow(toolbar, 2, null, replace, preserve, replaceOne, replaceAll);
        replacementControls = List.of(replace, preserve, replaceOne, replaceAll);
        setReplacementVisible(false);
        registerKeyboardAction(e -> hideSearch(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), WHEN_IN_FOCUSED_WINDOW);
        find.addActionListener(e -> run(() -> next(true)));
        replace.addActionListener(e -> run(this::replaceCurrent));
        DocumentListener listener = REditor.onChange(this::refresh);
        find.getDocument().addDocumentListener(listener);
        replace.getDocument().addDocumentListener(listener);
        setVisible(false);
    }

    /**
     * @param first component in the first column; can be null
     * @param field component which takes the free space
     */
    private static void addRow(JToolBar toolbar, int row, Component first, Component field, Component... others) {
        if (first != null) {
            toolbar.add(first, constraints(0, row));
        }
        GridBagConstraints growing = constraints(1, row);
        growing.weightx = 1;
        growing.fill = GridBagConstraints.HORIZONTAL;
        growing.insets.right = 4;
        toolbar.add(field, growing);
        for (int i = 0; i < others.length; i++) {
            toolbar.add(others[i], constraints(i + 2, row));
        }
    }

    private static GridBagConstraints constraints(int column, int row) {
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = column;
        constraints.gridy = row;
        constraints.insets = new Insets(1, column == 1 ? 4 : 0, 1, 0);
        return constraints;
    }

    private static JTextField searchField(String prompt, String accessibleName, int columns) {
        JTextField field = new JTextField(columns);
        field.putClientProperty("JTextField.placeholderText", prompt);
        field.getAccessibleContext().setAccessibleName(accessibleName);
        field.setMinimumSize(new Dimension(80, field.getPreferredSize().height));
        return field;
    }

    private static SearchScope searchScope(REditor editor) {
        TextEditorPane pane = editor.textPane();
        SearchScope scope = (SearchScope) pane.getClientProperty(SEARCH_SCOPE);
        if (scope == null || !scope.tracksSelection(editor)) {
            scope = new SearchScope(editor);
            pane.putClientProperty(SEARCH_SCOPE, scope);
        }
        return scope;
    }

    private static Position position(Document document, int offset) {
        try {
            return document.createPosition(offset);
        } catch (BadLocationException e) {
            throw new IllegalArgumentException("Invalid search scope", e);
        }
    }

    private static boolean selected(TextEditorPane pane, EditorSearch.Match match) {
        return match.start == pane.getSelectionStart() && match.end == pane.getSelectionEnd();
    }

    private JButton button(String icon, String tooltip, Runnable action) {
        JButton button = new JButton();
        button.addActionListener(e -> run(action));
        return setup(button, icon, tooltip);
    }

    private JToggleButton toggle(String icon, String tooltip) {
        JToggleButton toggle = new JToggleButton();
        toggle.addActionListener(e -> refresh());
        return setup(toggle, icon, tooltip);
    }

    private static <T extends AbstractButton> T setup(T button, String icon, String tooltip) {
        button.setIcon(SwingIcons.load(GuiUtils.icon(icon)));
        button.setToolTipText(tooltip);
        button.getAccessibleContext().setAccessibleName(tooltip);
        button.setFocusable(false);
        return button;
    }

    private void run(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            showInvalid(e);
        }
    }

    private void showInvalid(IllegalArgumentException e) {
        count.setText("Invalid search: " + e.getMessage());
    }

    private void setReplacementVisible(boolean visible) {
        replacementToggle.setSelected(visible);
        setup(replacementToggle, visible ? "hide-replacement.svg" : "show-replacement.svg",
                visible ? "Hide replacement controls" : "Show replacement controls");
        for (Component control : replacementControls) control.setVisible(visible);
        revalidate();
        repaint();
    }

    public void showFind() {
        showSearch(false);
    }

    public void showReplace() {
        showSearch(true);
    }

    public void hideSearch() {
        setVisible(false);
        active.get().grabFocus();
    }

    private void showSearch(boolean replacements) {
        setReplacementVisible(replacements);
        String selected = active.get().getSelectedText();
        if (selected != null && !selected.isEmpty()) find.setText(selected);
        setVisible(true);
        find.requestFocusInWindow();
        find.selectAll();
        refresh();
    }

    void observe(REditor editor) {
        editor.addChangeListener(() -> SwingUtilities.invokeLater(this::refreshFromEditor));
        TextEditorPane pane = editor.textPane();
        pane.addCaretListener(e -> {
            if (updatingSelection) return;
            SearchScope scope = (SearchScope) pane.getClientProperty(SEARCH_SCOPE);
            if (scope != null && !scope.tracksSelection(editor)) pane.putClientProperty(SEARCH_SCOPE, null);
            SwingUtilities.invokeLater(this::refreshFromEditor);
        });
    }

    List<EditorSearch.Match> matches() {
        REditor editor = active.get();
        String text = editor.textPane().getText();
        List<SearchRange> ranges = searchScope(editor).ranges;
        if (ranges.isEmpty()) return findMatches(text, 0, text.length());

        List<EditorSearch.Match> matches = new ArrayList<>();
        for (SearchRange range : ranges) {
            int start = range.start();
            int end = range.end.getOffset();
            if (start < end) matches.addAll(findMatches(text, start, end));
        }
        return matches;
    }

    private List<EditorSearch.Match> findMatches(String text, int start, int end) {
        return EditorSearch.find(text, find.getText(), replace.getText(), regex.isSelected(), matchCase.isSelected(),
                word.isSelected(), preserve.isSelected(), start, end);
    }

    private void updateEditor(REditor editor, List<EditorSearch.Match> replacements, Runnable update) {
        SearchScope scope = searchScope(editor);
        List<MultipleSelection.Range> updatedRanges = scope.rangesAfter(replacements);
        updatingSelection = true;
        try {
            editor.commands().selections().set(List.of());
            update.run();
            scope.updateRanges(updatedRanges);
        } finally {
            updatingSelection = false;
            scope.rememberSelection(editor);
        }
    }

    void refreshFromEditor() {
        if (isVisible() && replacementCountEditor != active.get()) refresh();
    }

    private void refresh() {
        replacementCountEditor = null;
        if (!isVisible()) return;
        try {
            List<EditorSearch.Match> matches = matches();
            count.setText(matches.size() + (matches.size() == 1 ? " result" : " results"));
        } catch (IllegalArgumentException e) {
            showInvalid(e);
        }
    }

    /**
     * @return true if the text was found; empty if there is nothing valid to search for
     */
    Optional<Boolean> findNext(boolean forward) {
        try {
            return find.getText().isEmpty() ? Optional.empty() : Optional.of(next(forward));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    boolean next(boolean forward) {
        List<EditorSearch.Match> matches = matches();
        if (matches.isEmpty()) {
            refresh();
            return false;
        }
        REditor editor = active.get();
        TextEditorPane pane = editor.textPane();
        EditorSearch.Match chosen = forward ? matches.get(0) : matches.get(matches.size() - 1);
        if (forward) {
            for (EditorSearch.Match match : matches) {
                if (match.start >= pane.getSelectionEnd() && !selected(pane, match)) {
                    chosen = match;
                    break;
                }
            }
        } else {
            for (int i = matches.size() - 1; i >= 0; i--) {
                if (matches.get(i).end <= pane.getSelectionStart() && !selected(pane, matches.get(i))) {
                    chosen = matches.get(i);
                    break;
                }
            }
        }
        EditorSearch.Match match = chosen;
        updateEditor(editor, List.of(), () -> pane.select(match.start, match.end));
        pane.requestFocusInWindow();
        refresh();
        return true;
    }

    void replaceCurrent() {
        REditor editor = active.get();
        TextEditorPane pane = editor.textPane();
        for (EditorSearch.Match match : matches()) {
            if (selected(pane, match)) {
                List<EditorSearch.Match> replacement = List.of(match);
                updateEditor(editor, replacement, () -> {
                    EditorSearch.apply(pane, replacement);
                    pane.select(match.start, match.start + match.after.length());
                });
                next(true);
                return;
            }
        }
        next(true);
    }

    void replaceAll() {
        REditor editor = active.get();
        List<EditorSearch.Match> matches = matches();
        if (matches.isEmpty()) {
            refresh();
            return;
        }
        updateEditor(editor, matches, () -> EditorSearch.apply(editor.textPane(), matches));
        replacementCountEditor = editor;
        count.setText(matches.size() + " replaced");
    }

    private static final class SearchScope {
        private final Document document;
        private final List<SearchRange> ranges = new ArrayList<>();
        private List<MultipleSelection.Range> disjointSelection;
        private int selectionStart;
        private int selectionEnd;

        SearchScope(REditor editor) {
            document = editor.textPane().getDocument();
            rememberSelection(editor);
            int start = selectionStart;
            int end = selectionEnd;
            for (MultipleSelection.Range range : disjointSelection) {
                if (range.start == range.end) continue;
                if (range.start > end) {
                    if (start < end) ranges.add(new SearchRange(document, start, end));
                    start = range.start;
                }
                end = Math.max(end, range.end);
            }
            if (start < end) ranges.add(new SearchRange(document, start, end));
        }

        boolean tracksSelection(REditor editor) {
            TextEditorPane pane = editor.textPane();
            return document == pane.getDocument() && selectionStart == pane.getSelectionStart()
                    && selectionEnd == pane.getSelectionEnd()
                    && disjointSelection.equals(editor.commands().selections().ranges());
        }

        void rememberSelection(REditor editor) {
            TextEditorPane pane = editor.textPane();
            selectionStart = pane.getSelectionStart();
            selectionEnd = pane.getSelectionEnd();
            disjointSelection = editor.commands().selections().ranges();
        }

        List<MultipleSelection.Range> rangesAfter(List<EditorSearch.Match> replacements) {
            if (replacements.isEmpty() || ranges.isEmpty()) return List.of();
            List<MultipleSelection.Range> updated = new ArrayList<>(ranges.size());
            int index = 0;
            int shift = 0;
            for (SearchRange range : ranges) {
                int end = range.end.getOffset();
                int start = Math.min(range.start(), end) + shift;
                while (index < replacements.size() && replacements.get(index).start <= end) {
                    EditorSearch.Match match = replacements.get(index++);
                    shift += match.after.length() - (match.end - match.start);
                }
                updated.add(new MultipleSelection.Range(start, end + shift));
            }
            return updated;
        }

        void updateRanges(List<MultipleSelection.Range> updated) {
            if (updated.isEmpty()) return;
            ranges.clear();
            for (MultipleSelection.Range range : updated) ranges.add(new SearchRange(document, range.start, range.end));
        }
    }

    private static final class SearchRange {
        private final Position startAnchor;
        private final boolean startsAtZero;
        private final Position end;

        SearchRange(Document document, int start, int end) {
            startsAtZero = start == 0;
            // Keep replacement text inserted at the start inside the search range.
            startAnchor = position(document, Math.max(0, start - 1));
            this.end = position(document, end);
        }

        int start() {
            return startsAtZero ? 0 : startAnchor.getOffset() + 1;
        }
    }
}
