/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.GuiAction;
import net.emustudio.application.gui.ToolbarButton;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.SchemaPreviewPanel;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.ui.ExtendedDialogs;
import net.emustudio.emulib.emulation.Unchecked;
import net.emustudio.emulib.ui.Dialogs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

public class OpenComputerDialog extends JDialog {
    private final static Logger LOGGER = LoggerFactory.getLogger(OpenComputerDialog.class);

    private final AppSettings appSettings;
    private final ExtendedDialogs dialogs;
    private final Consumer<ComputerConfig> selectComputer;
    private final SchemaPreviewPanel preview;
    private final JList<ComputerConfig> lstConfig = new JList<>();

    public OpenComputerDialog(AppSettings appSettings, ExtendedDialogs dialogs,
                              Consumer<ComputerConfig> selectComputer) {
        this.appSettings = Objects.requireNonNull(appSettings);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.selectComputer = Objects.requireNonNull(selectComputer);
        this.preview = new SchemaPreviewPanel(null, dialogs);

        setTitle("emuStudio - Open virtual computer");
        setModal(true);
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        initComponents();
        update();
        pack();
        setLocationRelativeTo(null);
    }

    private void initComponents() {
        getRootPane().registerKeyboardAction(
                e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW
        );

        lstConfig.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    openComputer();
                }
            }
        });
        lstConfig.addListSelectionListener(e -> showPreview());
        lstConfig.registerKeyboardAction(
                e -> openComputer(), KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), JComponent.WHEN_IN_FOCUSED_WINDOW
        );

        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.setRollover(true);
        toolbar.add(createButton("Create new computer...", "list-add.png", this::createComputer));
        toolbar.add(createButton("Delete computer", "list-remove.png", this::deleteComputer));
        toolbar.add(createButton("Edit computer...", "computer.png", this::editComputer));
        toolbar.add(createButton("Rename computer...", "rename-computer.png", this::renameComputer));
        toolbar.add(createButton("Save schema image...", "document-save.png", preview::saveSchemaImage));

        JPanel computers = new JPanel(new BorderLayout(0, 6));
        computers.add(toolbar, BorderLayout.NORTH);
        computers.add(new JScrollPane(lstConfig), BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, computers, new JScrollPane(preview));
        split.setDividerLocation(300);
        split.setPreferredSize(new Dimension(800, 340));

        JButton btnOpen = new JButton(new GuiAction("Open computer", this::openComputer));
        btnOpen.setFont(btnOpen.getFont().deriveFont(Font.BOLD));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        buttons.add(new JButton(new GuiAction("Exit", this::dispose)));
        buttons.add(Box.createHorizontalStrut(6));
        buttons.add(btnOpen);

        JPanel content = new JPanel(new BorderLayout(0, 6));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(
                new JLabel("Please select a virtual configuration that will be emulated:"), BorderLayout.NORTH
        );
        content.add(split, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);
    }

    private static JButton createButton(String name, String icon, Runnable action) {
        return new ToolbarButton(action, "dialogs/" + icon, name);
    }

    private void update() {
        try {
            lstConfig.setListData(ConfigFiles.loadConfigurations().toArray(new ComputerConfig[0]));
        } catch (IOException e) {
            LOGGER.error("Could not load computer configurations", e);
            dialogs.showError("Could not load computer configurations. Please consult log file for details.");
        }
        lstConfig.clearSelection();
        showPreview();
    }

    private void showPreview() {
        ComputerConfig computer = lstConfig.getSelectedValue();
        preview.setSchema((computer == null) ? null : new Schema(computer, appSettings));
        preview.repaint();
    }

    private void withSelected(String title, Consumer<ComputerConfig> action) {
        ComputerConfig computer = lstConfig.getSelectedValue();
        if (computer == null) {
            dialogs.showError("A computer has to be selected!", title);
        } else {
            action.accept(computer);
        }
    }

    private Optional<String> readName(String message, String title) {
        Optional<String> name = dialogs.readString(message, title);
        if (name.filter(String::isBlank).isPresent()) {
            dialogs.showError("Computer name must be non-empty", title);
            return Optional.empty();
        }
        return name;
    }

    private void openComputer() {
        withSelected("Open computer", computer -> {
            selectComputer.accept(computer);
            dispose();
        });
    }

    private void createComputer() {
        readName("Enter computer name:", "Create new computer").ifPresent(name -> {
            try {
                if (ConfigFiles.loadConfiguration(name).isPresent()) {
                    dialogs.showError("Computer '" + name + "' already exists, choose another name.");
                } else {
                    editSchema(Unchecked.call(() -> ConfigFiles.createConfiguration(name)));
                }
            } catch (IOException e) {
                LOGGER.error("Could not load computer with name '{}'", name, e);
                dialogs.showError("Could not load computer with name '" + name + "'. Please see log file for details.");
            }
        });
    }

    private void editComputer() {
        withSelected("Edit computer", this::editSchema);
    }

    private void editSchema(ComputerConfig computer) {
        new SchemaEditorDialog(this, new Schema(computer, appSettings), dialogs).setVisible(true);
        update();
    }

    private void deleteComputer() {
        withSelected("Delete computer", computer -> {
            Dialogs.Answer answer = dialogs.ask(
                    "Do you really want to delete selected computer?", "Delete computer"
            );
            if (answer == Dialogs.Answer.YES) {
                try {
                    ConfigFiles.removeConfiguration(computer.getName());
                    update();
                } catch (IOException e) {
                    LOGGER.error("Could not remove computer configuration", e);
                    dialogs.showError("Computer could not be deleted. Please consult log for details.");
                }
            }
        });
    }

    private void renameComputer() {
        withSelected("Rename computer", computer ->
                readName("Enter new computer name:", "Rename computer").ifPresent(name -> {
                    try {
                        ConfigFiles.renameConfiguration(computer, name);
                        update();
                    } catch (IOException e) {
                        LOGGER.error("Could not rename computer", e);
                        dialogs.showError("Computer could not be renamed. Please see log file for details.");
                    }
                }));
    }
}
