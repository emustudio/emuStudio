/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.ui.swing.SwingIcons;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.ui.Dialogs;
import org.fife.ui.rtextarea.RTextArea;

import javax.swing.*;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import javax.swing.text.BadLocationException;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Source editor with a tab for each open file. Two files, or two places of one file, can be shown side by side.
 */
public class TabbedEditor implements Editor {
    public static final KeyStroke CLOSE_TAB = KeyStroke.getKeyStroke(
            RTextArea.isOSX() ? KeyEvent.VK_W : KeyEvent.VK_F4, RTextArea.getDefaultModifier()
    );
    private static final String UNTITLED = "Untitled";

    private final Dialogs dialogs;
    private final Compiler compiler;
    private final JTabbedPane tabs = new JTabbedPane();
    private final List<REditor> editors = new ArrayList<>();
    private final List<Runnable> zoomListeners = new ArrayList<>();
    private EditorState state = new EditorState(null);
    private REditor focusedEditor, splitMirror;
    private SplitPaneView leftSplit, rightSplit;
    private int splitIndex = -1, secondaryIndex = -1;
    private InlineSearchBar searchBar;
    private boolean synchronizingPosition;
    private Consumer<REditor> breakpoints = editor -> {
    };
    private Consumer<Path> includeOpener = this::openFile;
    private Supplier<List<Path>> includeSearchFolders = List::of;
    private Path projectFolder;
    private Consumer<SourceCodePosition> sourcePositionChanged = position -> {
    };

    private Runnable activeEditorChanged = () -> {
    };

    public TabbedEditor(Dialogs dialogs, Compiler compiler) {
        this.dialogs = Objects.requireNonNull(dialogs);
        this.compiler = compiler;
        addEditor(createEditor());
        tabs.addChangeListener(e -> {
            if (splitIndex >= 0 && tabs.getSelectedIndex() == secondaryIndex) {
                tabs.setSelectedIndex(splitIndex);
                focusedEditor = editors.get(secondaryIndex);
                focusedEditor.grabFocus();
            } else focusedEditor = null;
            if (!editors.isEmpty()) {
                notifyActiveEditorChanged();
                notifyZoomChanged();
                notifySourcePosition(activeEditor());
            }
        });
    }

    /**
     * Shows breakpoints in the margin of all files. Call it only if the CPU supports breakpoints.
     */
    public void showBreakpoints(AnnotationStore annotations, AnnotationOwners owners) {
        breakpoints = editor -> editor.showBreakpoints(annotations, owners);
        editors.forEach(breakpoints);
        if (splitMirror != null) breakpoints.accept(splitMirror);
    }

    @Override
    public void setIncludeOpener(Consumer<Path> opener) {
        includeOpener = opener;
        editors.forEach(editor -> editor.setIncludeOpener(opener));
        if (splitMirror != null) splitMirror.setIncludeOpener(opener);
    }

    /**
     * @param searchFolders folders where Ctrl+Click searches an included file after the folder of the edited file, as
     *                      the compiler does
     */
    public void setIncludeSearchFolders(Supplier<List<Path>> searchFolders) {
        includeSearchFolders = Objects.requireNonNull(searchFolders);
        editors.forEach(editor -> editor.setIncludeSearchFolders(searchFolders));
        if (splitMirror != null) splitMirror.setIncludeSearchFolders(searchFolders);
    }

    /**
     * @param folder folder of the open project, where Open and the first Save As of a new file start; null if no
     *               project is open
     */
    public void setProjectFolder(Path folder) {
        projectFolder = folder;
    }

    /**
     * @param activeEditorChanged called when another file is edited, or when its name or dirty state changes
     */
    public void setActiveEditorChanged(Runnable activeEditorChanged) {
        this.activeEditorChanged = Objects.requireNonNull(activeEditorChanged);
    }

    private void notifyActiveEditorChanged() {
        updatePaneContext();
        if (searchBar != null) searchBar.refreshFromEditor();
        activeEditorChanged.run();
    }

    private void updatePaneContext() {
        if (editors.isEmpty()) return;
        REditor active = activeEditor();
        if (leftSplit != null) leftSplit.update(active);
        if (rightSplit != null) rightSplit.update(active);
    }

    public void setSourcePositionChanged(Consumer<SourceCodePosition> listener) {
        sourcePositionChanged = Objects.requireNonNull(listener);
    }

    public Optional<SourceCodePosition> currentSourcePosition() {
        if (editors.isEmpty()) return Optional.empty();
        REditor active = activeEditor();
        return active.getCurrentFile().flatMap(file -> {
            try {
                int offset = active.textPane().getCaretPosition();
                int line = active.textPane().getLineOfOffset(offset);
                int start = active.textPane().getLineStartOffset(line);
                String prefix = active.textPane().getText(start, offset - start);
                return Optional.of(new SourceCodePosition(file.toPath().toAbsolutePath().normalize(), line + 1,
                        prefix.codePointCount(0, prefix.length())));
            } catch (BadLocationException e) {
                return Optional.empty();
            }
        });
    }

    public boolean isSourceDirty(Path path) {
        return openSourceEditor(path).map(REditor::isDirty).orElse(false);
    }

    private Optional<REditor> openSourceEditor(Path path) {
        Path normalized = path.toAbsolutePath().normalize();
        return editors.stream()
                .filter(editor -> editor.getCurrentFile()
                        .filter(file -> file.toPath().toAbsolutePath().normalize().equals(normalized))
                        .isPresent())
                .findFirst();
    }

    /**
     * Shows a position without taking the focus or closing the split view.
     *
     * @return false if the file cannot be opened
     */
    public boolean synchronizePosition(SourceCodePosition position) {
        synchronizingPosition = true;
        try {
            Path path = position.getFile();
            REditor target = openSourceEditor(path).orElse(null);
            if (target == null) {
                target = createEditor();
                if (!target.openFile(path)) {
                    target.dispose();
                    return false;
                }
                addEditor(target);
                tabs.setSelectedIndex(editors.indexOf(target));
            } else if (target != activeEditor().sourceEditor()) {
                int index = editors.indexOf(target);
                if (index != secondaryIndex) tabs.setSelectedIndex(index);
                focusedEditor = target;
            } else target = activeEditor();
            target.setPosition(position.getLine(), position.getColumn());
            notifyActiveEditorChanged();
            return true;
        } finally {
            synchronizingPosition = false;
        }
    }

    private void notifySourcePosition(REditor changed) {
        if (!synchronizingPosition && !editors.isEmpty() && changed == activeEditor())
            currentSourcePosition().ifPresent(sourcePositionChanged);
    }

    public boolean closeCurrent() {
        unsplit();
        return closeEditor(activeEditor());
    }

    private boolean closeEditor(REditor editor) {
        unsplit();
        if (!confirmSave(editor)) {
            return false;
        }
        removeEditors(List.of(editor));
        return true;
    }

    /**
     * Closes tabs of files which the predicate accepts, after asking to save changed ones. Untitled tabs stay open.
     *
     * @param closed accepts absolute normalized paths of files to close
     * @return false if the user cancelled saving; then no tab is closed
     */
    public boolean closeFiles(Predicate<Path> closed) {
        unsplit();
        List<REditor> closing = new ArrayList<>();
        for (REditor editor : editors) {
            if (editor.getCurrentFile().map(file -> file.toPath().toAbsolutePath().normalize()).filter(closed).isPresent()) {
                closing.add(editor);
            }
        }
        for (REditor editor : closing) {
            if (editor.isDirty()) {
                tabs.setSelectedIndex(editors.indexOf(editor));
                if (!confirmSave(editor)) {
                    return false;
                }
            }
        }
        if (!closing.isEmpty()) {
            removeEditors(closing);
        }
        return true;
    }

    private void removeEditors(List<REditor> removed) {
        for (REditor editor : removed) {
            int index = editors.indexOf(editor);
            editors.remove(index);
            tabs.removeTabAt(index);
            editor.dispose();
        }
        if (editors.isEmpty()) {
            addEditor(createEditor());
        }
        notifyActiveEditorChanged();
        notifyZoomChanged();
        grabFocus();
    }

    public boolean confirmSaveAll() {
        unsplit();
        for (int i = 0; i < editors.size(); i++) {
            REditor editor = editors.get(i);
            if (editor.isDirty()) {
                tabs.setSelectedIndex(i);
                if (!confirmSave(editor)) {
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    public void newFile() {
        unsplit();
        REditor editor = createEditor();
        addEditor(editor);
        tabs.setSelectedIndex(editors.size() - 1);
        notifyActiveEditorChanged();
    }

    @Override
    public boolean openFile() {
        return activeEditor().chooseFile().map(this::openFile).orElse(false);
    }

    @Override
    public boolean openFile(Path fileName) {
        unsplit();
        Path normalized = fileName.toAbsolutePath().normalize();
        Optional<REditor> open = openSourceEditor(normalized);
        if (open.isPresent()) {
            tabs.setSelectedIndex(editors.indexOf(open.get()));
            notifyActiveEditorChanged();
            return true;
        }

        REditor editor = reusableUntitledEditor().orElseGet(this::createEditor);
        if (!editor.openFile(normalized)) {
            if (!editors.contains(editor)) editor.dispose();
            return false;
        }
        if (!editors.contains(editor)) {
            addEditor(editor);
        }
        tabs.setSelectedIndex(editors.indexOf(editor));
        updateTitle(editor);
        notifyActiveEditorChanged();
        return true;
    }

    @Override
    public boolean saveFile() {
        return saved(activeEditor(), REditor::saveFile);
    }

    /**
     * Saves the edited file and all other changed files, because the edited one can include them. Other tabs which were
     * never saved are skipped; no file can include them.
     *
     * @return false if a file was not saved
     */
    public boolean saveAll() {
        return saveFile() && saveChangedFiles();
    }

    /**
     * Saves all changed files which were saved before; untitled tabs are skipped.
     *
     * @return false if a file was not saved
     */
    public boolean saveChangedFiles() {
        for (REditor editor : editors) {
            if (editor.isDirty() && editor.getCurrentFile().isPresent() && !saved(editor, REditor::saveFile)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean saveFileAs() {
        return saved(activeEditor(), REditor::saveFileAs);
    }

    private boolean saved(REditor editor, Predicate<REditor> save) {
        boolean saved = save.test(editor);
        if (saved) {
            updateTitle(editor);
            if (splitMirror != null) splitMirror.currentFileChanged();
            notifyActiveEditorChanged();
        }
        return saved;
    }

    @Override
    public boolean isDirty() {
        return activeEditor().isDirty();
    }

    /**
     * @return true if the text was found; empty if there is nothing to search for yet
     */
    public Optional<Boolean> findNext() {
        return (searchBar == null) ? Optional.empty() : searchBar.findNext(true);
    }

    /**
     * @return true if the text was found; empty if there is nothing to search for yet
     */
    public Optional<Boolean> findPrevious() {
        return (searchBar == null) ? Optional.empty() : searchBar.findNext(false);
    }

    @Override
    public Component getView() {
        return tabs;
    }

    @Override
    public void grabFocus() {
        activeEditor().grabFocus();
    }

    @Override
    public int getZoom() {
        return activeEditor().getZoom();
    }

    @Override
    public void setZoom(int percents) {
        activeEditor().setZoom(percents);
    }

    @Override
    public void addZoomListener(Runnable listener) {
        zoomListeners.add(Objects.requireNonNull(listener));
    }

    private void notifyZoomChanged() {
        if (!editors.isEmpty()) {
            zoomListeners.forEach(Runnable::run);
        }
    }

    @Override
    public void setPosition(int line, int column) {
        activeEditor().setPosition(line, column);
    }

    @Override
    public Optional<File> getCurrentFile() {
        return activeEditor().getCurrentFile();
    }

    @Override
    public String getSelectedText() {
        return activeEditor().getSelectedText();
    }

    private REditor createEditor() {
        REditor editor = new REditor(dialogs, compiler);
        editor.configure(state);
        observe(editor);
        breakpoints.accept(editor);
        editor.setIncludeOpener(includeOpener);
        editor.setIncludeSearchFolders(includeSearchFolders);
        editor.setProjectFolder(() -> Optional.ofNullable(projectFolder));
        editor.addZoomListener(() -> {
            if (editors.contains(editor) && editor == activeEditor()) {
                notifyZoomChanged();
            }
        });
        editor.addChangeListener(() -> SwingUtilities.invokeLater(() -> {
            if (editors.contains(editor)) {
                updateTitle(editor);
                if (editor == activeEditor()) {
                    notifyActiveEditorChanged();
                }
            }
        }));
        return editor;
    }

    private void addEditor(REditor editor) {
        editors.add(editor);
        tabs.addTab(title(editor), editor.getView());
        tabs.setTabComponentAt(editors.size() - 1, new TabHeader(editor));
    }

    REditor activeEditor() {
        return focusedEditor != null ? focusedEditor : editors.get(Math.max(0, tabs.getSelectedIndex()));
    }

    public void configure(AppSettings settings) {
        state = new EditorState(settings);
        editors.forEach(editor -> editor.configure(state));
    }

    public InlineSearchBar searchBar() {
        if (searchBar == null) {
            searchBar = new InlineSearchBar(this::activeEditor);
            editors.forEach(searchBar::observe);
            updatePaneContext();
        }
        return searchBar;
    }

    private void observe(REditor editor) {
        editor.textPane().addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                focusedEditor = editor;
                notifyActiveEditorChanged();
                notifySourcePosition(editor);
            }
        });
        editor.textPane().addCaretListener(e -> notifySourcePosition(editor));
        editor.addChangeListener(() -> notifySourcePosition(editor));
        if (searchBar != null) searchBar.observe(editor);
    }

    public void extendEditingMenu(JMenu menu) {
        int standardItems = menu.getMenuComponentCount();
        Runnable refresh = () -> {
            while (menu.getMenuComponentCount() > standardItems) menu.remove(standardItems);
            menu.addSeparator();
            activeEditor().commands().editMenuItems().forEach(menu::add);
            menu.addSeparator();
            JMenu split = new JMenu("Split view");
            addCommand(split, "Split with another file...", () -> split(false)).setEnabled(editors.size() > 1);
            addCommand(split, "Split current file", () -> split(true));
            addCommand(split, "Close split", this::unsplit).setEnabled(splitIndex >= 0);
            menu.add(split);
        };
        menu.addMenuListener(new MenuListener() {
            public void menuSelected(MenuEvent e) {
                refresh.run();
            }

            public void menuDeselected(MenuEvent e) {
            }

            public void menuCanceled(MenuEvent e) {
            }
        });
        refresh.run();
    }

    private JMenuItem addCommand(JMenu menu, String name, Runnable command) {
        JMenuItem item = new JMenuItem(name);
        item.addActionListener(e -> {
            try {
                command.run();
            } catch (IllegalArgumentException | UncheckedIOException ex) {
                dialogs.showError(ex.getMessage(), name);
            }
        });
        return menu.add(item);
    }

    void split(boolean sameFile) {
        unsplit();
        int left = tabs.getSelectedIndex();
        REditor original = editors.get(left);
        REditor right;
        int other = -1;
        if (sameFile) {
            splitMirror = original.mirror();
            observe(splitMirror);
            breakpoints.accept(splitMirror);
            splitMirror.addZoomListener(this::notifyZoomChanged);
            right = splitMirror;
        } else {
            if (editors.size() < 2) return;
            List<REditor> options = new ArrayList<>(editors);
            options.remove(original);
            Optional<REditor> choice = dialogs.choose("File", "Split editor", options, options.get(0),
                    editor -> title(editor) + " (tab " + (editors.indexOf(editor) + 1) + ")");
            if (choice.isEmpty()) return;
            right = choice.get();
            other = editors.indexOf(right);
            tabs.setComponentAt(other, new JLabel("Shown in split editor"));
        }
        splitIndex = left;
        secondaryIndex = other;
        tabs.setComponentAt(left, new JPanel());
        leftSplit = new SplitPaneView(original, "Left");
        rightSplit = new SplitPaneView(right, "Right");
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftSplit, rightSplit);
        original.getView().setVisible(true);
        right.getView().setVisible(true);
        split.setResizeWeight(0.5);
        tabs.setComponentAt(left, split);
        split.setDividerLocation(Math.max(1, tabs.getWidth() / 2));
        focusedEditor = original;
        notifyActiveEditorChanged();
    }

    void unsplit() {
        if (splitIndex < 0) return;
        REditor focused = activeEditor().sourceEditor();
        tabs.setComponentAt(splitIndex, editors.get(splitIndex).getView());
        if (secondaryIndex >= 0) tabs.setComponentAt(secondaryIndex, editors.get(secondaryIndex).getView());
        if (splitMirror != null) {
            splitMirror.dispose();
            editors.get(splitIndex).commands().selections().installFilter();
        }
        splitMirror = null;
        leftSplit = rightSplit = null;
        splitIndex = -1;
        secondaryIndex = -1;
        focusedEditor = null;
        tabs.setSelectedIndex(editors.indexOf(focused));
        notifyActiveEditorChanged();
    }

    private Optional<REditor> reusableUntitledEditor() {
        if (editors.size() == 1) {
            REditor editor = editors.get(0);
            if (!editor.isDirty() && editor.getCurrentFile().isEmpty()) {
                return Optional.of(editor);
            }
        }
        return Optional.empty();
    }

    private boolean confirmSave(REditor editor) {
        if (!editor.isDirty()) {
            return true;
        }
        Dialogs.Answer answer = dialogs.ask("File is not saved yet. Do you want to save it?", "Confirmation");
        if (answer == Dialogs.Answer.YES) {
            return saved(editor, REditor::saveFile);
        }
        return answer != Dialogs.Answer.CANCEL;
    }

    private void updateTitle(REditor editor) {
        editor = editor.sourceEditor();
        int index = editors.indexOf(editor);
        if (index >= 0) {
            tabs.setTitleAt(index, title(editor));
            TabHeader header = (TabHeader) tabs.getTabComponentAt(index);
            if (header != null) {
                header.updateTitle(title(editor));
            }
        }
        updatePaneContext();
    }

    private String title(REditor editor) {
        String title = editor.getCurrentFile().map(File::getName).orElse(UNTITLED);
        return editor.isDirty() ? title + "*" : title;
    }

    private final class SplitPaneView extends JPanel {
        final REditor editor;
        final String side;
        final JLabel heading = new JLabel();

        SplitPaneView(REditor editor, String side) {
            super(new BorderLayout());
            this.editor = editor;
            this.side = side;
            heading.setName("splitPaneTitle");
            heading.setOpaque(true);
            heading.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
            add(heading, BorderLayout.NORTH);
            add(editor.getView());
        }

        @Override
        public void updateUI() {
            super.updateUI();
            if (heading != null) SwingUtilities.invokeLater(TabbedEditor.this::updatePaneContext); // sets colors
        }

        void update(REditor active) {
            boolean selected = editor == active;
            heading.setText(side + " — " + title(editor) + (selected ? " — Active" : ""));
            heading.setToolTipText(editor.getCurrentFile().map(File::getAbsolutePath).orElse(UNTITLED));
            heading.setBackground(UIManager.getColor(selected ? "Table.selectionBackground" : "Panel.background"));
            heading.setForeground(UIManager.getColor(selected ? "Table.selectionForeground" : "Label.foreground"));
            heading.getAccessibleContext().setAccessibleName(heading.getText());
        }
    }

    private final class TabHeader extends JPanel {
        private final JLabel label = new JLabel();
        private final JButton close = new JButton(SwingIcons.load(GuiUtils.icon("close.svg"), 12));

        TabHeader(REditor editor) {
            super(new FlowLayout(FlowLayout.LEFT, 0, 0));
            setOpaque(false);
            label.setOpaque(false);
            label.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 5));
            close.setFocusable(false);
            close.putClientProperty("JButton.buttonType", "toolBarButton");
            close.setMargin(new Insets(1, 1, 1, 1));
            close.setToolTipText("Close tab (" + KeyEvent.getModifiersExText(CLOSE_TAB.getModifiers())
                    + "+" + KeyEvent.getKeyText(CLOSE_TAB.getKeyCode()) + ")");
            close.addActionListener(e -> closeEditor(editor));
            add(label);
            add(close);
            updateTitle(title(editor));
        }

        void updateTitle(String title) {
            label.setText(title);
            close.getAccessibleContext().setAccessibleName("Close " + title);
        }
    }
}
