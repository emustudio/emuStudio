/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88tap.gui;

import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Progress;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.mits88tap.PaperTapeUnit;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Window of the device. The user changes the tapes here.
 */
public final class TapeWindow {
    private static final List<FileType> TAPE_TYPES = List.of(
            new FileType("Paper tapes", "pt", "ptp", "tap", "hex", "bin", "bas", "txt")
    );

    private final PaperTapeUnit tape;
    private final Dialogs dialogs;
    private final Window window;
    private final TextField readerFile;
    private final Progress readerProgress;
    private final Button rewind;
    private final Button eject;
    private final TextField punchFile;
    private final TextField punchedCount;
    private final Button close;
    private Path directory; // UI thread only

    public TapeWindow(GUI gui, Dialogs dialogs, String title, PaperTapeUnit tape) {
        this.tape = Objects.requireNonNull(tape);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.window = gui.window(title);

        Section reader = window.section("Reader");
        readerFile = reader.textField("Tape").length(40).editable(false);
        readerProgress = reader.progress("Read");
        Panel readerButtons = reader.row();
        readerButtons.button("Load...", this::loadReader).tooltip("Puts a tape to the reader");
        rewind = readerButtons.button("Rewind", tape::rewindReader).tooltip("Moves the tape to its beginning");
        eject = readerButtons.button("Eject", tape::detachReader).tooltip("Removes the tape from the reader");

        Section punch = window.section("Punch");
        punchFile = punch.textField("Tape").length(40).editable(false);
        punchedCount = punch.textField("Punched bytes").length(10).editable(false);
        Panel punchButtons = punch.row();
        punchButtons.button("New tape...", this::loadPunch).tooltip("Puts an empty tape to the punch");
        close = punchButtons.button("Eject", tape::detachPunch).tooltip("Removes the tape from the punch and closes the file");

        tape.setChangeListener(this::update);
    }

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
        readerFile.text(reader.map(Path::toString).orElse("none"));
        readerProgress.value(length == 0 ? 0 : (double) position / length).text(position + " / " + length + " B");
        rewind.enabled(reader.isPresent());
        eject.enabled(reader.isPresent());

        Optional<Path> punch = tape.getPunchPath();
        punchFile.text(punch.map(Path::toString).orElse("none"));
        punchedCount.text(String.valueOf(tape.getPunchedCount()));
        close.enabled(punch.isPresent());
    }

    private void loadReader() {
        dialogs.openFile("Load a tape to the reader", directory, TAPE_TYPES)
                .ifPresent(path -> load(path, tape::attachReader));
    }

    private void loadPunch() {
        dialogs.saveFile("New tape for the punch", directory, TAPE_TYPES)
                .ifPresent(path -> load(path, tape::attachPunch));
    }

    private void load(Path path, TapeAction action) {
        directory = path.toAbsolutePath().getParent();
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
