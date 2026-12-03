/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.actions.AboutAction;
import net.emustudio.application.gui.actions.CompilerSettingsAction;
import net.emustudio.application.gui.actions.ExitAction;
import net.emustudio.application.gui.actions.ViewComputerAction;
import net.emustudio.application.gui.actions.editor.FindNextAction;
import net.emustudio.application.gui.actions.editor.FindPreviousAction;
import net.emustudio.application.gui.actions.editor.CloseTabAction;
import net.emustudio.application.gui.actions.editor.SaveFileAsAction;
import net.emustudio.application.gui.debugger.DebugTableModel;
import net.emustudio.application.gui.editor.TabbedEditor;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import org.fife.ui.rtextarea.RTextArea;

import javax.swing.*;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.event.*;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

import static net.emustudio.application.gui.framework.EmuStudioGui.loadIcon;


public class StudioFrame extends JFrame {
    private final static String SOURCE_CODE_EDITOR = "Source code editor";

    private final EmuStudioGui gui;
    private final Dialogs dialogs;
    private final TabbedEditor editor;
    private final String computerTitle;

    private final EditorPanel editorPanel;
    private final EmulatorPanel emulatorPanel;
    private final SourceNavigation sourceNavigation;

    private final SaveFileAsAction saveFileAsAction;
    private final CloseTabAction closeTabAction;
    private final FindNextAction findNextAction;
    private final FindPreviousAction findPreviousAction;
    private final ExitAction exitAction;

    private final ViewComputerAction viewComputerAction;
    private final CompilerSettingsAction compilerSettingsAction;
    private final AboutAction aboutAction;

    private final JTabbedPane tabbedPane = new JTabbedPane();


    public StudioFrame(VirtualComputer computer, AppSettings appSettings, Dialogs dialogs,
                       MemoryContext<?> memoryContext, Path fileName, EmuStudioGui gui) {
        Objects.requireNonNull(computer);
        this.gui = Objects.requireNonNull(gui);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.computerTitle = "emuStudio [" + computer.getComputerConfig().getName() + "]";

        this.editor = new TabbedEditor(
                dialogs,
                computer.getCompiler().orElse(null)
        );
        this.editor.configure(appSettings);
        this.editor.setActiveEditorChanged(this::updateWindowTitle);

        EmulationController emulationController = computer.getExecution().orElse(null);
        DebugTableModel debugTableModel = new DebugTableModel();
        computer.getCPU().ifPresent(cpu ->
                debugTableModel.setCPU(cpu, computer.getExecution().orElseThrow().cpuContext()));

        this.emulatorPanel = new EmulatorPanel(
                this, computer, debugTableModel, dialogs, emulationController, memoryContext,
                this::navigateToSource, gui
        );
        this.editorPanel = new EditorPanel(
                this, dialogs, editor, computer, this::updateWindowTitle, emulatorPanel::getRunState,
                position -> navigateToSource(position, true), gui
        );
        this.sourceNavigation = emulatorPanel.getDebuggerPanel()
                .flatMap(panel -> computer.getDebugger().map(session ->
                        new SourceNavigation(session, editor, panel)))
                .orElse(null);
        if (sourceNavigation != null) {
            editorPanel.getCompileAction().setCompilationFinished(sourceNavigation::compilationFinished);
        }

        this.saveFileAsAction = new SaveFileAsAction(editor, this::updateWindowTitle);
        this.closeTabAction = new CloseTabAction(editor, this::updateWindowTitle);
        this.findNextAction = new FindNextAction(editor, dialogs, editorPanel.getFindAction());
        this.findPreviousAction = new FindPreviousAction(editor, dialogs, editorPanel.getFindAction());
        this.exitAction = new ExitAction(this, this::confirmSaveBeforeExit, emulationController, computer, this::formWindowClosing);

        this.viewComputerAction = new ViewComputerAction(this, computer, dialogs, appSettings, gui);
        this.compilerSettingsAction = new CompilerSettingsAction(this, computer);
        this.aboutAction = new AboutAction(this, gui);

        initComponents(appSettings);
        GUI.relayoutOnShow(this);

        setTitle(computerTitle);

        pack();
        setLocationRelativeTo(null);
        resizeComponents();

        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                resizeComponents();
            }
        });
        if (fileName != null) {
            editor.openFile(fileName);
        }
        updateWindowTitle();
        editor.grabFocus();
    }

    @Override
    public void paint(Graphics graphics) {
        Insets insets = getInsets();
        JRootPane root = getRootPane();
        // Native mapping can correct decoration insets after the showing notification.
        if (root.getX() != insets.left || root.getY() != insets.top
                || root.getWidth() != getWidth() - insets.left - insets.right
                || root.getHeight() != getHeight() - insets.top - insets.bottom) {
            invalidate();
            validate();
        }
        super.paint(graphics);
    }

    private void resizeComponents() {
        int height = getHeight();
        editorPanel.resizeComponents(height);
        if (emulatorPanel.isShowing()) emulatorPanel.resizeComponents(height);
    }

    private void initComponents(AppSettings appSettings) {
        String windowIcon = System.getProperty("os.name", "").startsWith("Windows") ? "logo.png" : "favicon.png";
        setIconImage(Optional.ofNullable(loadIcon("/net/emustudio/application/gui/icons/" + windowIcon))
                .filter(ImageIcon.class::isInstance)
                .map(ImageIcon.class::cast)
                .map(ImageIcon::getImage)
                .orElse(null));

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
        tabbedPane.addChangeListener(event -> {
            if (tabbedPane.getSelectedComponent() == emulatorPanel)
                emulatorPanel.getDebuggerPanel().ifPresent(panel -> panel.showInstructions());
        });

        JMenuBar mainMenu = setupMainMenu(appSettings);
        setJMenuBar(mainMenu);

        getContentPane().setLayout(new net.miginfocom.swing.MigLayout("insets 0, fill", "[grow]", "[grow]"));
        getContentPane().add(tabbedPane, "grow");
    }

    private JMenuBar setupMainMenu(AppSettings appSettings) {
        JMenuBar mainMenuBar = new JMenuBar();
        JMenu mnuFile = new JMenu();
        JMenu mnuEdit = new JMenu();
        JMenu mnuProject = new JMenu();
        JMenu mnuHelp = new JMenu();

        mnuFile.setText("File");
        mnuFile.add(new JMenuItem(editorPanel.getNewFileAction()));
        mnuFile.add(new JMenuItem(editorPanel.getOpenFileAction()));
        mnuFile.add(closeTabAction);
        mnuFile.addSeparator();
        mnuFile.add(new JMenuItem(editorPanel.getSaveFileAction()));
        mnuFile.add(saveFileAsAction);
        mnuFile.addSeparator();
        mnuFile.add(new JMenuItem(exitAction));
        mainMenuBar.add(mnuFile);

        mnuEdit.setText("Edit");
        mnuEdit.add(new JMenuItem(RTextArea.getAction(RTextArea.UNDO_ACTION)));
        Action redo = RTextArea.getAction(RTextArea.REDO_ACTION);
        redo.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(KeyEvent.VK_Z,
                RTextArea.getDefaultModifier() | KeyEvent.SHIFT_DOWN_MASK));
        mnuEdit.add(new JMenuItem(redo));
        mnuEdit.addSeparator();
        mnuEdit.add(new JMenuItem(RTextArea.getAction(RTextArea.CUT_ACTION)));
        mnuEdit.add(new JMenuItem(RTextArea.getAction(RTextArea.COPY_ACTION)));
        mnuEdit.add(new JMenuItem(RTextArea.getAction(RTextArea.PASTE_ACTION)));
        mnuEdit.add(new JMenuItem(RTextArea.getAction(RTextArea.SELECT_ALL_ACTION)));
        mnuEdit.addSeparator();
        mnuEdit.add(new JMenuItem(editorPanel.getFindAction()));
        mnuEdit.add(new JMenuItem(editorPanel.getReplaceAction()));
        mnuEdit.add(new JMenuItem(findNextAction));
        mnuEdit.add(new JMenuItem(findPreviousAction));
        editor.extendEditingMenu(mnuEdit);
        mnuEdit.setEnabled(tabbedPane.getSelectedComponent() == editorPanel);
        tabbedPane.addChangeListener(event ->
                mnuEdit.setEnabled(tabbedPane.getSelectedComponent() == editorPanel));
        mainMenuBar.add(mnuEdit);

        JMenu viewMenu = new JMenu("View");
        JMenu themeMenu = new JMenu("Theme");
        ButtonGroup themes = new ButtonGroup();
        JRadioButtonMenuItem light = themeItem("Light", AppSettings.Theme.LIGHT, appSettings);
        JRadioButtonMenuItem dark = themeItem("Dark", AppSettings.Theme.DARK, appSettings);
        themes.add(light);
        themes.add(dark);
        themeMenu.add(light);
        themeMenu.add(dark);
        viewMenu.add(themeMenu);
        mainMenuBar.add(viewMenu);

        mnuProject.setText("Project");
        mnuProject.add(new JMenuItem(editorPanel.getCompileAction()));
        mnuProject.add(new JMenuItem(viewComputerAction));
        mnuProject.add(new JMenuItem(compilerSettingsAction));
        mainMenuBar.add(mnuProject);

        mnuHelp.setText("Help");
        mnuHelp.add(new JMenuItem(aboutAction));
        mainMenuBar.add(mnuHelp);
        return mainMenuBar;
    }

    private JRadioButtonMenuItem themeItem(String label, AppSettings.Theme theme, AppSettings appSettings) {
        JRadioButtonMenuItem item = new JRadioButtonMenuItem(label, gui.getCurrentTheme() == theme);
        item.addActionListener(event -> {
            appSettings.setTheme(theme);
            gui.setTheme(appSettings);
        });
        return item;
    }

    boolean confirmSaveBeforeExit() {
        return editorPanel.confirmSave();
    }

    private void formWindowClosing() {
        emulatorPanel.close();
        editorPanel.dispose();
        dispose();
    }

    @Override public void dispose() {
        if (sourceNavigation != null) sourceNavigation.close();
        super.dispose();
    }

    private void updateWindowTitle() {
        setTitle(editor.getCurrentFile()
                .map(file -> computerTitle + " — " + file.getName() + (editor.isDirty() ? "*" : ""))
                .orElse(computerTitle));
    }

    private void navigateToSource(SourceCodePosition position) {
        navigateToSource(position, false);
    }

    private void navigateToSource(SourceCodePosition position, boolean compilerPosition) {
        try {
            Path sourceFile = Path.of(position.fileName).toAbsolutePath().normalize();
            boolean currentFile = editor.getCurrentFile()
                    .map(file -> file.toPath().toAbsolutePath().normalize())
                    .filter(sourceFile::equals)
                    .isPresent();
            if (!currentFile && !editor.openFile(sourceFile)) {
                return;
            }

            updateWindowTitle();
            tabbedPane.setSelectedIndex(0);
            if (compilerPosition) editor.setCompilerPosition(position);
            else editor.setPosition(position);
            editor.grabFocus();
        } catch (InvalidPathException e) {
            dialogs.showError("Could not open source file: " + position.fileName, "Error");
        }
    }
}
