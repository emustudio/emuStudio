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
package net.emustudio.application.gui.recording;

import net.emustudio.application.Constants;
import net.emustudio.application.gui.ExtendedDialogs;
import net.emustudio.application.gui.ToolbarButton;
import net.emustudio.application.gui.ToolbarToggleButton;
import net.emustudio.application.recording.Page;
import net.emustudio.application.recording.Recording;
import net.emustudio.application.recording.RecordingHeader;
import net.emustudio.application.recording.RecordingOptions;
import net.emustudio.application.recording.Recordings;
import net.emustudio.application.recording.Step;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Dialogs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.AccessDeniedException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Records executed instructions and shows the recordings.
 * <p>
 * A live recording is read only while the emulation is stopped. Files are read and written in the background.
 */
public class RecordingPanel extends JPanel {
    private static final Logger LOGGER = LoggerFactory.getLogger(RecordingPanel.class);
    private static final String ICONS = "/net/emustudio/application/gui/recording/";
    private static final String DIALOG_ICONS = "/net/emustudio/application/gui/dialogs/";
    private static final List<FileType> FILE_TYPES = List.of(new FileType("emuStudio recordings", Recordings.EXTENSION));
    private static final String CARD_STEPS = "steps";
    private static final String CARD_MESSAGE = "message";
    private static final int LAST_PAGE = -1;
    private static final int PAGE_OF_STEP = -2;
    private static final long SELECT_LAST = Long.MAX_VALUE;
    private static final Color SEPARATOR_COLOR = new Color(0x9aa5b1);
    private static final Color WARNING_COLOR = new Color(0x9a5b00);

    private final Recordings recordings;
    private final ExtendedDialogs dialogs;
    private final Runnable recordingsListener = () -> SwingUtilities.invokeLater(this::recordingsChanged);

    private final DefaultComboBoxModel<Recording> recordingsModel = new DefaultComboBoxModel<>();
    private final JComboBox<Recording> cmbRecordings = new JComboBox<>(recordingsModel);
    private final ToolbarButton btnRecord;
    private final ToolbarToggleButton btnPause;
    private final ToolbarButton btnStop;
    private final ToolbarButton btnOpen;
    private final ToolbarButton btnSave;
    private final ToolbarButton btnRename;
    private final ToolbarButton btnRemove;
    private final ToolbarToggleButton btnFold;
    private final ToolbarToggleButton btnShowUnchanged;
    private final ToolbarButton btnFirst;
    private final ToolbarButton btnPrevious;
    private final ToolbarButton btnNext;
    private final ToolbarButton btnLast;
    private final JButton btnFindWrite = new JButton("Find previous write...");
    private final JLabel lblStatus = new JLabel();
    private final JLabel lblPage = new JLabel();
    private final JLabel lblMessage = new JLabel("", SwingConstants.CENTER);
    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);
    private final StepsModel stepsModel = new StepsModel();
    private final JTable tblSteps = new JTable(stepsModel);
    private final StateModel stateModel = new StateModel();
    private final JTable tblState = new JTable(stateModel);

    private boolean running;
    private boolean disposed;
    private boolean updatingRecordings;
    private boolean stepsShown;
    private int busy;
    private Recording shown;
    private int pageNumber = LAST_PAGE;
    private int pageCount;
    private long loadGeneration;
    private RecordingOptions lastOptions;
    private Path directory = Path.of(System.getProperty("user.home"));
    private String lastAddress = "";

    public RecordingPanel(Recordings recordings, ExtendedDialogs dialogs) {
        super(new BorderLayout());
        this.recordings = recordings;
        this.dialogs = dialogs;

        btnRecord = new ToolbarButton(e -> record(), ICONS + "record.png", "Record executed instructions...");
        btnPause = new ToolbarToggleButton(e -> pause(), DIALOG_ICONS + "go-pause.png", "Pause the recording");
        btnStop = new ToolbarButton(e -> stop(), DIALOG_ICONS + "go-stop.png", "Stop the recording");
        btnOpen = new ToolbarButton(e -> open(), ICONS + "open-recording.png", "Open a recording...");
        btnSave = new ToolbarButton(e -> save(), ICONS + "save-recording.png", "Save the recording...");
        btnRename = new ToolbarButton(e -> rename(), ICONS + "edit-recording.png", "Rename the recording...");
        btnRemove = new ToolbarButton(e -> remove(), ICONS + "delete-recording.png", "Remove the recording");
        btnFold = new ToolbarToggleButton(e -> refold(), ICONS + "fold.png", "Fold repeated instructions");
        btnShowUnchanged = new ToolbarToggleButton(
                e -> showState(), ICONS + "show.png", "Show also registers which did not change"
        );
        btnFirst = new ToolbarButton(e -> showPage(0), DIALOG_ICONS + "page-first.png", "First page");
        btnPrevious = new ToolbarButton(e -> showPage(pageNumber - 1), DIALOG_ICONS + "page-back.png", "Previous page");
        btnNext = new ToolbarButton(e -> showPage(pageNumber + 1), DIALOG_ICONS + "page-forward.png", "Next page");
        btnLast = new ToolbarButton(e -> showPage(LAST_PAGE), DIALOG_ICONS + "page-last.png", "Last page");
        btnFold.setSelected(true);
        btnFindWrite.setToolTipText("Find the latest earlier instruction which wrote to the memory at an address");
        btnFindWrite.addActionListener(e -> findPreviousWrite());

        cmbRecordings.setRenderer(new RecordingRenderer());
        cmbRecordings.getAccessibleContext().setAccessibleName("Recording");
        Dimension comboSize = new Dimension(240, cmbRecordings.getPreferredSize().height);
        cmbRecordings.setPreferredSize(comboSize);
        cmbRecordings.setMaximumSize(comboSize);
        cmbRecordings.addActionListener(e -> {
            if (!updatingRecordings) {
                shown = null;
                refresh(true);
            }
        });

        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.setRollover(true);
        toolbar.setBorderPainted(false);
        toolbar.add(btnRecord);
        toolbar.add(btnPause);
        toolbar.add(btnStop);
        toolbar.addSeparator();
        toolbar.add(cmbRecordings);
        toolbar.add(Box.createHorizontalStrut(4));
        toolbar.add(btnOpen);
        toolbar.add(btnSave);
        toolbar.add(btnRename);
        toolbar.add(btnRemove);
        toolbar.addSeparator();
        toolbar.add(btnFold);

        lblStatus.setBorder(BorderFactory.createEmptyBorder(2, 6, 4, 6));
        JPanel north = new JPanel(new BorderLayout());
        north.add(toolbar, BorderLayout.NORTH);
        north.add(lblStatus, BorderLayout.SOUTH);

        lblMessage.setForeground(Constants.HINT_COLOR);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, createStepsPanel(), createStatePanel());
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setContinuousLayout(true);
        split.setResizeWeight(0.6);
        content.add(split, CARD_STEPS);
        content.add(lblMessage, CARD_MESSAGE);

        add(north, BorderLayout.NORTH);
        add(content, BorderLayout.CENTER);

        recordings.addListener(recordingsListener);
        recordingsChanged();
    }

    /**
     * Called in the event dispatch thread when the emulation starts.
     */
    public void emulationStarted() {
        running = true;
        refresh(false);
    }

    /**
     * Called in the event dispatch thread when the emulation stops, also after each step. A live recording shows its
     * latest instruction.
     */
    public void emulationStopped() {
        running = false;
        Recording recording = selected();
        refresh(recording != null && recording.isLive());
    }

    /**
     * Stops listening to the recordings. The recordings are closed by their owner.
     */
    public void dispose() {
        disposed = true;
        loadGeneration++;
        recordings.removeListener(recordingsListener);
    }

    private JPanel createStepsPanel() {
        tblSteps.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tblSteps.setFillsViewportHeight(true);
        tblSteps.setShowGrid(false);
        tblSteps.setIntercellSpacing(new Dimension(0, 0));
        tblSteps.setDefaultRenderer(Object.class, new StepRenderer());
        tblSteps.getTableHeader().setReorderingAllowed(false);
        tblSteps.getAccessibleContext().setAccessibleName("Recorded instructions");
        tblSteps.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                showState();
            }
        });
        TableColumnModel columns = tblSteps.getColumnModel();
        columns.getColumn(StepsModel.COLUMN_INSTRUCTION).setPreferredWidth(220);
        columns.getColumn(StepsModel.COLUMN_CHANGES).setPreferredWidth(220);

        JToolBar paging = new JToolBar();
        paging.setFloatable(false);
        paging.setRollover(true);
        paging.setBorderPainted(false);
        paging.add(btnFirst);
        paging.add(btnPrevious);
        paging.add(Box.createHorizontalStrut(6));
        paging.add(lblPage);
        paging.add(Box.createHorizontalStrut(6));
        paging.add(btnNext);
        paging.add(btnLast);

        JPanel panel = new JPanel(new BorderLayout());
        panel.add(new JScrollPane(tblSteps), BorderLayout.CENTER);
        panel.add(paging, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel createStatePanel() {
        tblState.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tblState.setFillsViewportHeight(true);
        tblState.setShowGrid(false);
        tblState.setIntercellSpacing(new Dimension(0, 0));
        tblState.setDefaultRenderer(Object.class, new StateRenderer());
        tblState.getTableHeader().setReorderingAllowed(false);
        tblState.getAccessibleContext().setAccessibleName("State before and after the instruction");
        tblState.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = tblState.rowAtPoint(e.getPoint());
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && row >= 0
                        && stateModel.getRow(row).writeAddress >= 0 && btnFindWrite.isEnabled()) {
                    findPreviousWrite();
                }
            }
        });

        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.setRollover(true);
        toolbar.setBorderPainted(false);
        toolbar.add(btnShowUnchanged);
        toolbar.addSeparator();
        toolbar.add(btnFindWrite);

        JPanel panel = new JPanel(new BorderLayout());
        panel.add(toolbar, BorderLayout.NORTH);
        panel.add(new JScrollPane(tblState), BorderLayout.CENTER);
        panel.setPreferredSize(new Dimension(300, 200));
        return panel;
    }

    private Recording selected() {
        return (Recording) cmbRecordings.getSelectedItem();
    }

    private void recordingsChanged() {
        if (disposed) {
            return;
        }
        List<Recording> all = recordings.getRecordings();
        Recording selected = selected();
        List<Recording> items = new ArrayList<>();
        for (int i = 0; i < recordingsModel.getSize(); i++) {
            items.add(recordingsModel.getElementAt(i));
        }
        if (!items.equals(all)) {
            updatingRecordings = true;
            try {
                recordingsModel.removeAllElements();
                all.forEach(recordingsModel::addElement);
                if (selected != null && all.contains(selected)) {
                    recordingsModel.setSelectedItem(selected);
                } else {
                    recordingsModel.setSelectedItem(all.isEmpty() ? null : all.get(all.size() - 1));
                }
            } finally {
                updatingRecordings = false;
            }
        }
        cmbRecordings.repaint();
        refresh(false);
    }

    private void select(Recording recording) {
        recordingsChanged();
        if (selected() != recording) {
            cmbRecordings.setSelectedItem(recording);
        }
    }

    /**
     * @param latest true to show the latest instructions; otherwise the same page is shown again
     */
    private void refresh(boolean latest) {
        if (disposed) {
            return;
        }
        updateStatus();
        Recording recording = selected();
        if (recording == null) {
            showMessage("Record executed instructions to see how the program got to its state.");
        } else if (running && recording.isLive()) {
            showMessage("The instructions are shown when the emulation stops.");
        } else if (latest || recording != shown) {
            load(recording, LAST_PAGE, SELECT_LAST);
        } else {
            load(recording, pageNumber, selectedIndex().orElse(-1));
        }
        updateControls();
    }

    private void showMessage(String message) {
        loadGeneration++;
        shown = null;
        stepsShown = false;
        pageNumber = LAST_PAGE;
        pageCount = 0;
        stepsModel.clear();
        lblMessage.setText(message);
        cards.show(content, CARD_MESSAGE);
        updatePaging();
    }

    private void showPage(int page) {
        if (shown != null) {
            load(shown, page, page == LAST_PAGE ? SELECT_LAST : -1);
        }
    }

    /**
     * Reads a page in the background.
     *
     * @param page   number of the page, {@link #LAST_PAGE}, or {@link #PAGE_OF_STEP}
     * @param select index of the step to select, or {@link #SELECT_LAST}; the first row is selected if it is not there
     */
    private void load(Recording recording, int page, long select) {
        long generation = ++loadGeneration;
        new SwingWorker<Loaded, Void>() {
            @Override
            protected Loaded doInBackground() throws Exception {
                int count = recording.getPageCount();
                if (count == 0) {
                    return new Loaded(0, LAST_PAGE, null);
                }
                int number;
                if (page == PAGE_OF_STEP) {
                    number = recording.getPageOf(select);
                } else {
                    number = (page < 0 || page >= count) ? count - 1 : page;
                }
                return new Loaded(count, number, recording.getPage(number));
            }

            @Override
            protected void done() {
                if (generation != loadGeneration || disposed) {
                    return;
                }
                try {
                    show(recording, get(), select);
                } catch (ExecutionException e) {
                    LOGGER.warn("Could not read recording {}", recording.getName(), e.getCause());
                    showMessage("The recording cannot be read: " + describe(e.getCause()));
                } catch (InterruptedException | CancellationException e) {
                    LOGGER.debug("Reading of a recording was interrupted", e);
                }
                updateControls();
            }
        }.execute();
    }

    private void show(Recording recording, Loaded loaded, long select) {
        shown = recording;
        pageCount = loaded.count;
        pageNumber = loaded.number;
        if (loaded.page == null) {
            showMessage(recording.isLive() ? "Nothing is recorded yet." : "The recording is empty.");
            shown = recording;
            return;
        }
        stepsModel.show(recording.getHeader(), loaded.page, btnFold.isSelected());
        fitColumns();
        selectStep(select);
        stepsShown = true;
        cards.show(content, CARD_STEPS);
        updatePaging();
        updateStatus();
    }

    private void selectStep(long index) {
        int row = index == SELECT_LAST ? stepsModel.getRowCount() - 1 : stepsModel.rowOf(index);
        if (row < 0 && stepsModel.getRowCount() > 0) {
            row = 0;
        }
        if (row < 0) {
            tblSteps.clearSelection();
            showState();
            return;
        }
        tblSteps.setRowSelectionInterval(row, row);
        tblSteps.scrollRectToVisible(tblSteps.getCellRect(row, 0, true));
    }

    private OptionalLong selectedIndex() {
        int row = tblSteps.getSelectedRow();
        if (row < 0 || stepsModel.getPage() == null) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(stepsModel.getPage().getSteps().get(stepsModel.getRow(row).first).getIndex());
    }

    private void refold() {
        Page page = stepsModel.getPage();
        if (page != null && shown != null) {
            long index = selectedIndex().orElse(-1);
            stepsModel.show(shown.getHeader(), page, btnFold.isSelected());
            fitColumns();
            selectStep(index);
        }
    }

    private void fitColumns() {
        fitColumn(StepsModel.COLUMN_INDEX);
        fitColumn(StepsModel.COLUMN_ADDRESS);
    }

    private void fitColumn(int columnIndex) {
        TableColumn column = tblSteps.getColumnModel().getColumn(columnIndex);
        FontMetrics metrics = tblSteps.getFontMetrics(Constants.FONT_MONOSPACED);
        int width = tblSteps.getTableHeader().getFontMetrics(tblSteps.getTableHeader().getFont())
                .stringWidth(String.valueOf(column.getHeaderValue()));
        for (int row = 0; row < stepsModel.getRowCount(); row++) {
            width = Math.max(width, metrics.stringWidth(String.valueOf(stepsModel.getValueAt(row, columnIndex))));
        }
        column.setMinWidth(width + 16);
        column.setPreferredWidth(width + 16);
    }

    private void showState() {
        int row = tblSteps.getSelectedRow();
        if (row < 0 || shown == null || stepsModel.getPage() == null) {
            stateModel.clear();
        } else {
            stateModel.show(shown.getHeader(), stepsModel.getPage(), stepsModel.getRow(row),
                    btnShowUnchanged.isSelected());
        }
        updateControls();
    }

    private void updatePaging() {
        boolean paging = stepsShown && pageCount > 0;
        lblPage.setText(paging ? String.format(Locale.ROOT, "Page %,d of %,d", pageNumber + 1, pageCount) : "");
        btnFirst.setEnabled(paging && pageNumber > 0);
        btnPrevious.setEnabled(paging && pageNumber > 0);
        btnNext.setEnabled(paging && pageNumber < pageCount - 1);
        btnLast.setEnabled(paging && pageNumber < pageCount - 1);
    }

    private void updateControls() {
        Recording selected = selected();
        Optional<Recording> active = recordings.getActive();
        boolean idle = busy == 0;
        btnRecord.setEnabled(idle && active.isEmpty());
        btnPause.setEnabled(active.isPresent());
        btnPause.setSelected(active.map(Recording::isPaused).orElse(false));
        btnStop.setEnabled(idle && active.isPresent());
        btnOpen.setEnabled(idle);
        btnSave.setEnabled(idle && selected != null && !selected.isLive());
        btnRename.setEnabled(selected != null);
        btnRemove.setEnabled(idle && selected != null);
        btnFindWrite.setEnabled(idle && stepsShown && tblSteps.getSelectedRow() >= 0);
        cmbRecordings.setEnabled(recordingsModel.getSize() > 0);
    }

    private void updateStatus() {
        Recording recording = selected();
        if (recording == null) {
            lblStatus.setText(" ");
            return;
        }
        StringBuilder text = new StringBuilder("<html>").append(escape(recording.getDescription()));
        if (recording.isLive()) {
            text.append(" · ").append(recording.isPaused() ? "paused" : "recording");
        }
        if (!running || !recording.isLive()) {
            text.append(String.format(Locale.ROOT, " · %,d instructions", recording.getStepCount()));
        }
        recording.getWarning().ifPresent(warning -> text
                .append(" · <font color='").append(hex(WARNING_COLOR)).append("'>")
                .append(escape(warning)).append("</font>"));
        recording.getFailure().ifPresent(failure -> text
                .append(" · <font color='").append(hex(Constants.ERROR_COLOR)).append("'>")
                .append(escape(failure)).append("</font>"));
        lblStatus.setText(text.append("</html>").toString());
    }

    private void record() {
        NewRecordingDialog.ask(this, recordings.getHeader(), lastOptions, directory).ifPresent(options -> {
            lastOptions = options;
            options.getFile().map(Path::getParent).ifPresent(parent -> directory = parent);
            try {
                select(recordings.start(options));
            } catch (Exception e) {
                LOGGER.warn("Could not start a recording", e);
                dialogs.showError("The recording cannot be started: " + describe(e), "Record");
            }
        });
    }

    private void pause() {
        recordings.setPaused(btnPause.isSelected());
    }

    private void stop() {
        // Stopping waits for the emulation thread, which may wait for a slow disk
        background("Stop recording", () -> {
            try {
                return CompletableFuture.supplyAsync(recordings::stop).thenCompose(Function.identity()).join();
            } catch (CompletionException e) {
                throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
            }
        }, ignored -> recordingsChanged());
    }

    private void open() {
        dialogs.openFile("Open recording", directory, FILE_TYPES).ifPresent(path -> {
            directory = path.getParent();
            background("Open recording", () -> recordings.open(path), this::select);
        });
    }

    private void save() {
        Recording recording = selected();
        if (recording == null) {
            return;
        }
        dialogs.saveFile("Save recording", directory, FILE_TYPES).ifPresent(path -> {
            directory = path.getParent();
            background("Save recording", () -> {
                recordings.save(recording, path);
                return null;
            }, ignored -> {
            });
        });
    }

    private void rename() {
        Recording recording = selected();
        if (recording == null) {
            return;
        }
        dialogs.readString("Name:", "Rename recording", recording.getName())
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .ifPresent(name -> {
                    recording.setName(name);
                    cmbRecordings.repaint();
                });
    }

    private void remove() {
        Recording recording = selected();
        if (recording == null) {
            return;
        }
        String question = recording.isLive()
                ? "Stop and remove the recording \"" + recording.getName() + "\"?"
                : "Remove the recording \"" + recording.getName() + "\"? Instructions which are not saved are lost.";
        if (dialogs.ask(question, "Remove recording") == Dialogs.Answer.YES) {
            background("Remove recording", () -> {
                recordings.remove(recording);
                return null;
            }, ignored -> recordingsChanged());
        }
    }

    private void findPreviousWrite() {
        Recording recording = shown;
        Page page = stepsModel.getPage();
        int row = tblSteps.getSelectedRow();
        if (recording == null || page == null || row < 0) {
            return;
        }
        RecordingHeader header = recording.getHeader();
        long before = page.getSteps().get(stepsModel.getRow(row).first).getIndex();
        int stateRow = tblState.getSelectedRow();
        int address;
        if (stateRow >= 0 && stateModel.getRow(stateRow).writeAddress >= 0) {
            address = stateModel.getRow(stateRow).writeAddress;
        } else {
            Optional<String> text = dialogs.readString(
                    "Address of the memory:", "Find previous write", lastAddress
            ).map(String::trim);
            if (text.isEmpty() || text.get().isEmpty()) {
                return;
            }
            long parsed;
            try {
                parsed = Numbers.parseLong(text.get());
            } catch (NumberFormatException e) {
                parsed = -1;
            }
            long max = (1L << header.getAddressBits()) - 1;
            if (parsed < 0 || parsed > max) {
                dialogs.showError("Enter an address from " + header.formatAddress(0) + " to "
                        + Numbers.formatHex(max, header.getAddressBits()) + ".", "Find previous write");
                return;
            }
            address = (int) parsed;
        }
        lastAddress = header.formatAddress(address);
        background("Find previous write", () -> recording.findPreviousWrite(address, before), found -> {
            if (found.isPresent()) {
                if (recording == shown) {
                    load(recording, PAGE_OF_STEP, found.getAsLong());
                }
            } else {
                dialogs.showInfo(String.format(Locale.ROOT,
                        "No recorded instruction before #%,d wrote to %s.", before, header.formatAddress(address)
                ), "Find previous write");
            }
        });
    }

    private <T> void background(String title, Callable<T> task, Consumer<T> then) {
        busy++;
        updateControls();
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return task.call();
            }

            @Override
            protected void done() {
                busy--;
                try {
                    T result = get();
                    if (!disposed) {
                        then.accept(result);
                    }
                } catch (ExecutionException e) {
                    LOGGER.warn("{} failed", title, e.getCause());
                    if (!disposed) {
                        dialogs.showError(describe(e.getCause()), title);
                        recordingsChanged();
                    }
                } catch (InterruptedException | CancellationException e) {
                    LOGGER.debug("{} was interrupted", title, e);
                }
                if (!disposed) {
                    updateControls();
                }
            }
        }.execute();
    }

    private static String describe(Throwable e) {
        if (e instanceof NoSuchFileException) {
            return "The file does not exist: " + ((NoSuchFileException) e).getFile();
        }
        if (e instanceof AccessDeniedException) {
            return "The file cannot be accessed: " + ((AccessDeniedException) e).getFile();
        }
        return e.getMessage() == null ? e.toString() : e.getMessage();
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String hex(Color color) {
        return String.format("#%06x", color.getRGB() & 0xFFFFFF);
    }

    private static final class Loaded {
        final int count;
        final int number;
        final Page page;

        Loaded(int count, int number, Page page) {
            this.count = count;
            this.number = number;
            this.page = page;
        }
    }

    private static final class RecordingRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected,
                                                      boolean cellHasFocus) {
            super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value instanceof Recording) {
                Recording recording = (Recording) value;
                String state = recording.isLive() ? (recording.isPaused() ? " (paused)" : " (recording)") : "";
                setText(recording.getName() + state);
                setToolTipText(recording.getDescription());
            } else {
                setText("No recordings");
            }
            return this;
        }
    }

    private static Color stripe(int row) {
        return row % 2 == 0 ? Constants.DEBUGTABLE_COLOR_ROW_ODD : Constants.DEBUGTABLE_COLOR_ROW_EVEN;
    }

    private final class StepRenderer extends DefaultTableCellRenderer {
        private final Font fold = Constants.FONT_MONOSPACED.deriveFont(Font.ITALIC);

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, false, row, column);
            StepsModel.Row steps = stepsModel.getRow(row);
            Step first = stepsModel.getPage().getSteps().get(steps.first);
            setFont(steps.isFold() ? fold : Constants.FONT_MONOSPACED);
            setHorizontalAlignment(column == StepsModel.COLUMN_INDEX ? RIGHT : LEFT);
            if (!isSelected) {
                setForeground(steps.isFold() ? Constants.HINT_COLOR : table.getForeground());
                setBackground(stripe(row));
            }
            boolean separated = !steps.isFold() && first.isDiscontinuous();
            setBorder(BorderFactory.createCompoundBorder(
                    separated && row > 0
                            ? BorderFactory.createMatteBorder(1, 0, 0, 0, SEPARATOR_COLOR)
                            : BorderFactory.createEmptyBorder(1, 0, 0, 0),
                    BorderFactory.createEmptyBorder(0, 4, 0, 4)
            ));
            if (steps.isFold()) {
                setToolTipText("<html>" + stepsModel.describeFold(row) + "<br>Turn folding off to see each instruction.");
            } else if (separated) {
                setToolTipText(first.getGap().isEmpty()
                        ? "It does not follow the previous recorded instruction"
                        : "It does not follow the previous recorded instruction; registers changed in between");
            } else if (column == StepsModel.COLUMN_CHANGES && !String.valueOf(value).isEmpty()) {
                setToolTipText(String.valueOf(value));
            } else {
                setToolTipText(null);
            }
            return this;
        }
    }

    private final class StateRenderer extends DefaultTableCellRenderer {
        private final Font bold = Constants.FONT_MONOSPACED.deriveFont(Font.BOLD);

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, false, row, column);
            StateModel.Row state = stateModel.getRow(row);
            setFont(column == 2 && state.changed ? bold : Constants.FONT_MONOSPACED);
            if (!isSelected) {
                setBackground(stripe(row));
            }
            setBorder(BorderFactory.createEmptyBorder(1, 4, 0, 4));
            setToolTipText(state.toolTip != null ? state.toolTip
                    : state.writeAddress >= 0 ? "Double-click to find the previous write to this address" : null);
            return this;
        }
    }
}
