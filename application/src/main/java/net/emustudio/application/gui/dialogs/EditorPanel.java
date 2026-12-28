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
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.gui.actions.CompileAction;
import net.emustudio.application.gui.actions.editor.*;
import net.emustudio.application.gui.editor.CompilerOutputPanel;
import net.emustudio.application.gui.editor.Editor;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.application.gui.ExtendedDialogs;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.application.gui.ToolbarButton;
import org.fife.rsta.ui.search.FindDialog;
import org.fife.rsta.ui.search.ReplaceDialog;
import org.fife.ui.rtextarea.RTextArea;

import javax.swing.*;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

public class EditorPanel extends JPanel {
    private final static int MIN_COMPILER_OUTPUT_HEIGHT = 200;
    private final static double GOLDEN_RATIO = 1.6180339887;

    private final Editor editor;
    private final ExtendedDialogs dialogs;
    private final Runnable updateTitle;
    private final CompilerOutputPanel compilerOutput;

    private final FindAction findAction;
    private final ReplaceAction replaceAction;
    private final SaveFileAction saveFileAction;
    private final NewFileAction newFileAction;
    private final OpenFileAction openFileAction;
    private final CompileAction compileAction;

    private final ReplaceDialog replaceDialog;
    private final FindDialog findDialog;

    private final JSplitPane splitSource = new JSplitPane();

    public EditorPanel(JFrame parent, ExtendedDialogs dialogs, Editor editor, VirtualComputer computer,
                       ProgramLoaders programLoaders, Runnable updateTitle) {

        this.editor = Objects.requireNonNull(editor);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.updateTitle = Objects.requireNonNull(updateTitle);

        this.replaceDialog = new ReplaceDialog(parent, editor);
        this.findDialog = new FindDialog(parent, editor);

        this.compilerOutput = new CompilerOutputPanel(this::showSource);
        editor.setIncludeOpener(this::openInclude);

        this.saveFileAction = new SaveFileAction(editor, updateTitle);
        this.findAction = new FindAction(findDialog, replaceDialog);
        this.replaceAction = new ReplaceAction(findDialog, replaceDialog);
        this.newFileAction = new NewFileAction(this::confirmSave, editor, updateTitle);
        this.openFileAction = new OpenFileAction(this::confirmSave, editor, updateTitle);
        this.compileAction = new CompileAction(
                computer, programLoaders, dialogs, editor, compilerOutput, updateTitle
        );

        splitSource.setBorder(null);
        splitSource.setOrientation(JSplitPane.VERTICAL_SPLIT);
        splitSource.setOneTouchExpandable(true);
        splitSource.setLeftComponent(editor.getView());
        splitSource.setRightComponent(compilerOutput);

        JToolBar mainToolBar = setupMainToolbar();
        mainToolBar.setRollover(true);

        GroupLayout panelSourceLayout = new GroupLayout(this);
        setLayout(panelSourceLayout);
        panelSourceLayout.setHorizontalGroup(
                panelSourceLayout.createParallelGroup(GroupLayout.Alignment.LEADING)
                        .addComponent(mainToolBar)
                        .addGroup(
                                panelSourceLayout
                                        .createSequentialGroup()
                                        .addContainerGap()
                                        .addComponent(splitSource)
                                        .addContainerGap()
                        )
        );
        panelSourceLayout.setVerticalGroup(
                panelSourceLayout
                        .createSequentialGroup()
                        .addComponent(mainToolBar, GroupLayout.PREFERRED_SIZE, GroupLayout.PREFERRED_SIZE, GroupLayout.PREFERRED_SIZE)
                        .addComponent(splitSource, 10, GroupLayout.PREFERRED_SIZE, Short.MAX_VALUE)
                        .addContainerGap()
        );
    }

    public void resizeComponents(int height) {
        int newHeight = (int) (((double) height) / GOLDEN_RATIO);

        if (height - newHeight < MIN_COMPILER_OUTPUT_HEIGHT) {
            splitSource.setDividerLocation(height - MIN_COMPILER_OUTPUT_HEIGHT);
        } else {
            splitSource.setDividerLocation(newHeight);
        }
    }

    public Action getFindAction() {
        return findAction;
    }

    public ReplaceAction getReplaceAction() {
        return replaceAction;
    }

    public SaveFileAction getSaveFileAction() {
        return saveFileAction;
    }

    public NewFileAction getNewFileAction() {
        return newFileAction;
    }

    public OpenFileAction getOpenFileAction() {
        return openFileAction;
    }

    public CompileAction getCompileAction() {
        return compileAction;
    }

    public void dispose() {
        findDialog.dispose();
        replaceDialog.dispose();
        compilerOutput.dispose();
    }

    private void showSource(SourceCodePosition position) {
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

    private JToolBar setupMainToolbar() {
        JToolBar mainToolBar = new JToolBar();

        mainToolBar.setFloatable(false);
        mainToolBar.setBorderPainted(false);
        mainToolBar.setRollover(true);

        mainToolBar.add(new ToolbarButton(newFileAction));
        mainToolBar.add(new ToolbarButton(openFileAction));
        mainToolBar.add(new ToolbarButton(saveFileAction));
        mainToolBar.addSeparator();
        mainToolBar.add(new ToolbarButton(
                RTextArea.getAction(RTextArea.UNDO_ACTION),
                "/net/emustudio/application/gui/dialogs/edit-undo.png",
                "Undo"
        ));
        mainToolBar.add(new ToolbarButton(RTextArea.getAction(RTextArea.REDO_ACTION),
                "/net/emustudio/application/gui/dialogs/edit-redo.png",
                "Redo"
        ));
        mainToolBar.addSeparator();
        mainToolBar.add(new ToolbarButton(
                RTextArea.getAction(RTextArea.CUT_ACTION),
                "/net/emustudio/application/gui/dialogs/edit-cut.png",
                "Cut selection"
        ));
        mainToolBar.add(new ToolbarButton(
                RTextArea.getAction(RTextArea.COPY_ACTION),
                "/net/emustudio/application/gui/dialogs/edit-copy.png",
                "Copy selection"
        ));
        mainToolBar.add(new ToolbarButton(
                RTextArea.getAction(RTextArea.PASTE_ACTION),
                "/net/emustudio/application/gui/dialogs/edit-paste.png",
                "Paste from clipboard"
        ));
        mainToolBar.addSeparator();
        mainToolBar.add(new ToolbarButton(findAction));
        mainToolBar.add(new ToolbarButton(replaceAction));
        mainToolBar.addSeparator();
        mainToolBar.add(new ToolbarButton(compileAction));

        return mainToolBar;
    }
}
