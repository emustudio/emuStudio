/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.studio;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.GuiAction;
import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.gui.dialogs.AboutDialog;
import net.emustudio.application.gui.dialogs.ViewComputerDialog;
import net.emustudio.application.gui.editor.Editor;
import net.emustudio.application.gui.editor.REditor;
import net.emustudio.application.gui.settings.SettingsDialog;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.PluginSettingsImpl;
import net.emustudio.application.ui.swing.SwingIcons;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.PluginDescriptor;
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
import java.util.Objects;
import java.util.Optional;

public class StudioFrame extends JFrame {
    private final static String SOURCE_CODE_EDITOR = "Source code editor";

    private final VirtualComputer computer;
    private final EmulationController emulationController;
    private final AppSettings appSettings;
    private final Dialogs dialogs;
    private final GUI gui;

    private final Editor editor;
    private final EditorPanel editorPanel;
    private final EmulatorPanel emulatorPanel;

    private final JTabbedPane tabbedPane = new JTabbedPane();

    /**
     * @param gui     windows of the application, e.g. the list of breakpoints
     */
    public StudioFrame(VirtualComputer computer, EmulationController emulationController, AnnotationStore annotations,
                       DebuggingImpl debugging, ProgramLoaders programLoaders, AppSettings appSettings,
                       Dialogs dialogs, GUI gui, Optional<Path> fileName) {
        super("emuStudio [" + computer.getComputerConfig().getName() + "]");
        this.computer = computer;
        this.emulationController = Objects.requireNonNull(emulationController);
        this.appSettings = Objects.requireNonNull(appSettings);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.gui = Objects.requireNonNull(gui);

        AnnotationOwners owners = new AnnotationOwners(computer);
        REditor editor = computer.getCompiler()
                .map(compiler -> new REditor(dialogs, compiler))
                .orElseGet(() -> new REditor(dialogs));
        if (computer.getCPU().filter(CPU::isBreakpointSupported).isPresent()) {
            editor.showBreakpoints(annotations, owners);
        }
        this.editor = editor;

        this.emulatorPanel = new EmulatorPanel(
                computer, dialogs, gui, emulationController, annotations, debugging, owners,
                this::showSource
        );
        this.editorPanel = new EditorPanel(
                this, dialogs, gui, editor, computer, programLoaders, this::updateTitleOfSourceCodePanel
        );

        initComponents();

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

    private void showSource(SourceCodePosition position) {
        tabbedPane.setSelectedComponent(editorPanel);
        editorPanel.showSource(position);
    }

    private void resizeComponents() {
        editorPanel.resizeComponents(getHeight());
    }

    private void initComponents() {
        setIconImages(SwingIcons.loadForWindow(GuiUtils.windowIcon()));

        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);

        getRootPane().registerKeyboardAction(
                e -> editor.clearMarkedOccurences(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW
        );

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
                editorPanel.newFile, editorPanel.openFile, null,
                editorPanel.saveFile, editorPanel.saveFileAs, null,
                new GuiAction("Exit", this::exit)
                        .accelerator(KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK).mnemonic(KeyEvent.VK_E)
        ));
        menuBar.add(createMenu("Edit",
                editorAction(RTextArea.UNDO_ACTION, "undo.svg"), editorAction(RTextArea.REDO_ACTION, "redo.svg"), null,
                editorAction(RTextArea.CUT_ACTION, "cut.svg"), editorAction(RTextArea.COPY_ACTION, "copy.svg"),
                editorAction(RTextArea.PASTE_ACTION, "paste.svg"), null,
                editorPanel.find, editorPanel.replace, editorPanel.findNext, editorPanel.findPrevious
        ));
        menuBar.add(createViewMenu());
        menuBar.add(createMenu("Project",
                editorPanel.compile, new GuiAction("View computer...", "computer.svg", this::viewComputer).mnemonic(KeyEvent.VK_V)
        ));
        menuBar.add(createMenu("Emulation",
                new GuiAction("Settings...", this::showSettings).mnemonic(KeyEvent.VK_S)
        ));
        menuBar.add(createMenu("Help",
                new GuiAction("About...", "favicon.png", () -> AboutDialog.show(gui))
                        .mnemonic(KeyEvent.VK_A)
        ));
        return menuBar;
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
            emulationController.close();
            computer.close();
            editorPanel.dispose();
            emulatorPanel.dispose();
            dispose();
            System.exit(0);
        }
    }

    private void viewComputer() {
        new ViewComputerDialog(gui, computer, appSettings, dialogs).show();
    }

    /**
     * Opens settings of all plugins of the computer which declare some.
     */
    private void showSettings() {
        List<SettingsDialog.Plugin> plugins = new ArrayList<>();
        for (VirtualComputer.ComputerPlugin plugin : computer.getPlugins()) {
            PluginDescriptor descriptor = plugin.getDescriptor();
            if (!descriptor.getSettings().isEmpty()) {
                plugins.add(new SettingsDialog.Plugin(
                        typeName(descriptor.getType()) + ": " + plugin.getConfig().getPluginName(),
                        descriptor,
                        new PluginSettingsImpl(
                                descriptor, plugin.getConfig().getPluginSettings(), computer.getComputerConfig(), () -> {
                        })
                ));
            }
        }
        if (plugins.isEmpty()) {
            dialogs.showInfo("No plugin of this computer has settings.", "Settings");
        } else {
            new SettingsDialog(gui, plugins, computer.getComputerConfig()::save, dialogs).show();
        }
    }

    private static String typeName(PluginDescriptor.Type type) {
        switch (type) {
            case COMPILER:
                return "Compiler";
            case CPU:
                return "CPU";
            case MEMORY:
                return "Memory";
            default:
                return "Device";
        }
    }

    private void updateTitleOfSourceCodePanel() {
        editor.getCurrentFile().ifPresentOrElse(
                file -> tabbedPane.setTitleAt(0, file.getName()),
                () -> tabbedPane.setTitleAt(0, SOURCE_CODE_EDITOR)
        );
    }
}
