/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.recording;

import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.recording.Page;
import net.emustudio.application.recording.Recording;
import net.emustudio.application.recording.RecordingHeader;
import net.emustudio.application.recording.RecordingOptions;
import net.emustudio.application.recording.Recordings;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Toolbar;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.nio.file.AccessDeniedException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/**
 * Records executed instructions and shows the recordings.
 * <p>
 * A live recording is read only while the emulation is stopped. Files are read and written in the background. Everything
 * else runs in the event dispatch thread.
 */
public final class RecordingPanel {
    private static final Logger LOGGER = LoggerFactory.getLogger(RecordingPanel.class);
    private static final List<FileType> FILE_TYPES = List.of(new FileType("emuStudio recordings", Recordings.EXTENSION));
    private static final int LAST_PAGE = -1;
    private static final int PAGE_OF_STEP = -2;
    private static final long SELECT_LAST = Long.MAX_VALUE;
    private static final int LONGEST_MESSAGE_LINE = 50;

    private final Recordings recordings;
    private final GUI gui;
    private final Dialogs dialogs;
    private final Runnable recordingsListener = () -> SwingUtilities.invokeLater(this::recordingsChanged);

    private final Panel panel;
    private final Choice<Recording> recordingChoice;
    private final Button record;
    private final Toggle pause;
    private final Button stop;
    private final Button open;
    private final Button save;
    private final Button rename;
    private final Button remove;
    private final Toggle fold;
    private final Toggle showUnchanged;
    private final Button first;
    private final Button previous;
    private final Button next;
    private final Button last;
    private final Button findWrite;
    private final Label status;
    private final Label warning;
    private final Label failure;
    private final Label pageLabel;
    private final Label message;
    private final Split content;
    private final StepsModel stepsModel = new StepsModel();
    private final Table steps;
    private final StateModel stateModel = new StateModel();
    private final Table state;

    private boolean running;
    private boolean disposed;
    private boolean stepsShown;
    private int busy;
    private Recording shown;
    private int pageNumber = LAST_PAGE;
    private int pageCount;
    private long loadGeneration;
    private RecordingOptions lastOptions;
    private Path directory = Path.of(System.getProperty("user.home"));
    private String lastAddress = "";

    /**
     * @param recordings recordings
     * @param gui        makes the panel and dialogs
     * @param dialogs    asks for files and shows errors
     */
    public RecordingPanel(Recordings recordings, GUI gui, Dialogs dialogs) {
        this.recordings = Objects.requireNonNull(recordings);
        this.gui = Objects.requireNonNull(gui);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.panel = gui.panel();

        Toolbar toolbar = panel.toolbar();
        this.record = toolbar.button("Record executed instructions...", this::record).icon(GuiUtils.icon("record.svg"));
        this.pause = toolbar.toggle("Pause the recording").icon(GuiUtils.icon("pause.svg"))
                .onChange(recordings::setPaused);
        this.stop = toolbar.button("Stop the recording", this::stop).icon(GuiUtils.icon("stop.svg"));
        toolbar.separator();
        this.recordingChoice = toolbar.choice("", List.<Recording>of())
                .format(RecordingPanel::title)
                .itemTooltip(Recording::getDescription)
                .onChange(recording -> {
                    shown = null;
                    refresh(true);
                });
        this.open = toolbar.button("Open a recording...", this::open).icon(GuiUtils.icon("emulation/open-recording.svg"));
        this.save = toolbar.button("Save the recording...", this::save).icon(GuiUtils.icon("emulation/save-recording.svg"));
        this.rename = toolbar.button("Rename the recording...", this::rename).icon(GuiUtils.icon("emulation/edit-recording.svg"));
        this.remove = toolbar.button("Remove the recording", this::remove).icon(GuiUtils.icon("emulation/delete-recording.svg"));

        Panel statusRow = panel.row();
        this.status = statusRow.label("");
        this.warning = statusRow.label("").style(Style.WARNING);
        this.failure = statusRow.label("").style(Style.ERROR);
        this.message = panel.label("").wrap(LONGEST_MESSAGE_LINE).style(Style.MUTED);

        this.content = panel.splitColumn().ratio(0.7).grow();
        this.steps = content.first().table(stepsModel).wholeRows().style(Style.MONOSPACE).grow()
                .onSelect((row, column) -> showState());
        Toolbar paging = content.first().toolbar();
        this.first = paging.button("First page", () -> showPage(0)).icon(GuiUtils.icon("page-first.svg"));
        this.previous = paging.button("Previous page", () -> showPage(pageNumber - 1))
                .icon(GuiUtils.icon("page-back.svg"));
        this.pageLabel = paging.label("");
        this.next = paging.button("Next page", () -> showPage(pageNumber + 1)).icon(GuiUtils.icon("page-forward.svg"));
        this.last = paging.button("Last page", () -> showPage(LAST_PAGE)).icon(GuiUtils.icon("page-last.svg"));
        paging.separator();
        this.fold = paging.toggle("Fold repeated instructions").icon(GuiUtils.icon("emulation/fold.svg"))
                .on(true)
                .onChange(on -> refold());

        Toolbar stateToolbar = content.second().toolbar();
        this.showUnchanged = stateToolbar.toggle("Show also registers which did not change").icon(GuiUtils.icon("emulation/show.svg"))
                .onChange(on -> showState());
        stateToolbar.separator();
        this.findWrite = stateToolbar.button("Find previous write...", this::findPreviousWrite)
                .icon(GuiUtils.icon("find.svg"))
                .tooltip("Find the latest earlier instruction which wrote to the memory at an address");
        this.state = content.second().table(stateModel).wholeRows().style(Style.MONOSPACE).grow()
                .onOpen((row, column) -> {
                    if (row < stateModel.getRowCount() && stateModel.getRow(row).memoryAddress >= 0) {
                        findPreviousWrite();
                    }
                });

        recordings.addListener(recordingsListener);
        recordingsChanged();
    }

    /**
     * @return panel with everything; it can be in one place only
     */
    public Panel getPanel() {
        return panel;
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

    private static String title(Recording recording) {
        String state = recording.isLive() ? (recording.isPaused() ? " (paused)" : " (recording)") : "";
        return recording.getName() + state;
    }

    private Recording selected() {
        return recordingChoice.getSelected().orElse(null);
    }

    private void recordingsChanged() {
        if (disposed) {
            return;
        }
        List<Recording> all = recordings.getRecordings();
        Recording selected = selected();
        recordingChoice.items(all); // also when only names or states of the recordings changed
        if ((selected == null || !all.contains(selected)) && !all.isEmpty()) {
            recordingChoice.select(all.get(all.size() - 1));
        }
        refresh(false);
    }

    private void select(Recording recording) {
        recordingsChanged();
        if (selected() != recording) {
            recordingChoice.select(recording);
            shown = null;
            refresh(true);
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

    private void showMessage(String text) {
        loadGeneration++;
        shown = null;
        stepsShown = false;
        pageNumber = LAST_PAGE;
        pageCount = 0;
        stepsModel.clear();
        steps.update();
        message.text(text).visible(true);
        content.visible(false);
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
        stepsModel.show(recording.getHeader(), loaded.page, fold.isOn());
        steps.update();
        selectStep(select);
        stepsShown = true;
        message.visible(false);
        content.visible(true);
        updatePaging();
        updateStatus();
    }

    private void selectStep(long index) {
        int row = index == SELECT_LAST ? stepsModel.getRowCount() - 1 : stepsModel.rowOf(index);
        if (row < 0 && stepsModel.getRowCount() > 0) {
            row = 0;
        }
        if (row < 0) {
            steps.clearSelection();
        } else {
            steps.select(row, 0);
        }
        showState();
    }

    /**
     * @return selected row of the steps, or -1
     */
    private int selectedRow() {
        int row = steps.getSelectedRow();
        return (stepsModel.getPage() != null && row < stepsModel.getRowCount()) ? row : -1;
    }

    private OptionalLong selectedIndex() {
        int row = selectedRow();
        if (row < 0) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(stepsModel.getPage().getSteps().get(stepsModel.getRow(row).first).getIndex());
    }

    private void refold() {
        Page page = stepsModel.getPage();
        if (page != null && shown != null) {
            long index = selectedIndex().orElse(-1);
            stepsModel.show(shown.getHeader(), page, fold.isOn());
            steps.update();
            selectStep(index);
        }
    }

    private void showState() {
        int row = selectedRow();
        if (row < 0 || shown == null) {
            stateModel.clear();
        } else {
            stateModel.show(shown.getHeader(), stepsModel.getPage(), stepsModel.getRow(row), showUnchanged.isOn());
        }
        state.clearSelection().update();
        updateControls();
    }

    private void updatePaging() {
        boolean paging = stepsShown && pageCount > 0;
        pageLabel.text(paging ? String.format(Locale.ROOT, "Page %,d of %,d", pageNumber + 1, pageCount) : "");
        first.enabled(paging && pageNumber > 0);
        previous.enabled(paging && pageNumber > 0);
        next.enabled(paging && pageNumber < pageCount - 1);
        last.enabled(paging && pageNumber < pageCount - 1);
    }

    private void updateControls() {
        Recording selected = selected();
        Optional<Recording> active = recordings.getActive();
        boolean idle = busy == 0;
        record.enabled(idle && active.isEmpty());
        pause.enabled(active.isPresent()).on(active.map(Recording::isPaused).orElse(false));
        stop.enabled(idle && active.isPresent());
        open.enabled(idle);
        save.enabled(idle && selected != null && !selected.isLive());
        rename.enabled(selected != null);
        remove.enabled(idle && selected != null);
        findWrite.enabled(idle && stepsShown && selectedRow() >= 0);
        recordingChoice.enabled(selected != null);
    }

    private void updateStatus() {
        Recording recording = selected();
        StringBuilder text = new StringBuilder();
        if (recording != null) {
            text.append(recording.getDescription());
            if (recording.isLive()) {
                text.append(" · ").append(recording.isPaused() ? "paused" : "recording");
            }
            if (!running || !recording.isLive()) {
                text.append(String.format(Locale.ROOT, " · %,d instructions", recording.getStepCount()));
            }
        }
        status.text(text.toString());
        showIfPresent(warning, Optional.ofNullable(recording).flatMap(Recording::getWarning));
        showIfPresent(failure, Optional.ofNullable(recording).flatMap(Recording::getFailure));
    }

    private static void showIfPresent(Label label, Optional<String> text) {
        label.text(text.orElse("")).visible(text.isPresent());
    }

    private void record() {
        NewRecordingDialog.ask(gui, dialogs, recordings.getHeader(), lastOptions, directory).ifPresent(options -> {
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

    private void stop() {
        // Stopping waits for the emulation thread, which may wait for a slow disk
        background("Stop recording", () -> {
            try {
                return recordings.stop().join();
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
                    recordingsChanged(); // shows the new name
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
        int row = selectedRow();
        if (recording == null || row < 0 || busy > 0) {
            return;
        }
        RecordingHeader header = recording.getHeader();
        long before = page.getSteps().get(stepsModel.getRow(row).first).getIndex();
        int stateRow = state.getSelectedRow();
        int address;
        if (stateRow >= 0 && stateRow < stateModel.getRowCount() && stateModel.getRow(stateRow).memoryAddress >= 0) {
            address = stateModel.getRow(stateRow).memoryAddress;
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
}
