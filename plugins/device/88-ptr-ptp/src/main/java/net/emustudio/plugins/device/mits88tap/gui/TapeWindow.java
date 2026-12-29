/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88tap.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Progress;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.mits88tap.DeviceImpl;
import net.emustudio.plugins.device.mits88tap.PaperTapeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Window with paper tapes in a directory, the reader and the punch. The user changes the tapes here.
 */
public final class TapeWindow {
    private static final Logger LOGGER = LoggerFactory.getLogger(TapeWindow.class);
    private static final String NO_TAPE = "none";
    private static final FileType TAPE_TYPE = new FileType(
            "Paper tapes", "pt", "ptp", "tap", "hex", "bin", "bas", "txt"
    );

    private final PluginSettings settings;
    private final PaperTapeUnit tape;
    private final Dialogs dialogs;
    private final Window window;

    private final TextField directoryField;
    private final ListBox<Path> tapes;
    private final Label emptyHint;
    private final Button loadSelected;

    private final Button rewind;
    private final Button ejectReader;
    private final TextField readerFile;
    private final Progress readerProgress;

    private final Button ejectPunch;
    private final TextField punchFile;
    private final TextField punchedCount;

    private Path directory; // UI thread only

    /**
     * Creates the window.
     *
     * @param title          title of the plugin
     * @param applicationApi emuStudio API
     * @param settings       settings, where the directory is saved
     * @param tape           reader and punch
     */
    public TapeWindow(String title, ApplicationApi applicationApi, PluginSettings settings, PaperTapeUnit tape) {
        this.settings = Objects.requireNonNull(settings);
        this.tape = Objects.requireNonNull(tape);
        this.dialogs = applicationApi.getDialogs();
        this.directory = DeviceImpl.inMedia(settings.getPath(DeviceImpl.TAPE_DIRECTORY).orElse(Path.of("")))
                .toAbsolutePath();
        this.window = applicationApi.getGUI().window(title);

        Split split = window.splitRow().ratio(0.5).grow();
        Section available = split.first().section("Available tapes").grow();
        Panel directoryRow = available.row();
        directoryField = directoryRow.textField("").length(24).editable(false).grow();
        directoryRow.button("Browse...", this::chooseDirectory).icon(icon("open-file"));
        tapes = available.listBox(List.<Path>of())
                .format(path -> path.getFileName().toString())
                .onOpen(this::loadReader)
                .grow();
        emptyHint = available.label("").style(Style.MUTED);
        Panel tapesRow = available.row();
        loadSelected = tapesRow.button("Load to reader", () -> tapes.getSelected().ifPresent(this::loadReader))
                .icon(icon("load"))
                .tooltip("Put the selected tape to the reader (or double-click the tape)");
        tapes.onSelect(path -> loadSelected.enabled(true));
        tapesRow.button("Refresh", this::showDirectory).icon(icon("refresh")).tooltip("Read the directory again");

        Section reader = split.second().section("Reader");
        Toolbar readerToolbar = reader.toolbar();
        readerToolbar.button("Load file...", this::chooseReaderTape)
                .icon(icon("open-file"))
                .tooltip("Put a tape from any directory to the reader");
        rewind = readerToolbar.button("Rewind", tape::rewindReader)
                .icon(icon("rewind"))
                .tooltip("Move the tape to its beginning");
        ejectReader = readerToolbar.button("Eject", tape::detachReader)
                .icon(icon("eject"))
                .tooltip("Take the tape out of the reader");
        readerFile = reader.textField("Tape").editable(false);
        readerProgress = reader.progress("Read");

        Section punch = split.second().section("Punch");
        Toolbar punchToolbar = punch.toolbar();
        punchToolbar.button("New tape...", this::createPunchTape)
                .icon(icon("add"))
                .tooltip("Put an empty tape to the punch");
        ejectPunch = punchToolbar.button("Eject", tape::detachPunch)
                .icon(icon("eject"))
                .tooltip("Take the tape out of the punch and close the file");
        punchFile = punch.textField("Tape").editable(false);
        punchedCount = punch.textField("Size").length(12).editable(false);

        showDirectory();
        tape.setChangeListener(this::update);
    }

    private static URL icon(String name) {
        return TapeWindow.class.getResource("icons/" + name + ".svg");
    }

    /**
     * Opens the window, or brings it to the front.
     */
    public void show() {
        window.show();
        update();
    }

    private void update() {
        if (!window.isOpen()) {
            return;
        }
        Optional<Path> reader = tape.getReaderPath();
        int length = tape.getReaderLength();
        int position = tape.getReaderPosition();
        showTape(readerFile, reader);
        readerProgress.value(length == 0 ? 0 : (double) position / length).text(position + " / " + length + " B");
        rewind.enabled(reader.isPresent());
        ejectReader.enabled(reader.isPresent());

        Optional<Path> punch = tape.getPunchPath();
        showTape(punchFile, punch);
        punchedCount.text(tape.getPunchedCount() + " B");
        ejectPunch.enabled(punch.isPresent());
    }

    private static void showTape(TextField field, Optional<Path> path) {
        field.text(path.map(Path::getFileName).map(Path::toString).orElse(NO_TAPE))
                .tooltip(path.map(Path::toString).orElse(""));
    }

    private void chooseDirectory() {
        dialogs.chooseDirectory("Directory with paper tapes", directory).ifPresent(path -> {
            directory = path.toAbsolutePath();
            settings.set(DeviceImpl.TAPE_DIRECTORY, directory);
            showDirectory();
        });
    }

    private void showDirectory() {
        directoryField.text(directory.toString()).tooltip(directory.toString());
        List<Path> found = List.of();
        String hint = "No paper tapes in this directory";
        try (Stream<Path> files = Files.list(directory)) {
            found = files
                    .filter(TAPE_TYPE::matches)
                    .filter(Files::isRegularFile)
                    .sorted((a, b) -> a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString()))
                    .collect(Collectors.toList());
        } catch (IOException e) {
            LOGGER.warn("Cannot read directory {}", directory, e);
            hint = "Cannot read this directory";
        }
        tapes.items(found);
        emptyHint.text(hint).visible(found.isEmpty());
        loadSelected.enabled(tapes.getSelected().isPresent());
    }

    private void chooseReaderTape() {
        dialogs.openFile("Load a tape to the reader", directory, List.of(TAPE_TYPE)).ifPresent(this::loadReader);
    }

    private void loadReader(Path path) {
        load(path, tape::attachReader);
    }

    private void createPunchTape() {
        dialogs.saveFile("New tape for the punch", directory, List.of(TAPE_TYPE)).ifPresent(path -> {
            load(path, tape::attachPunch);
            showDirectory();
        });
    }

    private void load(Path path, TapeAction action) {
        try {
            action.run(path);
        } catch (IOException e) {
            dialogs.showError("Cannot use the tape " + path + ": " + e.getMessage(), "Paper tape");
        }
    }

    private interface TapeAction {
        void run(Path path) throws IOException;
    }
}
