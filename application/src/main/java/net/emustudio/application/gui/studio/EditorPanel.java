/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.studio;

import com.formdev.flatlaf.util.UIScale;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.gui.ArrowSplitPaneUI;
import net.emustudio.application.gui.GuiAction;
import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.gui.editor.CompilerOutputPanel;
import net.emustudio.application.gui.editor.InlineSearchBar;
import net.emustudio.application.gui.editor.TabbedEditor;
import net.emustudio.application.ui.swing.SwingContent;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Toolbar;
import org.fife.ui.rtextarea.RTextArea;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.GridBagLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static java.awt.event.InputEvent.SHIFT_DOWN_MASK;

public class EditorPanel extends JPanel {
    private final static int MIN_COMPILER_OUTPUT_HEIGHT = 120;
    private final static int SHORTCUT = RTextArea.getDefaultModifier(); // Cmd on macOS, Ctrl elsewhere
    private final static int FIND_NEXT = RTextArea.isOSX() ? KeyEvent.VK_G : KeyEvent.VK_F3;
    private final static int FIND_NEXT_MODIFIER = RTextArea.isOSX() ? SHORTCUT : 0;
    private final static String[] ZOOMS = {
            "30%", "50%", "75%", "100%", "125%", "150%", "175%", "200%", "250%", "300%", "350%"
    };

    private final TabbedEditor editor;
    private final InlineSearchBar search;
    private final Dialogs dialogs;
    private final CompilerOutputPanel compilerOutput;

    final Action newFile = new GuiAction("New", "new-file.svg", this::newFile)
            .accelerator(KeyEvent.VK_N, SHORTCUT).mnemonic(KeyEvent.VK_N);
    final Action openFile = new GuiAction("Open...", "open-file.svg", this::openFile)
            .accelerator(KeyEvent.VK_O, SHORTCUT).mnemonic(KeyEvent.VK_O);
    final Action closeTab = new GuiAction("Close tab", this::closeTab).mnemonic(KeyEvent.VK_C)
            .accelerator(TabbedEditor.CLOSE_TAB.getKeyCode(), TabbedEditor.CLOSE_TAB.getModifiers());
    final Action saveFile = new GuiAction("Save", "save.svg", this::saveFile)
            .accelerator(KeyEvent.VK_S, SHORTCUT).mnemonic(KeyEvent.VK_S);
    final Action saveFileAs = new GuiAction("Save As...", this::saveFileAs).mnemonic(KeyEvent.VK_A);
    final Action find = new GuiAction("Find...", "find.svg", this::find)
            .accelerator(KeyEvent.VK_F, SHORTCUT).mnemonic(KeyEvent.VK_F);
    final Action replace = new GuiAction("Replace...", "replace.svg", this::replace)
            .accelerator(KeyEvent.VK_R, SHORTCUT).mnemonic(KeyEvent.VK_R);
    final Action findNext = new GuiAction("Find next", this::findNext)
            .accelerator(FIND_NEXT, FIND_NEXT_MODIFIER).mnemonic(KeyEvent.VK_N);
    final Action findPrevious = new GuiAction("Find previous", this::findPrevious)
            .accelerator(FIND_NEXT, FIND_NEXT_MODIFIER | SHIFT_DOWN_MASK).mnemonic(KeyEvent.VK_S);
    final CompileAction compile;

    public EditorPanel(Dialogs dialogs, GUI gui, TabbedEditor editor, VirtualComputer computer,
                       ProgramLoaders programLoaders, ProjectActions projects) {
        super(new BorderLayout());
        this.editor = Objects.requireNonNull(editor);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.search = editor.searchBar();

        this.compilerOutput = new CompilerOutputPanel(gui, this::showSource);
        editor.setIncludeOpener(this::openInclude);
        this.compile = new CompileAction(
                computer, programLoaders, dialogs, editor, compilerOutput, projects, this::showSource
        );

        JSplitPane splitSource = new SourceSplitPane(
                editor.getView(), SwingContent.component(compilerOutput.getPanel()));
        splitSource.setBorder(BorderFactory.createEmptyBorder(0, 10, 10, 10));
        splitSource.setOneTouchExpandable(true);
        splitSource.setDividerSize(ArrowSplitPaneUI.DIVIDER_SIZE);
        splitSource.setResizeWeight(1);
        splitSource.setContinuousLayout(false); // painting of a large source file while dragging is slow

        List<FileType> outputTypes = computer.getCompiler().map(Compiler::getOutputFileTypes).orElseGet(List::of);
        JPanel toolbar = new JPanel(new BorderLayout());
        toolbar.add(createToolbar(gui, outputTypes), BorderLayout.CENTER);
        toolbar.add(createZoom(), BorderLayout.LINE_END);
        JPanel bars = new JPanel(new BorderLayout());
        bars.add(toolbar, BorderLayout.NORTH);
        bars.add(search, BorderLayout.CENTER);

        add(bars, BorderLayout.NORTH);
        add(splitSource, BorderLayout.CENTER);
    }

    public void dispose() {
        compilerOutput.dispose();
    }

    private void newFile() {
        editor.newFile();
        editor.grabFocus();
    }

    private void openFile() {
        editor.openFile();
    }

    private void closeTab() {
        editor.closeCurrent();
    }

    private void saveFile() {
        editor.saveFile();
    }

    private void saveFileAs() {
        editor.saveFileAs();
    }

    private void find() {
        search.showFind();
    }

    private void replace() {
        search.showReplace();
    }

    private void findNext() {
        showFound(editor.findNext(), "Find next");
    }

    private void findPrevious() {
        showFound(editor.findPrevious(), "Find previous");
    }

    /**
     * @param found empty if there was nothing to search for yet
     */
    private void showFound(Optional<Boolean> found, String title) {
        if (found.isEmpty()) {
            find();
        } else if (!found.get()) {
            dialogs.showInfo("Text was not found", title);
        }
    }

    /**
     * Shows the file, opening it if necessary, and moves the cursor to the position.
     */
    void showSource(SourceCodePosition position) {
        if (switchTo(position.getFile())) {
            editor.setPosition(position.getLine(), position.getColumn());
            editor.grabFocus();
        }
    }

    private void openInclude(Path file) {
        if (!Files.isRegularFile(file)) {
            dialogs.showError("Cannot find the included file: " + file, "Open included file");
        } else if (switchTo(file)) {
            editor.setPosition(1, 0);
            editor.grabFocus();
        }
    }

    private boolean switchTo(Path file) {
        boolean edited = editor.getCurrentFile()
                .map(File::toPath)
                .filter(current -> CompileAction.isSameFile(current, file))
                .isPresent();
        return edited || editor.openFile(file);
    }

    /**
     * @return false if the user does not want to lose unsaved files
     */
    public final boolean confirmSave() {
        return editor.confirmSaveAll();
    }

    private JComponent createToolbar(GUI gui, List<FileType> outputTypes) {
        Panel panel = gui.panel();
        Toolbar toolbar = panel.toolbar();
        addButton(toolbar, newFile, "New file", "new-file.svg");
        addButton(toolbar, openFile, "Open file...", "open-file.svg");
        addButton(toolbar, saveFile, "Save file", "save.svg");
        toolbar.separator();
        addButton(toolbar, RTextArea.getAction(RTextArea.UNDO_ACTION), "Undo", "undo.svg");
        addButton(toolbar, RTextArea.getAction(RTextArea.REDO_ACTION), "Redo", "redo.svg");
        toolbar.separator();
        addButton(toolbar, RTextArea.getAction(RTextArea.CUT_ACTION), "Cut selection", "cut.svg");
        addButton(toolbar, RTextArea.getAction(RTextArea.COPY_ACTION), "Copy selection", "copy.svg");
        addButton(toolbar, RTextArea.getAction(RTextArea.PASTE_ACTION), "Paste from clipboard", "paste.svg");
        toolbar.separator();
        addFindToggle(toolbar);
        addButton(toolbar, replace, "Find/replace text...", "replace.svg");
        toolbar.separator();
        Button compileButton = addButton(toolbar, compile, (String) compile.getValue(Action.SHORT_DESCRIPTION),
                "compiler.svg");
        compile.addPropertyChangeListener(e -> {
            if (Action.SHORT_DESCRIPTION.equals(e.getPropertyName())) {
                compileButton.text((String) e.getNewValue());
            }
        });
        if (!outputTypes.isEmpty()) {
            toolbar.choice("", outputTypes)
                    .format(type -> type.getExtensions().get(0))
                    .itemTooltip(FileType::getDescription)
                    .select(outputTypes.get(0))
                    .tooltip("Type of the compiled file")
                    .onChange(compile::setOutputFileType);
        }
        return SwingContent.component(panel);
    }

    private void addFindToggle(Toolbar toolbar) {
        Toggle toggle = toolbar.toggle("Find text...").icon(GuiUtils.icon("find.svg")).on(search.isVisible());
        toggle.onChange(on -> {
            if (on) {
                search.showFind();
            } else {
                search.hideSearch();
            }
        });
        search.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentShown(ComponentEvent e) {
                toggle.on(search.isVisible());
            }

            @Override
            public void componentHidden(ComponentEvent e) {
                toggle.on(search.isVisible());
            }
        });
    }

    private JComponent createZoom() {
        JComboBox<String> zoom = new JComboBox<>(ZOOMS);
        zoom.setEditable(true);
        zoom.setToolTipText(RTextArea.isOSX() ? "Font zoom (Cmd + / Cmd -)" : "Font zoom (Ctrl + / Ctrl -)");
        zoom.getAccessibleContext().setAccessibleName("Font zoom");
        zoom.setPreferredSize(new Dimension(UIScale.scale(90), zoom.getPreferredSize().height));
        Runnable showZoom = () -> {
            String value = editor.getZoom() + "%";
            if (!value.equals(zoom.getSelectedItem())) {
                zoom.setSelectedItem(value);
            }
        };
        showZoom.run();
        zoom.addActionListener(e -> {
            String value = Objects.toString(zoom.getSelectedItem(), "").replace("%", "").trim();
            try {
                int percents = Numbers.parseInt(value);
                if (percents != editor.getZoom()) {
                    editor.setZoom(percents);
                }
            } catch (NumberFormatException ignored) {
                // the current zoom is shown again
            }
            showZoom.run();
        });
        editor.addZoomListener(showZoom);

        JPanel panel = new JPanel(new GridBagLayout()); // keeps the height of the field
        panel.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 10));
        panel.add(zoom);
        return panel;
    }

    /**
     * Adds a button which is enabled together with the action, so that it can share the action with a menu item.
     */
    private static Button addButton(Toolbar toolbar, Action action, String text, String icon) {
        Button button = toolbar.button(text, () -> action.actionPerformed(new ActionEvent(
                action, ActionEvent.ACTION_PERFORMED, (String) action.getValue(Action.ACTION_COMMAND_KEY)
        ))).icon(GuiUtils.icon(icon)).enabled(action.isEnabled());
        action.addPropertyChangeListener(e -> button.enabled(action.isEnabled()));
        return button;
    }

    /**
     * The compiler output gets a quarter of the initial height; then the divider stays where the user moves it.
     * <p>
     * Swing ignores the resize weight until the first painting, so if a window manager enlarges the new window, all the
     * added height would go to the compiler output. Therefore, the divider is placed in every layout until then.
     */
    private static final class SourceSplitPane extends JSplitPane {
        private boolean painted;

        private SourceSplitPane(Component editor, Component compilerOutput) {
            super(VERTICAL_SPLIT, editor, compilerOutput);
        }

        @Override
        public void doLayout() {
            int height = getHeight() - getDividerSize();
            if (!painted && height > 0) {
                int outputHeight = Math.max(UIScale.scale(MIN_COMPILER_OUTPUT_HEIGHT), height / 4);
                setDividerLocation(Math.max(0, height - outputHeight));
            }
            super.doLayout();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            painted = true;
        }
    }
}
