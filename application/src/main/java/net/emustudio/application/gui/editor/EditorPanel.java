/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.application.compilation.CompilerSession;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.application.gui.framework.EmuStudioGui;
import org.fife.ui.rtextarea.RTextArea;

import javax.swing.*;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.HierarchyEvent;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import static net.emustudio.application.gui.editor.Editor.MIN_FONT_ZOOM;
import static net.emustudio.application.gui.editor.Editor.MAX_FONT_ZOOM;
import static net.emustudio.application.Constants.FONT_CODE;

public class EditorPanel extends JPanel {
    private static final int MIN_INITIAL_COMPILER_OUTPUT_HEIGHT = 120;

    private final TabbedEditor editor;
    private final EmuStudioGui gui;

    private final Action findAction;
    private final Action replaceAction;
    private final Action findNextAction;
    private final Action findPreviousAction;
    private final Action newFileAction;
    private final Action openFileAction;
    private final Action closeTabAction;
    private final Action saveFileAction;
    private final Action saveFileAsAction;
    private final CompileAction compileAction;

    private final JSplitPane splitSource;
    private boolean dividerInitialized;

    public EditorPanel(Dialogs dialogs, TabbedEditor editor, CompilerSession compilation, EmulationController emulation,
                       Runnable updateTitle, Consumer<SourceCodePosition> navigateToSource, EmuStudioGui gui) {

        this.editor = Objects.requireNonNull(editor);
        this.gui = Objects.requireNonNull(gui);

        CompilerOutputPanel compilerOutput = new CompilerOutputPanel(gui, navigateToSource);
        InlineSearchBar search = editor.searchBar();

        this.findAction = EditorActions.find(search::showFind);
        this.replaceAction = EditorActions.replace(search::showReplace);
        this.findNextAction = EditorActions.findNext(editor, dialogs, findAction);
        this.findPreviousAction = EditorActions.findPrevious(editor, dialogs, findAction);
        this.newFileAction = EditorActions.newFile(editor, compilerOutput::clear, updateTitle);
        this.openFileAction = EditorActions.openFile(editor, compilerOutput::clear, updateTitle);
        this.closeTabAction = EditorActions.closeTab(editor, updateTitle);
        this.saveFileAction = EditorActions.saveFile(editor, updateTitle);
        this.saveFileAsAction = EditorActions.saveFileAs(editor, updateTitle);
        this.compileAction = new CompileAction(
                compilation, emulation, dialogs, editor, compilerOutput, updateTitle
        );

        splitSource = gui.splitPane(JSplitPane.VERTICAL_SPLIT, editor.getView(), compilerOutput, 1.0);
        // Resize the syntax editor once on release rather than repainting it throughout the drag.
        splitSource.setContinuousLayout(false);
        splitSource.setOneTouchExpandable(true);
        splitSource.putClientProperty("SplitPaneDivider.collapseTopToolTipText", "Expand compiler output");
        splitSource.putClientProperty("SplitPaneDivider.collapseBottomToolTipText", "Hide compiler output");
        splitSource.putClientProperty("SplitPaneDivider.expandBottomToolTipText", "Show compiler output");
        splitSource.putClientProperty("SplitPaneDivider.expandTopToolTipText", "Restore source editor");
        splitSource.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent event) {
                resizeComponents();
            }
        });
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                resizeComponents();
            }
        });

        JToolBar mainToolBar = setupMainToolbar(compilation.getCompiler().map(Compiler::getOutputFileTypes).orElseGet(List::of));

        setLayout(new net.miginfocom.swing.MigLayout("insets 0, fill", "[grow]", ""));
        add(mainToolBar, "growx, wrap");
        add(search, "growx, wrap, hidemode 3");
        add(splitSource, "grow, push, gaptop 0");
    }

    public void resizeComponents() {
        if (dividerInitialized || !isShowing()) return;
        SwingUtilities.invokeLater(() -> {
            if (dividerInitialized || !isShowing() || splitSource.getHeight() <= 0) return;
            int availableHeight = splitSource.getHeight() - splitSource.getDividerSize();
            int outputHeight = Math.max(MIN_INITIAL_COMPILER_OUTPUT_HEIGHT, availableHeight / 4);
            splitSource.setDividerLocation(Math.max(0, availableHeight - outputHeight));
            dividerInitialized = true;
        });
    }

    public Action getFindAction() {
        return findAction;
    }

    public Action getReplaceAction() {
        return replaceAction;
    }

    public Action getFindNextAction() {
        return findNextAction;
    }

    public Action getFindPreviousAction() {
        return findPreviousAction;
    }

    public Action getNewFileAction() {
        return newFileAction;
    }

    public Action getOpenFileAction() {
        return openFileAction;
    }

    public Action getCloseTabAction() {
        return closeTabAction;
    }

    public Action getSaveFileAction() {
        return saveFileAction;
    }

    public Action getSaveFileAsAction() {
        return saveFileAsAction;
    }

    public CompileAction getCompileAction() {
        return compileAction;
    }

    public final boolean confirmSave() {
        return editor.confirmSaveAll();
    }

    private AbstractButton findToolbarButton() {
        InlineSearchBar search = editor.searchBar();
        JToggleButton button = gui.toolbarToggleButton(event -> {
            if (search.isVisible()) search.hideSearch();
            else search.showFind();
        }, "/net/emustudio/application/gui/icons/find.png", "Find text...");
        button.setSelected(search.isVisible());
        search.addComponentListener(new ComponentAdapter() {
            @Override public void componentShown(ComponentEvent event) {
                button.setSelected(search.isVisible());
            }

            @Override public void componentHidden(ComponentEvent event) {
                button.setSelected(search.isVisible());
            }
        });
        return button;
    }

    private JButton editorToolbarButton(Action action, String iconFile) {
        return gui.toolbarButton(action, "/net/emustudio/application/gui/icons/" + iconFile,
                (String) action.getValue(Action.SHORT_DESCRIPTION));
    }

    private JComboBox<FileType> outputFormats(List<FileType> fileTypes) {
        JComboBox<FileType> formats = new JComboBox<>(fileTypes.toArray(new FileType[0]));
        formats.getAccessibleContext().setAccessibleName("Compiler output format");
        formats.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean hasFocus) {
                FileType type = (FileType) value;
                super.getListCellRendererComponent(list,
                        type == null ? "" : type.getExtensions().get(0), index, selected, hasFocus);
                setToolTipText(type == null ? null : type.getDescription());
                if (index >= 0 && list.getToolTipText() == null) {
                    list.setToolTipText("Compiler output format");
                }
                return this;
            }
        });
        Runnable updateFormat = () -> {
            FileType type = (FileType) formats.getSelectedItem();
            compileAction.setOutputFileType(type);
            formats.setToolTipText(type == null ? null : type.getDescription());
        };
        formats.addActionListener(event -> updateFormat.run());
        updateFormat.run();
        formats.setMaximumSize(formats.getPreferredSize());
        return formats;
    }

    private JToolBar setupMainToolbar(List<FileType> outputFileTypes) {
        JToolBar mainToolBar = gui.toolBar();

        mainToolBar.add(editorToolbarButton(newFileAction, "new-file.png"));
        mainToolBar.add(editorToolbarButton(openFileAction, "open-file.png"));
        mainToolBar.add(editorToolbarButton(saveFileAction, "save.png"));
        mainToolBar.addSeparator();
        mainToolBar.add(gui.toolbarButton(
                RTextArea.getAction(RTextArea.UNDO_ACTION),
                "/net/emustudio/application/gui/icons/undo.png",
                "Undo"
        ));
        mainToolBar.add(gui.toolbarButton(
                RTextArea.getAction(RTextArea.REDO_ACTION),
                "/net/emustudio/application/gui/icons/redo.png",
                "Redo"
        ));
        mainToolBar.addSeparator();
        mainToolBar.add(findToolbarButton());
        mainToolBar.addSeparator();
        JButton compileButton = editorToolbarButton(compileAction, "compiler.png");
        compileButton.getAccessibleContext().setAccessibleName("Save & Compile source file");
        mainToolBar.add(compileButton);
        if (!outputFileTypes.isEmpty()) {
            mainToolBar.add(outputFormats(outputFileTypes));
        }
        mainToolBar.addSeparator();

        JComboBox<String> fontZoom = new JComboBox<>(new String[]{
                "30%", "50%", "75%", "100%", "125%", "150%", "175%", "200%", "250%", "300%", "350%"
        });
        fontZoom.setEditable(true);
        fontZoom.setSelectedItem("100%");
        fontZoom.setToolTipText("Font zoom (Ctrl + / Ctrl -)");
        fontZoom.getAccessibleContext().setAccessibleName("Font zoom");
        Dimension zoomSize = new Dimension(90, fontZoom.getPreferredSize().height);
        fontZoom.setPreferredSize(zoomSize);
        fontZoom.setMaximumSize(zoomSize);
        Runnable updateZoom = () -> {
            int zoom = Math.round(editor.getFontSize() * 100.0f / FONT_CODE.getSize2D());
            String percentage = zoom + "%";
            if (!percentage.equals(fontZoom.getSelectedItem())) {
                fontZoom.setSelectedItem(percentage);
            }
        };
        updateZoom.run();
        fontZoom.addActionListener(e -> {
            String value = Objects.toString(fontZoom.getSelectedItem(), "").trim();
            if (value.endsWith("%")) value = value.substring(0, value.length() - 1).trim();
            try {
                int zoom = Math.max(MIN_FONT_ZOOM, Math.min(MAX_FONT_ZOOM, Integer.parseInt(value)));
                if (zoom != Math.round(editor.getFontSize() * 100.0f / FONT_CODE.getSize2D())) {
                    editor.setFontSize(FONT_CODE.getSize2D() * zoom / 100.0f);
                }
            } catch (NumberFormatException ignored) {
                // Restore the current zoom when the entered value is not a percentage.
            }
            updateZoom.run();
        });
        editor.addFontSizeChangeListener(updateZoom);
        mainToolBar.add(fontZoom);

        return mainToolBar;
    }
}
