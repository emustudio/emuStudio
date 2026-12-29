/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.recording;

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
import net.emustudio.emulib.ui.NumberField;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Window;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Asks what to record.
 */
final class NewRecordingDialog {
    private static final String TITLE = "New recording";
    private static final String KEEP_LAST = "Last";
    private static final String KEEP_FIRST = "First";
    private static final String KEEP_ALL = "All, to a file";
    private static final FileType FILE_TYPE = new FileType("emuStudio recordings", Recordings.EXTENSION);
    private static final int LINE_LENGTH = 64;

    private final Dialogs dialogs;
    private final RecordingHeader header;
    private final long maxAddress;
    private final Window window;
    private final Choice<String> keep;
    private final NumberField count;
    private final Label instructions;
    private final TextField file;
    private final Button browse;
    private final Toggle range;
    private final TextField from;
    private final TextField to;
    private final Label error;

    private Path confirmedFile;
    private Path directory;
    private RecordingOptions result;

    private NewRecordingDialog(GUI gui, Dialogs dialogs, RecordingHeader header, RecordingOptions previous,
                               Path directory) {
        this.dialogs = dialogs;
        this.header = header;
        this.maxAddress = (1L << header.getAddressBits()) - 1;
        this.directory = directory;

        this.window = gui.dialog(TITLE);
        Panel keepRow = window.row("Keep:");
        this.keep = keepRow.choice("", List.of(KEEP_LAST, KEEP_FIRST, KEEP_ALL)).select(KEEP_LAST);
        this.count = keepRow.numberField("", 1, RecordingOptions.MAX_COUNT)
                .value(RecordingOptions.DEFAULT_COUNT)
                .tooltip("Number of instructions");
        this.instructions = keepRow.label("instructions");
        Panel fileRow = window.row("File:");
        this.file = fileRow.textField("").grow();
        this.browse = fileRow.button("Browse...", this::browse);

        this.range = window.toggle("Only instructions at addresses");
        Panel addresses = window.row();
        this.from = addresses.textField("From:").length(10)
                .text(header.formatAddress(0))
                .tooltip("First address; for example 0x100 or 256");
        this.to = addresses.textField("To:").length(10)
                .text(Numbers.formatHex(maxAddress, header.getAddressBits()))
                .tooltip("Last address; for example 0x1FF or 511");

        window.label("The emulation runs slower while it is recorded. Recorded instructions are shown when the emulation "
                + "stops.").wrap(LINE_LENGTH).style(Style.MUTED);
        this.error = window.label("").wrap(LINE_LENGTH).style(Style.ERROR);
        Panel buttons = window.row();
        buttons.label("").grow();
        buttons.button("Record", this::record).primary();
        buttons.button("Cancel", window::close);

        if (previous != null) {
            fill(previous);
        }
        keep.onChange(item -> updateFields());
        range.onChange(on -> updateFields());
        updateFields();
    }

    /**
     * @param gui       makes the window
     * @param dialogs   asks for a file
     * @param header    describes the emulated CPU
     * @param previous  options of the previous recording, or null
     * @param directory where to look for a file first
     * @return options of the new recording; empty if the user cancelled it
     */
    static Optional<RecordingOptions> ask(GUI gui, Dialogs dialogs, RecordingHeader header, RecordingOptions previous,
                                          Path directory) {
        NewRecordingDialog dialog = new NewRecordingDialog(gui, dialogs, header, previous, directory);
        dialog.window.show();
        return Optional.ofNullable(dialog.result);
    }

    private void fill(RecordingOptions options) {
        switch (options.getKeep()) {
            case LAST:
                keep.select(KEEP_LAST);
                count.value(options.getCount());
                break;
            case FIRST:
                keep.select(KEEP_FIRST);
                count.value(options.getCount());
                break;
            default:
                keep.select(KEEP_ALL);
        }
        options.getFile().ifPresent(path -> file.text(path.toString()));
        if (options.hasRange()) {
            range.on(true);
            from.text(header.formatAddress(options.getFrom()));
            to.text(header.formatAddress(options.getTo()));
        }
    }

    private String kept() {
        return keep.getSelected().orElse(KEEP_LAST);
    }

    private void updateFields() {
        boolean toFile = kept().equals(KEEP_ALL);
        count.enabled(!toFile);
        instructions.enabled(!toFile);
        file.enabled(toFile);
        browse.enabled(toFile);
        from.enabled(range.isOn());
        to.enabled(range.isOn());
        error.text("");
    }

    private void browse() {
        dialogs.saveFile("Record to file", startDirectory(), List.of(FILE_TYPE))
                .ifPresent(chosen -> {
                    confirmedFile = chosen; // the file dialog asked whether to overwrite it
                    directory = chosen.getParent();
                    file.text(chosen.toString());
                    error.text("");
                });
    }

    private Path startDirectory() {
        try {
            return typedFile().map(Path::getParent).orElse(directory);
        } catch (IllegalArgumentException e) {
            return directory;
        }
    }

    private Optional<Path> typedFile() {
        String text = file.getText().trim();
        if (text.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(withExtension(Path.of(text).toAbsolutePath()));
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("The file name is not valid.");
        }
    }

    private static Path withExtension(Path path) {
        String name = path.getFileName().toString();
        return name.toLowerCase(Locale.ROOT).endsWith("." + Recordings.EXTENSION)
                ? path : path.resolveSibling(name + "." + Recordings.EXTENSION);
    }

    private boolean canWrite(Path path) {
        if (path.equals(confirmedFile) || Files.notExists(path)
                || dialogs.ask("File " + path + " already exists. Overwrite it?", TITLE) == Dialogs.Answer.YES) {
            confirmedFile = path;
            return true;
        }
        return false;
    }

    private void record() {
        try {
            RecordingOptions options;
            switch (kept()) {
                case KEEP_LAST:
                    options = RecordingOptions.last(count.getValue());
                    break;
                case KEEP_FIRST:
                    options = RecordingOptions.first(count.getValue());
                    break;
                default:
                    Path path = typedFile().orElseThrow(() -> new IllegalArgumentException("Choose the file."));
                    if (!canWrite(path)) {
                        return;
                    }
                    options = RecordingOptions.toFile(path);
            }
            if (range.isOn()) {
                int first = address(from);
                int last = address(to);
                if (last < first) {
                    throw new IllegalArgumentException("The first address must not be higher than the last one.");
                }
                options = options.withRange(first, last);
            }
            result = options;
            window.close();
        } catch (IllegalArgumentException e) {
            error.text(e.getMessage());
        }
    }

    private int address(TextField field) {
        long address;
        try {
            address = Numbers.parseLong(field.getText().trim());
        } catch (NumberFormatException e) {
            address = -1;
        }
        if (address < 0 || address > maxAddress) {
            field.focus();
            throw new IllegalArgumentException("Enter an address from " + header.formatAddress(0) + " to "
                    + Numbers.formatHex(maxAddress, header.getAddressBits()) + ".");
        }
        return (int) address;
    }
}
