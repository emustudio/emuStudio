/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.application.gui.framework.EmuStudioGui;
import net.miginfocom.swing.MigLayout;
import org.fife.ui.rsyntaxtextarea.TextEditorPane;

import javax.swing.*;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.Position;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;


/**
 * Inline search scoped to the active source view's selection or document.
 */
public final class InlineSearchBar extends JPanel {
    private static final String ICONS = "/net/emustudio/application/gui/icons/";
    private static final String TEXT_ICONS = ICONS + "text/";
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
        EmuStudioGui gui = new EmuStudioGui();
        JToolBar toolbar = gui.toolBar();
        toolbar.setLayout(new MigLayout("insets 2 4, gapx 0, hidemode 3, novisualpadding",
                "[pref!][80:360:520,growprio 110,grow,fill][pref!][pref!][pref!][grow,right]", "[]2[]2[]"));
        toolbar.getAccessibleContext().setAccessibleName("Find and replace");
        add(toolbar, BorderLayout.CENTER);

        find = searchField("Find", "Find text", 18);
        replace = searchField("Replace with", "Replacement text", 14);
        matchCase = gui.toolbarToggleButton(e -> refresh(), TEXT_ICONS + "match-case.png", "Match case");
        word = gui.toolbarToggleButton(e -> refresh(), TEXT_ICONS + "match-whole-word.png", "Whole word");
        regex = gui.toolbarToggleButton(e -> refresh(), TEXT_ICONS + "match-regex.png", "Regex");
        preserve = gui.toolbarToggleButton(e -> refresh(), TEXT_ICONS + "preserve-case.png", "Preserve case");
        replacementToggle = gui.toolbarToggleButton(e -> {
            setReplacementVisible(((JToggleButton) e.getSource()).isSelected());
            refresh();
        }, TEXT_ICONS + "show-replacement.png", "Show replacement controls");
        JButton previous = button(gui, ICONS + "move-up.png", "Previous match", () -> next(false));
        JButton next = button(gui, ICONS + "move-down.png", "Next match", () -> next(true));
        JButton close = button(gui, TEXT_ICONS + "close-search.png", "Close search", this::hideSearch);
        close.setFocusable(false);

        toolbar.add(replacementToggle);
        toolbar.add(find, "gapleft rel, gapright rel");
        toolbar.add(matchCase, "split 3, gapright 0");
        toolbar.add(word, "gapright 0");
        toolbar.add(regex);
        toolbar.add(new JToolBar.Separator(), "growy");
        toolbar.add(previous, "split 2, gapright 0");
        toolbar.add(next);
        toolbar.add(close, "wrap");
        toolbar.add(count, "skip 1, span, wmin 0, wrap");

        JPanel replacements = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        replacements.setOpaque(false);
        replacements.add(button(gui, ICONS + "replace.png", "Replace", this::replaceCurrent));
        replacements.add(button(gui, TEXT_ICONS + "replace-all.png", "Replace All", this::replaceAll));
        toolbar.add(replace, "skip 1, gapleft rel, gapright rel");
        toolbar.add(preserve, "span, split 2, gapright 0");
        toolbar.add(replacements);
        replacementControls = List.of(replace, preserve, replacements);
        setReplacementVisible(false);
        find.addActionListener(e -> next(true));
        replace.addActionListener(e -> replaceCurrent());
        DocumentListener listener = REditor.onChange(this::refresh);
        find.getDocument().addDocumentListener(listener);
        replace.getDocument().addDocumentListener(listener);
        setVisible(false);
    }

    private static JTextField searchField(String prompt, String accessibleName, int columns) {
        JTextField field = new JTextField(columns);
        field.putClientProperty("JTextField.placeholderText", prompt);
        field.putClientProperty("FlatLaf.style", "placeholderForeground: $TextField.foreground");
        field.getAccessibleContext().setAccessibleName(accessibleName);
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

    private JButton button(EmuStudioGui gui, String icon, String tooltip, Runnable runnable) {
        return gui.toolbarButton(e -> {
            try {
                runnable.run();
            } catch (IllegalArgumentException ex) {
                count.setText(ex.getMessage());
            }
        }, icon, tooltip);
    }

    private void setReplacementVisible(boolean visible) {
        replacementToggle.setSelected(visible);
        EmuStudioGui.toolbarIcon(replacementToggle, TEXT_ICONS + (visible ? "hide-replacement.png" : "show-replacement.png"));
        replacementToggle.setToolTipText(visible ? "Hide replacement controls" : "Show replacement controls");
        replacementToggle.getAccessibleContext().setAccessibleName(replacementToggle.getToolTipText());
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
            count.setText("Invalid search: " + e.getMessage());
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
