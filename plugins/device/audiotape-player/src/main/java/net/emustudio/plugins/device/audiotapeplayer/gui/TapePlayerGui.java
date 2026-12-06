/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer.gui;

import net.emustudio.emulib.application.settings.CannotUpdateSettingException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.CachedComboBoxModel;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.audiotapeplayer.AutomationEvent;
import net.emustudio.plugins.device.audiotapeplayer.AutomationController;
import net.emustudio.plugins.device.audiotapeplayer.TapePlaybackController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

// https://stackoverflow.com/questions/25010068/miglayout-push-vs-grow
public class TapePlayerGui extends DialogBase implements AutomationController.AutomationListener {
    private static final Logger LOGGER = LoggerFactory.getLogger(TapePlayerGui.class);
    private static final String PLAYBACK_PROGRESS_NOT_AVAILABLE = "N/A";

    private final GUI gui;

    private final JPanel panelTapeInfo;
    private final JButton btnBrowse;
    private final JButton btnRefresh = new JButton("Refresh", GUI.loadIcon("/net/emustudio/plugins/device/audiotapeplayer/gui/icons/reset.png", TapePlayerGui.class));
    private final JButton btnLoad = new JButton("Load", GUI.loadIcon("/net/emustudio/plugins/device/audiotapeplayer/gui/icons/load.png", TapePlayerGui.class));
    private final CachedComboBoxModel<Path> cmbDirsModel = new CachedComboBoxModel<>();
    private final JComboBox<Path> cmbDirs = new JComboBox<>(cmbDirsModel);
    private final TapesListModel lstTapesModel = new TapesListModel();
    private final JList<String> lstTapes = new JList<>(lstTapesModel);
    private final JScrollPane scrollTapes;

    private final JButton btnPlay = new JButton("Play", GUI.loadIcon("/net/emustudio/plugins/device/audiotapeplayer/gui/icons/run.png", TapePlayerGui.class));
    private final JButton btnStop = new JButton("Stop", GUI.loadIcon("/net/emustudio/plugins/device/audiotapeplayer/gui/icons/stop.png", TapePlayerGui.class));
    private final JButton btnEject = new JButton("Eject", GUI.loadIcon("/net/emustudio/plugins/device/audiotapeplayer/gui/icons/eject.png", TapePlayerGui.class));
    private final JButton btnAutoAdd = new JButton(GUI.loadIcon("/net/emustudio/plugins/device/audiotapeplayer/gui/icons/add.png", TapePlayerGui.class));
    private final JButton btnAutoRemove = new JButton(GUI.loadIcon("/net/emustudio/plugins/device/audiotapeplayer/gui/icons/remove.png", TapePlayerGui.class));
    private final JButton btnAutoMoveUp = new JButton(GUI.loadIcon("/net/emustudio/plugins/device/audiotapeplayer/gui/icons/move-up.png", TapePlayerGui.class));
    private final JButton btnAutoMoveDown = new JButton(GUI.loadIcon("/net/emustudio/plugins/device/audiotapeplayer/gui/icons/move-down.png", TapePlayerGui.class));

    private final JTextArea txtFileName = new JTextArea("N/A");
    private final JLabel lblStatus;
    private final JLabel lblPlaybackProgress;

    private final TapeEventsTableModel eventsModel = new TapeEventsTableModel();
    private final JTable tblEvents = new JTable(eventsModel);

    private final Dialogs dialogs;
    private final TapePlaybackController controller;
    private final PluginSettings settings;

    private final AutomationController automation;
    private final List<AutomationEvent> automationEvents = new ArrayList<>();
    private final TimelinePanel timelinePanel;
    private final JScrollPane timelineScrollPane;
    private volatile int activeTimelineIndex = -1;
    private JButton btnAutoPlay;
    private JButton btnAutoStop;
    private JButton btnAutoReset;

    public TapePlayerGui(JFrame parent, Dialogs dialogs, TapePlaybackController controller,
                         AutomationController automation, PluginSettings settings, GUI gui) {
        super(parent, "Audio Tape Player", false);
        this.gui = gui;
        this.panelTapeInfo = gui.panel("", "[][grow]", "[][][]");
        this.scrollTapes = gui.scrollPane(lstTapes);
        this.lblStatus = gui.labelBold("Stopped");
        this.lblPlaybackProgress = gui.labelBold(PLAYBACK_PROGRESS_NOT_AVAILABLE);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.controller = Objects.requireNonNull(controller);
        this.settings = Objects.requireNonNull(settings);
        this.automation = Objects.requireNonNull(automation);
        this.automation.setListener(this);

        this.timelinePanel = new TimelinePanel(automationEvents);
        this.timelineScrollPane = new JScrollPane(timelinePanel);
        timelineScrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        timelineScrollPane.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        timelineScrollPane.getViewport().setBackground(Color.WHITE);

        DefaultListCellRenderer dirRenderer = new DefaultListCellRenderer();
        cmbDirs.setRenderer((list, value, index, selected, focus) -> dirRenderer.getListCellRendererComponent(list,
                value == null ? null : GUI.shortenToFit(value.toString(), cmbDirs, cmbDirs.getWidth() - 36),
                index, selected, focus));

        btnBrowse = gui.button("Browse...");
        btnBrowse.addActionListener(e -> dialogs
                .chooseDirectory("Select Directory", "Select", currentDirectory())
                .ifPresent(p -> {
                    cmbDirsModel.add(p);
                    cmbDirs.setSelectedIndex(0);
                    cmbDirs.setMinimumSize(new Dimension(0, 0));
                }));
        btnBrowse.setIcon(GUI.loadIcon("/net/emustudio/plugins/device/audiotapeplayer/gui/icons/open-file.png", TapePlayerGui.class));
        btnBrowse.setText("");
        btnBrowse.setToolTipText("Select directory");
        btnBrowse.setFocusPainted(false);

        loadAutomationEvents();
        setupListeners();
        buildContent();
        setCassetteState(controller.getState());
    }

    public void addProgramDetail(long tstate, String eventType, String details) {
        SwingUtilities.invokeLater(() -> {
            eventsModel.addRow(tstate, 0, eventType, details);
            scrollToLastRow();
        });
    }

    public void addPulseRow(long tstate, int length, String eventType, String details) {
        SwingUtilities.invokeLater(() -> {
            eventsModel.addRow(tstate, length, eventType, details);
            scrollToLastRow();
        });
    }

    private void scrollToLastRow() {
        int lastRow = tblEvents.getRowCount() - 1;
        if (lastRow >= 0) {
            tblEvents.scrollRectToVisible(tblEvents.getCellRect(lastRow, 0, true));
        }
    }

    private void copySelectedRows() {
        int[] selectedRows = tblEvents.getSelectedRows();
        if (selectedRows.length == 0) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        int colCount = tblEvents.getColumnCount();
        for (int row : selectedRows) {
            for (int col = 0; col < colCount; col++) {
                if (col > 0) {
                    sb.append('\t');
                }
                Object value = tblEvents.getValueAt(row, col);
                sb.append(value != null ? value.toString() : "");
            }
            sb.append('\n');
        }
        StringSelection selection = new StringSelection(sb.toString());
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(selection, null);
    }

    private void saveLogs(Path path) {
        if (eventsModel.getRowCount() == 0) {
            dialogs.showInfo("No log events to save.", "Save Logs");
            return;
        }
        try (BufferedWriter writer = Files.newBufferedWriter(path)) {
            int colCount = eventsModel.getColumnCount();
            for (int col = 0; col < colCount; col++) {
                if (col > 0) {
                    writer.write('\t');
                }
                writer.write(eventsModel.getColumnName(col));
            }
            writer.newLine();
            for (int row = 0; row < eventsModel.getRowCount(); row++) {
                for (int col = 0; col < colCount; col++) {
                    if (col > 0) {
                        writer.write('\t');
                    }
                    Object value = eventsModel.getValueAt(row, col);
                    writer.write(value != null ? value.toString() : "");
                }
                writer.newLine();
            }
        } catch (IOException ex) {
            dialogs.showError("Could not save logs: " + ex.getMessage(), "Save Logs");
        }
    }

    public void setCassetteState(TapePlaybackController.CassetteState state) {
        SwingUtilities.invokeLater(() -> setCassetteStateImpl(state));
    }

    public void setPlaybackProgress(int percentage) {
        SwingUtilities.invokeLater(() -> setPlaybackProgressImpl(percentage));
    }

    public void resetPlaybackProgress() {
        SwingUtilities.invokeLater(this::resetPlaybackProgressImpl);
    }

    private void setCassetteStateImpl(TapePlaybackController.CassetteState state) {
        this.lblStatus.setText(state.name());
        switch (state) {
            case CLOSED:
                eventsModel.clear();
                btnLoad.setEnabled(false);
                btnStop.setEnabled(false);
                btnEject.setEnabled(false);
                resetPlaybackProgressImpl();
                break;

            case PLAYING:
                eventsModel.clear();
                btnLoad.setEnabled(false);
                btnEject.setEnabled(true);
                btnStop.setEnabled(true);
                break;

            case STOPPED:
                btnStop.setEnabled(false);
                btnLoad.setEnabled(true);
                btnEject.setEnabled(true);
                if (PLAYBACK_PROGRESS_NOT_AVAILABLE.equals(lblPlaybackProgress.getText())) {
                    setPlaybackProgressImpl(0);
                }
                break;

            case UNLOADED:
                eventsModel.clear();
                btnStop.setEnabled(false);
                btnLoad.setEnabled(true);
                btnEject.setEnabled(false);
                resetPlaybackProgressImpl();
                break;
        }
        updateLoadedFileName();
        updatePlaybackButtons(false);
    }

    private void updateLoadedFileName() {
        Optional<Path> tape = controller.getLoadedTape();
        if (tape.isEmpty()) {
            txtFileName.setText("N/A");
            txtFileName.setToolTipText(null);
            return;
        }

        String name = tape.get().getFileName().toString();
        String shortened = GUI.shortenToFit(name, panelTapeInfo, panelTapeInfo.getWidth());
        txtFileName.setText(shortened);
        txtFileName.setToolTipText(shortened.equals(name) ? null : name);
    }

    private void setPlaybackProgressImpl(int percentage) {
        lblPlaybackProgress.setText(Math.max(0, Math.min(100, percentage)) + " %");
    }

    private void resetPlaybackProgressImpl() {
        lblPlaybackProgress.setText(PLAYBACK_PROGRESS_NOT_AVAILABLE);
    }

    private void loadAutomationEvents() {
        List<String> stored = settings.getArray(SettingsDialog.SETTINGS_KEY_EVENTS);
        automationEvents.clear();
        automationEvents.addAll(AutomationEvent.deserializeAll(stored));
    }

    private void saveAutomationEvents() {
        try {
            settings.set(SettingsDialog.SETTINGS_KEY_EVENTS, AutomationEvent.serializeAll(automationEvents));
        } catch (CannotUpdateSettingException e) {
            LOGGER.error("Could not save automation events", e);
            dialogs.showError("Could not save automation events.", "Save Events");
        }
    }

    private void refreshTimeline() {
        timelinePanel.refresh();
        timelinePanel.revalidate();
        timelinePanel.repaint();
    }

    private boolean isPlaybackIdle(TapePlaybackController.CassetteState state) {
        return state != TapePlaybackController.CassetteState.PLAYING
                && state != TapePlaybackController.CassetteState.CLOSED
                && !automation.isPlaying();
    }

    private void startAutomation() {
        if (isPlaybackIdle(controller.getState())) {
            activeTimelineIndex = -1;
            timelinePanel.clearSelection();
            updateAutoButtons(true);
            automation.play(automationEvents); // indexes must match.. (during playing we shouldn't allow updating events)
        }
    }

    private void stopAutomation() {
        automation.stop();
        updateAutoButtons(false);
    }

    private void resetAutomation() {
        if (!isPlaybackIdle(controller.getState())) return;
        stopAutomation();
        activeTimelineIndex = -1;
        timelinePanel.setActiveIndex(-1);
        timelinePanel.clearSelection();
        refreshTimeline();
    }

    private void updatePlaybackButtons(boolean automationRunning) {
        TapePlaybackController.CassetteState state = controller.getState();
        boolean idle = !automationRunning && isPlaybackIdle(state);
        btnPlay.setEnabled(idle && state == TapePlaybackController.CassetteState.STOPPED);
        btnAutoPlay.setEnabled(idle);
        btnAutoReset.setEnabled(idle);
    }

    private void updateAutoButtons(boolean running) {
        updatePlaybackButtons(running);
        btnAutoStop.setEnabled(running);
        btnAutoAdd.setEnabled(!running);
        btnAutoRemove.setEnabled(!running);
        btnAutoMoveUp.setEnabled(!running);
        btnAutoMoveDown.setEnabled(!running);
    }

    private void addAutomationEvent(AutomationEvent.Type type) {
        String param = "";
        switch (type) {
            case LOAD_TAPE:
                int selectedTapeIndex = lstTapes.getSelectedIndex();
                if (selectedTapeIndex < 0) {
                    dialogs.showInfo("Select a tape file from the list first.", "Add Event");
                    return;
                }
                param = lstTapesModel.getFilePath(selectedTapeIndex).toAbsolutePath().toString();
                break;
            case DELAY:
                Optional<Integer> delay = dialogs.readInteger("Delay in seconds:", "Delay", 1);
                if (delay.isEmpty() || delay.get() <= 0) {
                    return;
                }
                param = String.valueOf(delay.get());
                break;
        }
        automationEvents.add(new AutomationEvent(type, param));
        saveAutomationEvents();
        refreshTimeline();
    }

    private void removeAutomationEvent() {
        int index = timelinePanel.getSelectedRow();
        if (index >= 0 && index < automationEvents.size()) {
            automationEvents.remove(index);
            timelinePanel.clearSelection();
        } else if (!automationEvents.isEmpty()) {
            automationEvents.remove(automationEvents.size() - 1);
        }
        saveAutomationEvents();
        refreshTimeline();
    }

    private void moveAutomationEventUp() {
        int index = timelinePanel.getSelectedRow();
        if (index > 0 && index < automationEvents.size()) {
            Collections.swap(automationEvents, index, index - 1);
            saveAutomationEvents();
            refreshTimeline();
            timelinePanel.setRowSelectionInterval(index - 1, index - 1);
        }
    }

    private void moveAutomationEventDown() {
        int index = timelinePanel.getSelectedRow();
        if (index >= 0 && index < automationEvents.size() - 1) {
            Collections.swap(automationEvents, index, index + 1);
            saveAutomationEvents();
            refreshTimeline();
            timelinePanel.setRowSelectionInterval(index + 1, index + 1);
        }
    }

    private Path currentDirectory() {
        Path selected = (Path) cmbDirs.getSelectedItem();
        return selected != null ? selected : Path.of(System.getProperty("user.dir"));
    }

    private void setupListeners() {
        cmbDirs.addActionListener(e -> {
            Path path = (Path) cmbDirs.getSelectedItem();
            if (path != null) {
                lstTapesModel.reset(path);
            }
        });
        cmbDirs.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                Path path = (Path) cmbDirs.getSelectedItem();

                if (path != null) {
                    // ComboBox has 2 components: text area and drop-down button. We need to eliminate button width.
                    // From observation, the drop-down button width is 36 pixels.
                    String dirName = path.toString();
                    boolean shortened = !dirName.equals(GUI.shortenToFit(dirName, cmbDirs, cmbDirs.getWidth() - 36));
                    cmbDirs.setToolTipText(shortened ? dirName : null);
                    revalidate();
                }
            }
        });

        panelTapeInfo.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                updateLoadedFileName();
            }
        });

        lstTapes.addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int index = lstTapes.locationToIndex(e.getPoint());
                if (index > -1) {
                    String fileName = lstTapesModel.getFilePath(index).getFileName().toString();
                    if (!fileName.equals(lstTapesModel.elementAt(index))) {
                        lstTapes.setToolTipText(fileName);
                    } else {
                        lstTapes.setToolTipText(null);
                    }
                }
            }
        });
        lstTapes.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                lstTapesModel.resize(e.getComponent(), scrollTapes.getViewportBorderBounds().width);
            }
        });

        btnRefresh.addActionListener(e -> lstTapesModel.refresh());
        btnLoad.addActionListener(e -> {
            int index = lstTapes.getSelectedIndex();
            if (index != -1) {
                controller.load(lstTapesModel.getFilePath(index));
                setPlaybackProgress(0);
            }
        });
        btnPlay.addActionListener(e -> {
            if (!automation.isPlaying()) {
                setPlaybackProgress(0);
                controller.play();
            }
        });
        btnStop.addActionListener(e -> controller.stop(false));
        btnEject.addActionListener(e -> controller.stop(true));
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel panelAvailableTapes = gui.section("Available tapes", "insets 2", "[grow]", "[][grow][]");
        JPanel panelDirs = gui.panel("fillx", "[fill, grow][]", "[]");
        JToolBar toolbarAvailableTapes = gui.toolBar();
        JPanel panelTape = gui.panel("insets 2", "[grow]", "[][grow][]");
        JTabbedPane tabbedPane = new JTabbedPane();
        JSplitPane splitPane = gui.splitPane(JSplitPane.HORIZONTAL_SPLIT, panelAvailableTapes, tabbedPane, 0.3);

        JLabel lblFileNameLabel = gui.label("File name:");
        JLabel lblStatusLabel = gui.label("Status:");
        JLabel lblPlaybackProgressLabel = gui.label("Played:");

        gui.styleTable(tblEvents);
        tblEvents.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        tblEvents.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        tblEvents.getColumnModel().getColumn(0).setPreferredWidth(90);
        tblEvents.getColumnModel().getColumn(1).setPreferredWidth(70);
        tblEvents.getColumnModel().getColumn(2).setPreferredWidth(110);
        tblEvents.getColumnModel().getColumn(3).setPreferredWidth(200);
        tblEvents.getColumnModel().getColumn(3).setCellRenderer(new WordWrapCellRenderer());
        tblEvents.setFillsViewportHeight(true);
        tblEvents.setPreferredScrollableViewportSize(new Dimension(470, 200));

        KeyStroke copyKeyStroke = KeyStroke.getKeyStroke(KeyEvent.VK_C, Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx());
        tblEvents.getInputMap(JComponent.WHEN_FOCUSED).put(copyKeyStroke, "copy");
        tblEvents.getActionMap().put("copy", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                copySelectedRows();
            }
        });

        JScrollPane scrollEvents = gui.scrollPane(tblEvents);
        scrollEvents.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        JToolBar toolbarTape = gui.toolBar();
        JPanel hSpacer1 = new JPanel(null);
        JPanel hSpacer2 = new JPanel(null);

        splitPane.setDividerLocation(250);

        cmbDirs.setMinimumSize(new Dimension(0, 0));
        panelDirs.add(cmbDirs, "cell 0 0");
        JToolBar btnBrowseToolBar = gui.toolBar();
        btnBrowseToolBar.add(btnBrowse);
        panelDirs.add(btnBrowseToolBar, "cell 1 0");

        toolbarAvailableTapes.add(btnRefresh);
        toolbarAvailableTapes.add(hSpacer2);
        toolbarAvailableTapes.add(btnLoad);

        lstTapes.setCellRenderer(new TapesListRenderer());

        panelAvailableTapes.add(panelDirs, "cell 0 0, growx");
        panelAvailableTapes.add(scrollTapes, "cell 0 1, grow");
        panelAvailableTapes.add(toolbarAvailableTapes, "cell 0 2, growx");

        toolbarTape.add(btnPlay);
        toolbarTape.add(btnStop);
        toolbarTape.addSeparator();
        toolbarTape.add(hSpacer1);
        toolbarTape.add(btnEject);
        toolbarTape.addSeparator();

        JButton btnCopyLogs = new JButton(GUI.loadIcon("/net/emustudio/plugins/device/audiotapeplayer/gui/icons/copy.png", TapePlayerGui.class));
        btnCopyLogs.setToolTipText("Copy selected rows");
        btnCopyLogs.setFocusPainted(false);
        btnCopyLogs.addActionListener(e -> copySelectedRows());
        toolbarTape.add(btnCopyLogs);

        JButton btnSaveLogs = gui.button("Browse...");
        btnSaveLogs.addActionListener(e -> dialogs.chooseFile("Save event logs", "Save", Path.of(System.getProperty("user.dir")), true,
                        List.of(new FileType("Tab-separated values", "tsv"), new FileType("Text file", "txt")))
                .ifPresent(this::saveLogs));
        btnSaveLogs.setIcon(GUI.loadIcon("/net/emustudio/plugins/device/audiotapeplayer/gui/icons/save.png", TapePlayerGui.class));
        btnSaveLogs.setText("");
        btnSaveLogs.setToolTipText("Save logs");
        btnSaveLogs.setFocusPainted(false);
        toolbarTape.add(btnSaveLogs);

        txtFileName.setEditable(false);
        txtFileName.setLineWrap(true);
        txtFileName.setMinimumSize(new Dimension(0, 0));
        txtFileName.setBackground(UIManager.getColor("Panel.background"));
        lblStatus.setMinimumSize(new Dimension(0, 0));
        lblPlaybackProgress.setMinimumSize(new Dimension(0, 0));

        panelTapeInfo.add(lblFileNameLabel, "cell 0 0, alignx right");
        panelTapeInfo.add(txtFileName, "cell 1 0, growx");
        panelTapeInfo.add(lblStatusLabel, "cell 0 1, alignx right");
        panelTapeInfo.add(lblStatus, "cell 1 1, growx");
        panelTapeInfo.add(lblPlaybackProgressLabel, "cell 0 2, alignx right");
        panelTapeInfo.add(lblPlaybackProgress, "cell 1 2, growx");

        panelTape.add(panelTapeInfo, "cell 0 0, growx");
        panelTape.add(scrollEvents, "cell 0 1, grow");
        panelTape.add(toolbarTape, "cell 0 2, growx");

        tabbedPane.addTab("Audio Tape", panelTape);
        tabbedPane.addTab("Events", buildEventsTab());

        JPanel contentPanel = gui.panel("insets dialog, fill", "[fill]", "[fill]");
        contentPanel.add(splitPane, "push, grow");

        setPreferredSize(new Dimension(800, 450));
        return contentPanel;
    }

    private JPanel buildEventsTab() {
        JPanel panel = gui.panel("insets 2", "[grow]", "[grow][]");

        panel.add(timelineScrollPane, "cell 0 0, grow");

        // Toolbar with event management + automation controls
        JToolBar toolbar = gui.toolBar();

        JComboBox<AutomationEvent.Type> cmbEventType = new JComboBox<>(AutomationEvent.Type.values());
        cmbEventType.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof AutomationEvent.Type) {
                    setText(((AutomationEvent.Type) value).getDisplayName());
                }
                return this;
            }
        });
        cmbEventType.setMaximumSize(new Dimension(120, 28));
        toolbar.add(cmbEventType);

        btnAutoAdd.setToolTipText("Add event");
        btnAutoAdd.addActionListener(e -> {
            AutomationEvent.Type type = (AutomationEvent.Type) cmbEventType.getSelectedItem();
            if (type != null) {
                addAutomationEvent(type);
            }
        });
        toolbar.add(btnAutoAdd);

        btnAutoRemove.setToolTipText("Remove event");
        btnAutoRemove.addActionListener(e -> removeAutomationEvent());
        toolbar.add(btnAutoRemove);

        btnAutoMoveUp.setToolTipText("Move event up");
        btnAutoMoveUp.addActionListener(e -> moveAutomationEventUp());
        toolbar.add(btnAutoMoveUp);

        btnAutoMoveDown.setToolTipText("Move event down");
        btnAutoMoveDown.addActionListener(e -> moveAutomationEventDown());
        toolbar.add(btnAutoMoveDown);

        toolbar.addSeparator();
        toolbar.add(new JPanel(null)); // spacer

        btnAutoPlay = new JButton("Play", GUI.loadIcon("/net/emustudio/plugins/device/audiotapeplayer/gui/icons/run.png", TapePlayerGui.class));
        btnAutoPlay.addActionListener(e -> startAutomation());
        toolbar.add(btnAutoPlay);

        btnAutoStop = new JButton("Stop", GUI.loadIcon("/net/emustudio/plugins/device/audiotapeplayer/gui/icons/stop.png", TapePlayerGui.class));
        btnAutoStop.setEnabled(false);
        btnAutoStop.addActionListener(e -> stopAutomation());
        toolbar.add(btnAutoStop);

        btnAutoReset = new JButton("Reset", GUI.loadIcon("/net/emustudio/plugins/device/audiotapeplayer/gui/icons/reset.png", TapePlayerGui.class));
        btnAutoReset.setToolTipText("Clear the current event highlight and selection");
        btnAutoReset.addActionListener(e -> resetAutomation());
        toolbar.add(btnAutoReset);

        panel.add(toolbar, "cell 0 1, growx");
        return panel;
    }

    @Override
    public void stateChanged(AutomationController.State state) {
        SwingUtilities.invokeLater(() -> updateAutoButtons(state == AutomationController.State.PLAYING));
    }

    @Override
    public void currentIndexChanged(int index) {
        activeTimelineIndex = index;
        SwingUtilities.invokeLater(() -> {
            timelinePanel.setActiveIndex(index);
            if (index >= 0 && index < automationEvents.size()) {
                timelinePanel.scrollRectToVisible(timelinePanel.getCellRect(index, 0, true));
            }
            if (index >= automationEvents.size()) {
                updateAutoButtons(false);
            }
        });
    }
}
