/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.studio;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.debugging.DebuggerState;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.GuiAction;
import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.gui.dialogs.AboutDialog;
import net.emustudio.application.gui.dialogs.ViewComputerDialog;
import net.emustudio.application.gui.editor.TabbedEditor;
import net.emustudio.application.gui.settings.SettingsDialog;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.application.naming.PluginNames;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.settings.WindowOptions;
import net.emustudio.application.ui.swing.SwingIcons;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import org.fife.ui.rtextarea.RTextArea;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class StudioFrame extends JFrame {
    private final static String SOURCE_CODE_EDITOR = "Source code editor";

    private final VirtualComputer computer;
    private final EmulationController emulationController;
    private final DebuggerState debuggerState;
    private final AppSettings appSettings;
    private final Dialogs dialogs;
    private final GUI gui;

    private final String computerTitle;
    private final TabbedEditor editor;
    private final EditorPanel editorPanel;
    private final EmulatorPanel emulatorPanel;
    private final SourceNavigation sourceNavigation;
    private final ProjectActions projects;

    private final JTabbedPane tabbedPane = new JTabbedPane();

    /**
     * @param debuggerState watches, breakpoints and annotations of the user; closed with the window
     * @param gui           windows of the application, e.g. the list of breakpoints
     */
    public StudioFrame(VirtualComputer computer, EmulationController emulationController, AnnotationStore annotations,
                       DebuggingImpl debugging, DebuggerState debuggerState, ProgramLoaders programLoaders,
                       AppSettings appSettings, Dialogs dialogs, GUI gui, Optional<Path> fileName) {
        this.computerTitle = "emuStudio [" + computer.getComputerConfig().getName() + "]";
        this.computer = computer;
        this.emulationController = Objects.requireNonNull(emulationController);
        this.appSettings = Objects.requireNonNull(appSettings);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.gui = Objects.requireNonNull(gui);
        this.debuggerState = Objects.requireNonNull(debuggerState);

        AnnotationOwners owners = new AnnotationOwners(computer);
        this.editor = new TabbedEditor(dialogs, computer.getCompiler().orElse(null));
        editor.configure(appSettings);
        if (computer.getCPU().filter(CPU::isBreakpointSupported).isPresent()) {
            editor.showBreakpoints(annotations, owners);
        }

        this.emulatorPanel = new EmulatorPanel(
                computer, dialogs, gui, emulationController, annotations, debugging, debuggerState, owners,
                this::showSource
        );
        this.projects = new ProjectActions(dialogs, appSettings, editor,
                computer.getCompiler().map(Compiler::getSourceFileTypes).orElseGet(List::of));
        editor.setActiveEditorChanged(this::updateTitle);
        this.editorPanel = new EditorPanel(dialogs, gui, editor, computer, programLoaders, projects);
        this.sourceNavigation = new SourceNavigation(editor, annotations, emulatorPanel::showLocation);
        emulatorPanel.setLocationListener(sourceNavigation::locationSelected);

        initComponents();

        pack();
        setLocationRelativeTo(null);
        projects.reopenLastProject();
        projects.addChangeListener(this::updateTitle);
        fileName.ifPresent(editor::openFile);
        updateTitle();
        editor.grabFocus();
    }

    private void showSource(SourceCodePosition position) {
        tabbedPane.setSelectedComponent(editorPanel);
        editorPanel.showSource(position);
    }

    private void initComponents() {
        setIconImages(SwingIcons.loadForWindow(GuiUtils.windowIcon()));

        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent evt) {
                exit();
            }
        });

        tabbedPane.setFocusable(false);
        tabbedPane.addTab(SOURCE_CODE_EDITOR, editorPanel);
        tabbedPane.addTab("Emulator", emulatorPanel);

        setJMenuBar(createMenuBar());
        add(tabbedPane, BorderLayout.CENTER);
    }

    private JMenuBar createMenuBar() {
        JMenuBar menuBar = new JMenuBar();
        menuBar.add(createMenu("File",
                editorPanel.newFile, editorPanel.openFile, editorPanel.closeTab, null,
                editorPanel.saveFile, editorPanel.saveFileAs, null,
                new GuiAction("Exit", this::exit)
                        .accelerator(KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK).mnemonic(KeyEvent.VK_E)
        ));
        menuBar.add(createEditMenu());
        menuBar.add(createViewMenu());
        menuBar.add(createProjectMenu());
        menuBar.add(createEmulationMenu());
        menuBar.add(createMenu("Help",
                new GuiAction("About...", "favicon.png", this::showAbout)
                        .mnemonic(KeyEvent.VK_A)
        ));
        return menuBar;
    }

    private JMenu createEditMenu() {
        Action redo = editorAction(RTextArea.REDO_ACTION, "redo.svg");
        redo.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(
                KeyEvent.VK_Z, RTextArea.getDefaultModifier() | InputEvent.SHIFT_DOWN_MASK
        ));
        JMenu menu = createMenu("Edit",
                editorAction(RTextArea.UNDO_ACTION, "undo.svg"), redo, null,
                editorAction(RTextArea.CUT_ACTION, "cut.svg"), editorAction(RTextArea.COPY_ACTION, "copy.svg"),
                editorAction(RTextArea.PASTE_ACTION, "paste.svg"), RTextArea.getAction(RTextArea.SELECT_ALL_ACTION), null,
                editorPanel.find, editorPanel.replace, editorPanel.findNext, editorPanel.findPrevious
        );
        editor.extendEditingMenu(menu);
        tabbedPane.addChangeListener(e -> menu.setEnabled(tabbedPane.getSelectedComponent() == editorPanel));
        return menu;
    }

    private JMenu createProjectMenu() {
        JMenu menu = createMenu("Project",
                projects.newProject, projects.openProject, projects.closeProject, null,
                projects.setMain, editorPanel.compile, null
        );
        JCheckBoxMenuItem reopen = new JCheckBoxMenuItem(
                "Reopen last project at startup", appSettings.isLastProjectReopened()
        );
        reopen.addActionListener(e -> appSettings.setLastProjectReopened(reopen.isSelected()));
        menu.add(reopen);
        return menu;
    }

    private JMenu createEmulationMenu() {
        JMenu menu = createMenu("Emulation",
                new GuiAction("View computer...", "computer.svg", this::viewComputer).mnemonic(KeyEvent.VK_V),
                new GuiAction("Settings...", this::showSettings).mnemonic(KeyEvent.VK_S),
                null
        );
        JCheckBoxMenuItem saved = new JCheckBoxMenuItem(
                "Save breakpoints, watches and annotations", appSettings.isDebuggerStateSaved()
        );
        saved.addActionListener(e -> {
            appSettings.setDebuggerStateSaved(saved.isSelected());
            debuggerState.setSaving(saved.isSelected());
        });
        menu.add(saved);
        return menu;
    }

    private JMenu createViewMenu() {
        JMenu theme = new JMenu("Theme");
        ButtonGroup themes = new ButtonGroup();
        for (AppSettings.Theme value : AppSettings.Theme.values()) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(
                    (value == AppSettings.Theme.DARK) ? "Dark" : "Light", appSettings.getTheme() == value
            );
            item.addActionListener(e -> GuiUtils.changeTheme(appSettings, value));
            themes.add(item);
            theme.add(item);
        }
        JMenu view = new JMenu("View");
        view.add(theme);
        return view;
    }

    private static Action editorAction(int action, String icon) {
        Action result = RTextArea.getAction(action);
        result.putValue(Action.SMALL_ICON, SwingIcons.load(GuiUtils.icon(icon)));
        return result;
    }

    /**
     * @param actions actions of menu items; null is a separator
     */
    private static JMenu createMenu(String title, Action... actions) {
        JMenu menu = new JMenu(title);
        for (Action action : actions) {
            if (action == null) {
                menu.addSeparator();
            } else {
                menu.add(action).setToolTipText(null); // Swing annoyingly adds tool tip text to the menu item
            }
        }
        return menu;
    }

    private void exit() {
        if (editorPanel.confirmSave()) {
            debuggerState.close();
            emulationController.close();
            computer.close();
            sourceNavigation.dispose();
            editorPanel.dispose();
            emulatorPanel.dispose();
            dispose();
            System.exit(0);
        }
    }

    private void viewComputer() {
        new ViewComputerDialog(gui, computer, appSettings, dialogs).show();
    }

    private void showAbout() {
        AboutDialog.show(gui, dialogs, computer.getComputerConfig().getName());
    }

    /**
     * Opens settings of all plugins of the computer which declare some or have a window.
     */
    private void showSettings() {
        Map<Long, String> names = PluginNames.of(computer);
        List<SettingsDialog.Plugin> plugins = new ArrayList<>();
        for (VirtualComputer.ComputerPlugin plugin : computer.getPlugins()) {
            PluginDescriptor descriptor = plugin.getDescriptor();
            Optional<WindowOptions> window = Optional.of(plugin.getWindowOptions()).filter(o -> plugin.hasWindow());
            if (!descriptor.getSettings().isEmpty() || window.isPresent()) {
                plugins.add(new SettingsDialog.Plugin(
                        names.get(plugin.getId()),
                        descriptor,
                        new PluginSettingsImpl(
                                descriptor, plugin.getConfig().getPluginSettings(), computer.getComputerConfig(), () -> {
                        }),
                        window
                ));
            }
        }
        if (plugins.isEmpty()) {
            dialogs.showInfo("No plugin of this computer has settings.", "Settings");
        } else {
            new SettingsDialog(gui, plugins, computer.getComputerConfig()::save, dialogs).show();
        }
    }

    private void updateTitle() {
        String title = projects.getProject()
                .map(project -> computerTitle + " \u2014 " + project.getName())
                .orElse(computerTitle);
        setTitle(editor.getCurrentFile()
                .map(file -> title + " \u2014 " + file.getName() + (editor.isDirty() ? "*" : ""))
                .orElse(title));
    }
}
