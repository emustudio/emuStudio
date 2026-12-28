/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.studio;

import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.gui.GuiAction;
import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.gui.editor.CompilerOutputPanel;
import net.emustudio.application.gui.editor.Editor;
import net.emustudio.application.ui.swing.SwingContent;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Toolbar;
import org.fife.rsta.ui.search.FindDialog;
import org.fife.rsta.ui.search.ReplaceDialog;
import org.fife.ui.rtextarea.RTextArea;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

import static java.awt.event.InputEvent.CTRL_DOWN_MASK;
import static java.awt.event.InputEvent.SHIFT_DOWN_MASK;

public class EditorPanel extends JPanel {
    private final static int MIN_COMPILER_OUTPUT_HEIGHT = 200;
    private final static double GOLDEN_RATIO = 1.6180339887;

    private final Editor editor;
    private final Dialogs dialogs;
    private final Runnable updateTitle;
    private final CompilerOutputPanel compilerOutput;

    final Action newFile = new GuiAction("New", "new-file.svg", this::newFile)
            .accelerator(KeyEvent.VK_N, CTRL_DOWN_MASK).mnemonic(KeyEvent.VK_N);
    final Action openFile = new GuiAction("Open...", "open-file.svg", this::openFile)
            .accelerator(KeyEvent.VK_O, CTRL_DOWN_MASK).mnemonic(KeyEvent.VK_O);
    final Action saveFile = new GuiAction("Save", "save.svg", this::saveFile)
            .accelerator(KeyEvent.VK_S, CTRL_DOWN_MASK).mnemonic(KeyEvent.VK_S);
    final Action saveFileAs = new GuiAction("Save As...", this::saveFileAs).mnemonic(KeyEvent.VK_A);
    final Action find = new GuiAction("Find...", "find.svg", this::find)
            .accelerator(KeyEvent.VK_F, CTRL_DOWN_MASK).mnemonic(KeyEvent.VK_F);
    final Action replace = new GuiAction("Replace...", "replace.svg", this::replace)
            .accelerator(KeyEvent.VK_R, CTRL_DOWN_MASK).mnemonic(KeyEvent.VK_R);
    final Action findNext = new GuiAction("Find next", this::findNext)
            .accelerator(KeyEvent.VK_F3, 0).mnemonic(KeyEvent.VK_N);
    final Action findPrevious = new GuiAction("Find previous", this::findPrevious)
            .accelerator(KeyEvent.VK_F3, SHIFT_DOWN_MASK).mnemonic(KeyEvent.VK_S);
    final Action compile;

    private final ReplaceDialog replaceDialog;
    private final FindDialog findDialog;

    private final JSplitPane splitSource;

    public EditorPanel(JFrame parent, Dialogs dialogs, GUI gui, Editor editor, VirtualComputer computer,
                       ProgramLoaders programLoaders, Runnable updateTitle) {
        super(new BorderLayout());
        this.editor = Objects.requireNonNull(editor);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.updateTitle = Objects.requireNonNull(updateTitle);

        this.replaceDialog = new ReplaceDialog(parent, editor);
        this.findDialog = new FindDialog(parent, editor);

        this.compilerOutput = new CompilerOutputPanel(gui, this::showSource);
        editor.setIncludeOpener(this::openInclude);
        this.compile = new CompileAction(computer, programLoaders, dialogs, editor, compilerOutput, updateTitle);

        splitSource = new JSplitPane(JSplitPane.VERTICAL_SPLIT, editor.getView(),
                SwingContent.component(compilerOutput.getPanel()));
        splitSource.setBorder(BorderFactory.createEmptyBorder(0, 10, 10, 10));
        splitSource.setOneTouchExpandable(true);

        add(createToolbar(gui), BorderLayout.NORTH);
        add(splitSource, BorderLayout.CENTER);
    }

    public void resizeComponents(int height) {
        int newHeight = (int) (((double) height) / GOLDEN_RATIO);

        if (height - newHeight < MIN_COMPILER_OUTPUT_HEIGHT) {
            splitSource.setDividerLocation(height - MIN_COMPILER_OUTPUT_HEIGHT);
        } else {
            splitSource.setDividerLocation(newHeight);
        }
    }

    public void dispose() {
        findDialog.dispose();
        replaceDialog.dispose();
        compilerOutput.dispose();
    }

    private void newFile() {
        if (confirmSave()) {
            editor.newFile();
            updateTitle.run();
        }
    }

    private void openFile() {
        if (confirmSave() && editor.openFile()) {
            updateTitle.run();
        }
    }

    private void saveFile() {
        if (editor.saveFile()) {
            updateTitle.run();
        }
    }

    private void saveFileAs() {
        if (editor.saveFileAs()) {
            updateTitle.run();
        }
    }

    private void find() {
        replaceDialog.setVisible(false);
        findDialog.setVisible(true);
    }

    private void replace() {
        findDialog.setVisible(false);
        replaceDialog.setVisible(true);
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
     * Opens the file, if it is not opened yet, and moves the cursor to the position.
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
        if (edited) {
            return true;
        }
        if (confirmSave() && editor.openFile(file)) {
            updateTitle.run();
            return true;
        }
        return false;
    }

    public final boolean confirmSave() {
        if (editor.isDirty()) {
            Dialogs.Answer answer = dialogs.ask("File is not saved yet. Do you want to save it?");
            if (answer == Dialogs.Answer.YES) {
                return editor.saveFile();
            } else return answer != Dialogs.Answer.CANCEL;
        }
        return true;
    }

    private JComponent createToolbar(GUI gui) {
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
        addButton(toolbar, find, "Find text...", "find.svg");
        addButton(toolbar, replace, "Find/replace text...", "replace.svg");
        toolbar.separator();
        addButton(toolbar, compile, "Save & Compile source file", "compiler.svg");
        return SwingContent.component(panel);
    }

    /**
     * Adds a button which is enabled together with the action, so that it can share the action with a menu item.
     */
    private static void addButton(Toolbar toolbar, Action action, String text, String icon) {
        Button button = toolbar.button(text, () -> action.actionPerformed(new ActionEvent(
                action, ActionEvent.ACTION_PERFORMED, (String) action.getValue(Action.ACTION_COMMAND_KEY)
        ))).icon(GuiUtils.icon(icon)).enabled(action.isEnabled());
        action.addPropertyChangeListener(e -> button.enabled(action.isEnabled()));
    }
}
