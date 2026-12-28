/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.gui.schema.Schema;
import net.emustudio.application.gui.schema.SchemaPreviewPanel;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.ui.swing.SwingContent;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Shows existing computers. The user opens one of them, or creates, edits, renames and deletes them.
 */
public final class OpenComputerDialog {
    private final static Logger LOGGER = LoggerFactory.getLogger(OpenComputerDialog.class);

    private final AppSettings appSettings;
    private final GUI gui;
    private final Dialogs dialogs;
    private final Consumer<ComputerConfig> selectComputer;
    private final SchemaPreviewPanel preview;
    private final Window window;
    private final ListBox<ComputerConfig> computers;

    /**
     * Creates the dialog. It must run in the event dispatch thread.
     *
     * @param gui            makes the window
     * @param appSettings    application settings
     * @param dialogs        asks for names and shows errors
     * @param selectComputer called with the computer which the user opens
     */
    public OpenComputerDialog(GUI gui, AppSettings appSettings, Dialogs dialogs,
                              Consumer<ComputerConfig> selectComputer) {
        this.gui = Objects.requireNonNull(gui);
        this.appSettings = Objects.requireNonNull(appSettings);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.selectComputer = Objects.requireNonNull(selectComputer);
        this.preview = new SchemaPreviewPanel(null, dialogs);

        this.window = gui.dialog("emuStudio - Open virtual computer");
        window.label("Please select a virtual configuration that will be emulated:");
        Split split = window.splitRow().ratio(0.375).grow();

        Toolbar toolbar = split.first().toolbar();
        addAction(toolbar, "Create new computer...", "add.svg", this::createComputer);
        addAction(toolbar, "Delete computer", "remove.svg", this::deleteComputer);
        addAction(toolbar, "Edit computer...", "computer.svg", this::editComputer);
        addAction(toolbar, "Rename computer...", "rename.svg", this::renameComputer);
        addAction(toolbar, "Save schema image...", "save.svg", preview::saveSchemaImage);
        this.computers = split.first().listBox(List.<ComputerConfig>of()).grow()
                .onSelect(computer -> showPreview())
                .onOpen(computer -> openComputer());

        JScrollPane previewScroll = new JScrollPane(preview);
        previewScroll.setPreferredSize(new Dimension(500, 340));
        SwingContent.add(split.second(), previewScroll).grow();

        Panel buttons = window.row();
        buttons.label("").grow();
        buttons.button("Exit", window::close);
        buttons.button("Open computer", this::openComputer).primary();
        update();
    }

    /**
     * Shows the dialog and waits until the user closes it.
     */
    public void show() {
        window.show();
    }

    private static void addAction(Toolbar toolbar, String text, String icon, Runnable action) {
        toolbar.button(text, action).icon(GuiUtils.icon(icon));
    }

    private void update() {
        computers.items(List.of()); // clears the selection
        try {
            computers.items(ConfigFiles.loadConfigurations());
        } catch (IOException e) {
            LOGGER.error("Could not load computer configurations", e);
            dialogs.showError("Could not load computer configurations. Please consult log file for details.");
        }
        showPreview();
    }

    private void showPreview() {
        preview.setSchema(computers.getSelected().map(computer -> new Schema(computer, appSettings)).orElse(null));
        preview.revalidate();
        preview.repaint();
    }

    private void withSelected(String title, Consumer<ComputerConfig> action) {
        computers.getSelected().ifPresentOrElse(
                action, () -> dialogs.showError("A computer has to be selected!", title)
        );
    }

    private Optional<String> readName(String message, String title) {
        Optional<String> name = dialogs.readString(message, title);
        if (name.filter(String::isBlank).isPresent()) {
            dialogs.showError("Computer name must be non-empty", title);
            return Optional.empty();
        }
        try {
            if (name.isPresent() && ConfigFiles.loadConfiguration(name.get()).isPresent()) {
                dialogs.showError("Computer '" + name.get() + "' already exists, choose another name.", title);
                return Optional.empty();
            }
        } catch (IOException e) {
            LOGGER.error("Could not load computer configurations", e);
            dialogs.showError("Could not load computer configurations. Please consult log file for details.", title);
            return Optional.empty();
        }
        return name;
    }

    private void openComputer() {
        withSelected("Open computer", computer -> {
            selectComputer.accept(computer);
            window.close();
        });
    }

    private void createComputer() {
        readName("Enter computer name:", "Create new computer").ifPresent(name -> {
            try {
                editSchema(ConfigFiles.createConfiguration(name));
            } catch (IOException e) {
                LOGGER.error("Could not create computer with name '{}'", name, e);
                dialogs.showError("Computer could not be created. Please see log file for details.");
            }
        });
    }

    private void editComputer() {
        withSelected("Edit computer", this::editSchema);
    }

    private void editSchema(ComputerConfig computer) {
        new SchemaEditorDialog(gui, new Schema(computer, appSettings), dialogs).show();
        update();
    }

    private void deleteComputer() {
        withSelected("Delete computer", computer -> {
            Dialogs.Answer answer = dialogs.ask(
                    "Do you really want to delete selected computer?", "Delete computer"
            );
            if (answer == Dialogs.Answer.YES) {
                try {
                    ConfigFiles.removeConfiguration(computer);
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
