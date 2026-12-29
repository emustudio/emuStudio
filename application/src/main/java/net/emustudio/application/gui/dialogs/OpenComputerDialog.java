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
import net.emustudio.application.ui.swing.SwingIcons;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

import static net.emustudio.application.Resources.getVersion;

/**
 * Shows existing computers with their schemas and settings. The user opens one of them, or creates, edits, renames and
 * deletes them.
 */
public final class OpenComputerDialog {
    private final static Logger LOGGER = LoggerFactory.getLogger(OpenComputerDialog.class);
    private static final Dimension SIZE = new Dimension(900, 650);
    private static final Dimension MINIMUM_SIZE = new Dimension(700, 500);
    private static final Dimension MINIMUM_PART_SIZE = new Dimension(0, 100);
    private static final double MAX_LIST_RATIO = 0.4;
    private static final double SCHEMA_RATIO = 0.6;
    private static final double MAX_SCHEMA_RATIO = 0.75;
    private static final int SCHEMA_HEIGHT = 480;
    private static final int DIVIDER_SIZE = 9;
    private static final int LOGO_SIZE = 56;
    private static final int BUTTON_WIDTH = 85;
    private static final int GAP = 6;

    private final AppSettings appSettings;
    private final GUI gui;
    private final Dialogs dialogs;
    private final Consumer<ComputerConfig> selectComputer;
    private final SchemaPreviewPanel preview;
    private final ComputerDetailsPanel details;
    private final Window window;
    private final JList<ComputerConfig> computers = new JList<>();
    private final JPanel left = new JPanel(new BorderLayout(GAP, 0));
    private final JSplitPane listSplit;
    private final JSplitPane schemaSplit;
    private final JButton open = createButton("Open", this::openComputer);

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
        this.details = new ComputerDetailsPanel(url -> DialogParts.openDocumentation(url, dialogs));

        this.window = gui.dialog("emuStudio - Open virtual computer");

        setupList();
        JScrollPane list = new JScrollPane(computers);
        list.setBorder(BorderFactory.createTitledBorder("Virtual computers"));
        left.add(createToolbar(), BorderLayout.LINE_START);
        left.add(list, BorderLayout.CENTER);

        JComponent schema = DialogParts.schemaView(preview);
        schema.setMinimumSize(MINIMUM_PART_SIZE);
        JScrollPane settings = DialogParts.borderlessScroll(details, 16);
        settings.setMinimumSize(MINIMUM_PART_SIZE);
        this.schemaSplit = createSplit(JSplitPane.VERTICAL_SPLIT, schema, settings, SCHEMA_RATIO);
        this.listSplit = createSplit(JSplitPane.HORIZONTAL_SPLIT, left, schemaSplit, 0);

        JPanel content = new JPanel(new BorderLayout());
        content.setPreferredSize(SIZE);
        content.add(createHeader(), BorderLayout.NORTH);
        content.add(listSplit, BorderLayout.CENTER);
        content.add(createButtons(), BorderLayout.SOUTH);
        SwingContent.add(window, content).grow();
        update();
    }

    /**
     * Shows the dialog and waits until the user closes it.
     */
    public void show() {
        SwingUtilities.invokeLater(() -> {
            java.awt.Window dialog = SwingUtilities.getWindowAncestor(listSplit);
            dialog.setMinimumSize(MINIMUM_SIZE);
            dialog.addWindowListener(new WindowAdapter() {
                @Override
                public void windowOpened(WindowEvent e) {
                    placeDividers(); // a tiling window manager has already resized the window
                }
            });
            SwingUtilities.getRootPane(listSplit).setDefaultButton(open);
            computers.requestFocusInWindow();
        });
        window.show();
    }

    private void placeDividers() {
        int width = listSplit.getWidth() - DIVIDER_SIZE;
        listSplit.setDividerLocation(Math.min(left.getPreferredSize().width, (int) (width * MAX_LIST_RATIO)));
        int height = schemaSplit.getHeight() - DIVIDER_SIZE;
        schemaSplit.setDividerLocation(
                (int) Math.min(height * MAX_SCHEMA_RATIO, Math.max(SCHEMA_HEIGHT, height * SCHEMA_RATIO))
        );
    }

    private void setupList() {
        computers.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        computers.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        computers.getAccessibleContext().setAccessibleName("Virtual computers");
        computers.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                showSelected();
            }
        });
        computers.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int index = computers.locationToIndex(e.getPoint());
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && index >= 0
                        && computers.getCellBounds(index, index).contains(e.getPoint())) {
                    openComputer();
                }
            }
        });
    }

    private static JSplitPane createSplit(int orientation, JComponent first, JComponent second, double resizeWeight) {
        JSplitPane split = new JSplitPane(orientation, true, first, second);
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setDividerSize(DIVIDER_SIZE);
        split.setResizeWeight(resizeWeight);
        return split;
    }

    private static JComponent createHeader() {
        JLabel logo = new JLabel(SwingIcons.load(GuiUtils.icon("logo.png"), LOGO_SIZE));
        logo.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        JPanel texts = new JPanel();
        texts.setLayout(new BoxLayout(texts, BoxLayout.PAGE_AXIS));
        texts.add(DialogParts.heading("Open virtual computer"));
        texts.add(Box.createVerticalStrut(GAP));
        texts.add(new JLabel("Select a virtual computer to inspect its components or open it."));
        texts.add(Box.createVerticalStrut(GAP));
        texts.add(new JLabel("emuStudio " + getVersion()));

        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        header.add(logo, BorderLayout.LINE_START);
        header.add(texts, BorderLayout.CENTER);
        return header;
    }

    private JComponent createButtons() {
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        buttons.setBorder(BorderFactory.createEmptyBorder(5, 10, 10, 10));
        buttons.add(createButton("Exit", window::close));
        buttons.add(Box.createHorizontalStrut(GAP));
        buttons.add(open);
        return buttons;
    }

    private static JButton createButton(String text, Runnable action) {
        JButton button = new JButton(text);
        button.addActionListener(e -> action.run());
        Dimension size = button.getPreferredSize();
        button.setPreferredSize(new Dimension(Math.max(BUTTON_WIDTH, size.width), size.height));
        return button;
    }

    private JToolBar createToolbar() {
        JToolBar toolbar = DialogParts.toolbar(SwingConstants.VERTICAL);
        toolbar.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        addAction(toolbar, "Create new computer...", "add", this::createComputer);
        addAction(toolbar, "Delete computer", "remove", this::deleteComputer);
        addAction(toolbar, "Edit computer...", "computer", this::editComputer);
        addAction(toolbar, "Rename computer...", "rename", this::renameComputer);
        addAction(toolbar, "Save schema image...", "save", preview::saveSchemaImage);
        return toolbar;
    }

    private static void addAction(JToolBar toolbar, String text, String icon, Runnable action) {
        JButton button = DialogParts.iconButton(icon, text);
        button.addActionListener(e -> action.run());
        toolbar.add(button);
    }

    private void update() {
        try {
            computers.setListData(ConfigFiles.loadConfigurations().toArray(new ComputerConfig[0]));
        } catch (IOException e) {
            LOGGER.error("Could not load computer configurations", e);
            dialogs.showError("Could not load computer configurations. Please consult log file for details.", "Error");
        }
        showSelected();
    }

    private void showSelected() {
        Optional<ComputerConfig> selected = selectedComputer();
        details.showComputer(selected.orElse(null));
        preview.setSchema(selected.map(computer -> new Schema(computer, appSettings)).orElse(null));
    }

    private Optional<ComputerConfig> selectedComputer() {
        return Optional.ofNullable(computers.getSelectedValue());
    }

    private void withSelected(String title, Consumer<ComputerConfig> action) {
        selectedComputer().ifPresentOrElse(
                action, () -> dialogs.showError("A computer has to be selected!", title)
        );
    }

    private Optional<String> readName(String message, String title) {
        Optional<String> name = dialogs.readString(message, title, "");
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
                dialogs.showError("Computer could not be created. Please see log file for details.", "Error");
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
                    dialogs.showError("Computer could not be deleted. Please consult log for details.", "Error");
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
                        dialogs.showError("Computer could not be renamed. Please see log file for details.", "Error");
                    }
                }));
    }
}
