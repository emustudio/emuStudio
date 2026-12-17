/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import net.emustudio.application.gui.editor.EditorPanel;
import net.emustudio.application.gui.debugger.EmulatorPanel;
import net.emustudio.application.compilation.CompilerSession;
import net.emustudio.application.emulation.EmulationController;
import com.formdev.flatlaf.FlatLaf;
import net.emustudio.application.gui.dialogs.AboutDialog;
import net.emustudio.application.gui.dialogs.ViewComputerDialog;
import net.emustudio.application.gui.debugger.DebugTableModel;
import net.emustudio.application.gui.editor.TabbedEditor;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import org.fife.ui.rtextarea.RTextArea;

import javax.swing.*;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.event.*;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;


public class StudioFrame extends JFrame {
    private final static String SOURCE_CODE_EDITOR = "Source code editor";

    private final EmuStudioGui gui;
    private final Dialogs dialogs;
    private final TabbedEditor editor;
    private final String computerTitle;

    private final EditorPanel editorPanel;
    private final EmulatorPanel emulatorPanel;
    private final SourceNavigation sourceNavigation;

    private final ExitAction exitAction;

    private final Action viewComputerAction;
    private final Action compilerSettingsAction;
    private final Action aboutAction;

    private final JTabbedPane tabbedPane = new JTabbedPane();


    public StudioFrame(VirtualComputer computer, EmulationController emulation, CompilerSession compilation,
                       AppSettings appSettings, Dialogs dialogs, MemoryContext<?> memoryContext, Path fileName,
                       EmuStudioGui gui) {
        Objects.requireNonNull(computer);
        Objects.requireNonNull(emulation);
        Objects.requireNonNull(compilation);
        this.gui = Objects.requireNonNull(gui);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.computerTitle = "emuStudio [" + computer.getComputerConfig().getName() + "]";

        this.editor = new TabbedEditor(
                dialogs,
                computer.getCompiler().orElse(null)
        );
        this.editor.configure(appSettings);
        this.editor.setActiveEditorChanged(this::updateWindowTitle);

        DebugTableModel debugTableModel = new DebugTableModel();
        computer.getCPU().ifPresent(cpu -> debugTableModel.setCPU(cpu, emulation.cpuContext()));

        this.emulatorPanel = new EmulatorPanel(
                this, computer, debugTableModel, dialogs, emulation, memoryContext,
                this::navigateToSource, gui
        );
        this.editorPanel = new EditorPanel(
                dialogs, editor, compilation, emulation, this::updateWindowTitle,
                this::navigateToSource, gui
        );
        this.sourceNavigation = emulatorPanel.getDebuggerPanel()
                .flatMap(panel -> emulation.getDebugger().map(session ->
                        new SourceNavigation(session, editor, panel)))
                .orElse(null);
        if (sourceNavigation != null) {
            editorPanel.getCompileAction().setProgramLoaded(sourceNavigation::programLoaded);
        }

        Runnable closeMachine = () -> closeMachine(compilation, emulation, computer);
        this.exitAction = new ExitAction(this, this::confirmSaveBeforeExit, emulation, closeMachine, this::formWindowClosing);

        this.viewComputerAction = viewComputerAction(this, computer, dialogs, appSettings, gui);
        this.compilerSettingsAction = compilerSettingsAction(this, computer);
        this.aboutAction = aboutAction(this, gui);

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

    static Action viewComputerAction(JFrame parent, VirtualComputer computer, Dialogs dialogs, AppSettings appSettings,
                                     EmuStudioGui gui) {
        Objects.requireNonNull(parent);
        Objects.requireNonNull(computer);
        Objects.requireNonNull(dialogs);
        Objects.requireNonNull(appSettings);
        Objects.requireNonNull(gui);
        Action action = EmuStudioGui.action("View computer...", null, null,
                e -> new ViewComputerDialog(parent, computer, appSettings, dialogs, gui).setVisible(true));
        action.putValue(Action.MNEMONIC_KEY, KeyEvent.VK_V);
        return action;
    }

    static Action compilerSettingsAction(JFrame parent, VirtualComputer computer) {
        Objects.requireNonNull(parent);
        Action action = EmuStudioGui.action("Compiler settings...", null, null, e -> computer.getCompiler()
                .filter(Compiler::isShowSettingsSupported)
                .ifPresent(compiler -> compiler.showSettings(parent)));
        action.putValue(Action.MNEMONIC_KEY, KeyEvent.VK_S);
        action.setEnabled(computer.getCompiler().filter(Compiler::isShowSettingsSupported).isPresent());
        return action;
    }

    static Action aboutAction(JFrame parent, EmuStudioGui gui) {
        Objects.requireNonNull(parent);
        Objects.requireNonNull(gui);
        Action action = EmuStudioGui.action("About...", null, null, e -> new AboutDialog(parent, gui).setVisible(true));
        Icon darkIcon = EmuStudioGui.loadIcon("/net/emustudio/application/gui/icons/favicon.png");
        Icon lightIcon = EmuStudioGui.loadIcon("/net/emustudio/application/gui/icons/favicon-light.png");
        action.putValue(Action.SMALL_ICON, new Icon() {
            @Override
            public void paintIcon(Component component, Graphics graphics, int x, int y) {
                (FlatLaf.isLafDark() ? darkIcon : lightIcon).paintIcon(component, graphics, x, y);
            }

            @Override
            public int getIconWidth() {
                return darkIcon.getIconWidth();
            }

            @Override
            public int getIconHeight() {
                return darkIcon.getIconHeight();
            }
        });
        action.putValue(Action.MNEMONIC_KEY, KeyEvent.VK_A);
        return action;
    }

    /** Attempts every close so a failed debugger cleanup does not leave plugins open. */
    static void closeMachine(CompilerSession compilation, EmulationController emulation, VirtualComputer computer) {
        RuntimeException failure = null;
        for (Runnable close : List.<Runnable>of(compilation::close, emulation::close, computer::close)) {
            try {
                close.run();
            } catch (RuntimeException e) {
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
            }
        }
        if (failure != null) throw failure;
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
        editorPanel.resizeComponents();
        if (emulatorPanel.isShowing()) emulatorPanel.resizeComponents(getHeight());
    }

    private void initComponents(AppSettings appSettings) {
        gui.setWindowIcon(this);

        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);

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
        mnuFile.add(editorPanel.getCloseTabAction());
        mnuFile.addSeparator();
        mnuFile.add(new JMenuItem(editorPanel.getSaveFileAction()));
        mnuFile.add(editorPanel.getSaveFileAsAction());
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
        mnuEdit.add(new JMenuItem(editorPanel.getFindNextAction()));
        mnuEdit.add(new JMenuItem(editorPanel.getFindPreviousAction()));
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
            editor.setPosition(position);
            editor.grabFocus();
        } catch (InvalidPathException e) {
            dialogs.showError("Could not open source file: " + position.fileName, "Error");
        }
    }
}
