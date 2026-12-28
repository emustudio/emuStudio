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

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.AnnotationOwners;
import net.emustudio.application.gui.actions.AboutAction;
import net.emustudio.application.gui.actions.ExitAction;
import net.emustudio.application.gui.actions.SettingsAction;
import net.emustudio.application.gui.actions.ViewComputerAction;
import net.emustudio.application.gui.actions.editor.FindNextAction;
import net.emustudio.application.gui.actions.editor.FindPreviousAction;
import net.emustudio.application.gui.actions.editor.SaveFileAsAction;
import net.emustudio.application.gui.editor.Editor;
import net.emustudio.application.gui.editor.REditor;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.application.gui.ExtendedDialogs;
import net.emustudio.emulib.plugin.cpu.CPU;
import org.fife.ui.rtextarea.RTextArea;

import javax.swing.*;
import java.awt.event.*;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

public class StudioFrame extends JFrame {
    private final static String SOURCE_CODE_EDITOR = "Source code editor";

    private final Editor editor;

    private final EditorPanel editorPanel;
    private final EmulatorPanel emulatorPanel;

    private final SaveFileAsAction saveFileAsAction;
    private final FindNextAction findNextAction;
    private final FindPreviousAction findPreviousAction;
    private final ExitAction exitAction;

    private final ViewComputerAction viewComputerAction;
    private final SettingsAction settingsAction;
    private final AboutAction aboutAction;

    private final JTabbedPane tabbedPane = new JTabbedPane();


    public StudioFrame(VirtualComputer computer, EmulationController emulationController, AnnotationStore annotations,
                       DebuggingImpl debugging, ProgramLoaders programLoaders, AppSettings appSettings,
                       ExtendedDialogs dialogs, Optional<Path> fileName) {
        Objects.requireNonNull(computer);

        AnnotationOwners owners = new AnnotationOwners(computer);
        REditor editor = computer.getCompiler()
                .map(compiler -> new REditor(dialogs, compiler))
                .orElse(new REditor(dialogs));
        if (computer.getCPU().filter(CPU::isBreakpointSupported).isPresent()) {
            editor.showBreakpoints(annotations, owners);
        }
        this.editor = editor;

        this.emulatorPanel = new EmulatorPanel(
                computer, dialogs, emulationController, annotations, debugging, owners
        );
        this.editorPanel = new EditorPanel(
                this, dialogs, editor, computer, programLoaders, this::updateTitleOfSourceCodePanel
        );

        this.saveFileAsAction = new SaveFileAsAction(editor, this::updateTitleOfSourceCodePanel);
        this.findNextAction = new FindNextAction(editor, dialogs, editorPanel.getFindAction());
        this.findPreviousAction = new FindPreviousAction(editor, dialogs, editorPanel.getFindAction());
        this.exitAction = new ExitAction(editorPanel::confirmSave, emulationController, computer, this::formWindowClosing);

        this.viewComputerAction = new ViewComputerAction(this, computer, dialogs, appSettings);
        this.settingsAction = new SettingsAction(this, computer, dialogs);
        this.aboutAction = new AboutAction(this);

        initComponents();

        this.setTitle("emuStudio [" + computer.getComputerConfig().getName() + "]");

        pack();
        setLocationRelativeTo(null);
        resizeComponents();

        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                resizeComponents();
            }
        });
        fileName.ifPresent(editor::openFile);
        updateTitleOfSourceCodePanel();
        editor.grabFocus();
    }

    private static JMenuItem createMenuItem(Action action) {
        JMenuItem item = new JMenuItem(action);
        item.setToolTipText(null); // Swing annoyingly adds tool tip text to the menu item
        return item;
    }

    private void resizeComponents() {
        int height = getHeight();
        editorPanel.resizeComponents(height);
        emulatorPanel.resizeComponents(height);
    }

    private void initComponents() {
        setIconImage(new ImageIcon(getClass().getResource("/net/emustudio/application/gui/favicon16.png")).getImage());

        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);

        getRootPane().registerKeyboardAction(
                e -> editor.clearMarkedOccurences(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW
        );

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent evt) {
                exitAction.actionPerformed(new ActionEvent(evt.getSource(), evt.getID(), evt.paramString()));
            }
        });

        tabbedPane.setFocusable(false);
        tabbedPane.addTab(SOURCE_CODE_EDITOR, editorPanel);
        tabbedPane.addTab("Emulator", emulatorPanel);

        JMenuBar mainMenu = setupMainMenu();
        setJMenuBar(mainMenu);

        GroupLayout layout = new GroupLayout(getContentPane());
        getContentPane().setLayout(layout);
        layout.setHorizontalGroup(
                layout.createParallelGroup(GroupLayout.Alignment.LEADING).addComponent(tabbedPane, GroupLayout.DEFAULT_SIZE,
                        GroupLayout.PREFERRED_SIZE, Short.MAX_VALUE));
        layout.setVerticalGroup(
                layout.createParallelGroup(GroupLayout.Alignment.LEADING).addComponent(tabbedPane, GroupLayout.DEFAULT_SIZE,
                        GroupLayout.PREFERRED_SIZE, Short.MAX_VALUE));
    }

    private JMenuBar setupMainMenu() {
        JMenuBar mainMenuBar = new JMenuBar();
        JMenu mnuFile = new JMenu();
        JMenu mnuEdit = new JMenu();
        JMenu mnuProject = new JMenu();
        JMenu mnuEmulation = new JMenu();
        JMenu mnuHelp = new JMenu();

        mnuFile.setText("File");
        mnuFile.add(createMenuItem(editorPanel.getNewFileAction()));
        mnuFile.add(createMenuItem(editorPanel.getOpenFileAction()));
        mnuFile.addSeparator();
        mnuFile.add(createMenuItem(editorPanel.getSaveFileAction()));
        mnuFile.add(saveFileAsAction);
        mnuFile.addSeparator();
        mnuFile.add(createMenuItem(exitAction));
        mainMenuBar.add(mnuFile);

        mnuEdit.setText("Edit");
        mnuEdit.add(createMenuItem(RTextArea.getAction(RTextArea.UNDO_ACTION)));
        mnuEdit.add(createMenuItem(RTextArea.getAction(RTextArea.REDO_ACTION)));
        mnuEdit.addSeparator();
        mnuEdit.add(createMenuItem(RTextArea.getAction(RTextArea.CUT_ACTION)));
        mnuEdit.add(createMenuItem(RTextArea.getAction(RTextArea.COPY_ACTION)));
        mnuEdit.add(createMenuItem(RTextArea.getAction(RTextArea.PASTE_ACTION)));
        mnuEdit.addSeparator();
        mnuEdit.add(createMenuItem(editorPanel.getFindAction()));
        mnuEdit.add(createMenuItem(editorPanel.getReplaceAction()));
        mnuEdit.add(createMenuItem(findNextAction));
        mnuEdit.add(createMenuItem(findPreviousAction));
        mainMenuBar.add(mnuEdit);

        mnuProject.setText("Project");
        mnuProject.add(createMenuItem(editorPanel.getCompileAction()));
        mnuProject.add(createMenuItem(viewComputerAction));
        mainMenuBar.add(mnuProject);

        mnuEmulation.setText("Emulation");
        mnuEmulation.add(createMenuItem(settingsAction));
        mainMenuBar.add(mnuEmulation);

        mnuHelp.setText("Help");
        mnuHelp.add(createMenuItem(aboutAction));
        mainMenuBar.add(mnuHelp);
        return mainMenuBar;
    }

    private void formWindowClosing() {
        editorPanel.dispose();
        emulatorPanel.dispose();
        dispose();
    }

    private void updateTitleOfSourceCodePanel() {
        editor.getCurrentFile().ifPresentOrElse(
                file -> tabbedPane.setTitleAt(0, file.getName()),
                () -> tabbedPane.setTitleAt(0, SOURCE_CODE_EDITOR)
        );
    }
}
