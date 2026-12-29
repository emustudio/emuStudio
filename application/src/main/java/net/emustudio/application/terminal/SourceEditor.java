/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.terminal;

import net.emustudio.application.ui.AbstractContainer;
import net.emustudio.application.ui.EditorText;
import net.emustudio.application.ui.EditorWidget;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Toolbar;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Editor of one source file with its toolbars. Everything runs in the UI thread.
 */
final class SourceEditor {
    private static final Logger LOGGER = LoggerFactory.getLogger(SourceEditor.class);
    private static final String CHANGED = " *";

    private final Dialogs dialogs;
    private final List<FileType> types;

    private EditorWidget editor;
    private EditorText text;
    private Label title;
    private Button undo;
    private Button redo;
    private Button cut;
    private Button copy;

    private Path file; // null if the text was not saved yet
    private Charset charset = StandardCharsets.UTF_8;
    private FileTime fileTime; // when the file was changed the last time, as this editor knows it; null if it is unknown
    private String searched = "";

    SourceEditor(Dialogs dialogs, List<FileType> types) {
        this.dialogs = Objects.requireNonNull(dialogs);
        this.types = List.copyOf(types);
    }

    /**
     * Adds the toolbars and the name of the file.
     */
    void buildToolbars(Container<?> container) {
        Toolbar fileBar = container.toolbar();
        button(fileBar, "New", "New file", Key.ctrl('N'), this::newFile);
        button(fileBar, "Open", "Open a file", Key.ctrl('O'), this::openFile);
        button(fileBar, "Save", "Save the file", Key.ctrl('S'), this::save);
        fileBar.button("Save as", this::saveAs).tooltip("Save the text to another file");
        fileBar.separator();
        undo = button(fileBar, "Undo", "Undo the last change", Key.ctrl('Z'), () -> text.undo());
        redo = button(fileBar, "Redo", "Make the undone change again", Key.ctrl('Y'), () -> text.redo());

        Toolbar editBar = container.toolbar();
        cut = button(editBar, "Cut", "Cut the selected text", Key.ctrl('X'), () -> text.cut());
        copy = button(editBar, "Copy", "Copy the selected text", Key.ctrl('C'), () -> text.copy());
        button(editBar, "Paste", "Paste the text cut or copied in this editor", Key.ctrl('V'), () -> text.paste());
        editBar.separator();
        button(editBar, "Find", "Find a text, ignoring case", Key.ctrl('F'), this::find);
        button(editBar, "Next", "Find the next occurrence", Key.ctrl('G'), this::findNext);
        button(editBar, "Replace", "Replace all occurrences of a text", Key.ctrl('R'), this::replace);

        title = container.label("").shorten();
    }

    private static Button button(Toolbar toolbar, String name, String tooltip, Key key, Runnable action) {
        return toolbar.button(name, action).shortcut(key).tooltip(tooltip + " (" + key + ")");
    }

    /**
     * Adds the text. Call it after {@link #buildToolbars(Container)}.
     */
    void buildText(Container<?> container) {
        editor = ((AbstractContainer<?>) container).editor()
                .tooltip("Tab writes a tab; Escape leaves the text; Shift+arrows select")
                .grow();
        text = editor.getText();
        editor.onChange(this::refresh);
        refresh();
    }

    /**
     * Opens a file. The current text is lost.
     *
     * @throws IOException if the file cannot be read; the current text is kept then
     */
    void open(Path file) throws IOException {
        FileTime newTime = Files.getLastModifiedTime(file);
        byte[] bytes = Files.readAllBytes(file);
        Charset newCharset = StandardCharsets.UTF_8;
        String content;
        try {
            content = newCharset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            newCharset = StandardCharsets.ISO_8859_1; // it can read everything
            content = new String(bytes, newCharset);
        }
        this.file = file;
        this.fileTime = newTime;
        this.charset = newCharset;
        text.load(content);
    }

    void focus() {
        editor.focus();
    }

    /**
     * Asks whether to save the text, if it is not saved.
     *
     * @return false if the text should not be lost
     */
    boolean confirmClose() {
        if (!text.isDirty()) {
            return true;
        }
        switch (dialogs.ask("File is not saved yet. Do you want to save it?", "Confirmation")) {
            case YES:
                return save();
            case NO:
                return true;
            default:
                return false;
        }
    }

    /**
     * Makes the file and the text the same. A changed text is saved; otherwise the file is read again if another program
     * changed it.
     *
     * @return the file; empty if there is none because the user cancelled saving, or it failed
     */
    Optional<Path> synchronize() {
        if (file == null || text.isDirty()) {
            return save() ? Optional.of(file) : Optional.empty();
        }
        if (Files.isRegularFile(file) && isChangedOnDisk()) {
            EditorText.Position caret = text.getCaret();
            try {
                open(file);
                text.moveTo(caret, false);
            } catch (IOException e) {
                LOGGER.error("Could not read file {}", file, e);
                dialogs.showError("Could not read the file: " + e, "Compile");
                return Optional.empty();
            }
        }
        return Optional.of(file);
    }

    /**
     * Moves the caret to a position, if it is in the edited file.
     *
     * @return true if the caret was moved
     */
    boolean moveTo(SourceCodePosition position) {
        if (file == null || !isSameFile(file, position.getFile()) || position.getLine() > text.getLineCount()) {
            return false;
        }
        String line = text.getLine(position.getLine() - 1);
        int characters = Math.min(position.getColumn(), line.codePointCount(0, line.length()));
        int column = line.offsetByCodePoints(0, characters);
        text.moveTo(new EditorText.Position(position.getLine() - 1, column), false);
        return true;
    }

    private static boolean isSameFile(Path file, Path other) {
        return file.toAbsolutePath().normalize().equals(other.toAbsolutePath().normalize());
    }

    private void newFile() {
        if (confirmClose()) {
            file = null;
            fileTime = null;
            charset = StandardCharsets.UTF_8;
            text.load("");
            focus();
        }
    }

    private void openFile() {
        if (!confirmClose()) {
            return;
        }
        List<FileType> offered = new ArrayList<>();
        if (types.size() > 1) {
            offered.add(new FileType("All source files", types.stream()
                    .flatMap(type -> type.getExtensions().stream())
                    .distinct()
                    .toArray(String[]::new)));
        }
        offered.addAll(types);
        dialogs.openFile("Open a file", directory(), offered).ifPresent(chosen -> {
            try {
                open(chosen);
                focus();
            } catch (IOException e) {
                LOGGER.error("Could not open file {}", chosen, e);
                dialogs.showError("Could not open the file: " + e, "Open a file");
            }
        });
    }

    private boolean save() {
        if (file == null) {
            return saveAs();
        }
        if (isChangedOnDisk() && dialogs.ask(
                "Another program changed the file. Do you want to overwrite it?", "Save file"
        ) != Dialogs.Answer.YES) {
            return false;
        }
        return save(file);
    }

    private boolean saveAs() {
        return dialogs.saveFile("Save file", directory(), types).map(this::save).orElse(false);
    }

    private boolean save(Path target) {
        String content = text.getText();
        Charset used = charset.newEncoder().canEncode(content) ? charset : StandardCharsets.UTF_8;
        try {
            write(target, content.getBytes(used));
        } catch (IOException e) {
            LOGGER.error("Could not save file {}", target, e);
            if (target.equals(file)) {
                fileTime = readFileTime(target); // putting the original content back changed the time
            }
            dialogs.showError("Could not save the file: " + e, "Save file");
            return false;
        }
        file = target;
        charset = used;
        fileTime = readFileTime(target);
        text.setSaved();
        return true;
    }

    /**
     * Writes into the existing file instead of replacing it, so its owner, permissions and links stay.
     */
    private static void write(Path target, byte[] content) throws IOException {
        try (SeekableByteChannel channel = Files.newByteChannel(
                target, StandardOpenOption.READ, StandardOpenOption.WRITE, StandardOpenOption.CREATE
        )) {
            overwrite(channel, content);
        }
    }

    /**
     * Overwrites the whole file. If it fails (e.g. the disk is full), the original content is put back.
     */
    static void overwrite(SeekableByteChannel channel, byte[] content) throws IOException {
        byte[] original = Channels.newInputStream(channel).readAllBytes();
        try {
            writeAll(channel, content);
        } catch (IOException e) {
            try {
                writeAll(channel, original);
            } catch (IOException notRestored) {
                e.addSuppressed(notRestored);
            }
            throw e;
        }
    }

    private static void writeAll(SeekableByteChannel channel, byte[] content) throws IOException {
        channel.position(0);
        ByteBuffer buffer = ByteBuffer.wrap(content);
        while (buffer.hasRemaining()) {
            channel.write(buffer);
        }
        // Not before writing: the original content needs no new disk space to be put back
        channel.truncate(content.length);
    }

    /**
     * @return true if the file has another time than the last time the editor read or saved it. A deleted file is not
     * changed.
     */
    private boolean isChangedOnDisk() {
        FileTime current = readFileTime(file);
        return current != null && !current.equals(fileTime);
    }

    private static FileTime readFileTime(Path file) {
        try {
            return Files.getLastModifiedTime(file);
        } catch (IOException e) {
            return null;
        }
    }

    private Path directory() {
        Path parent = (file == null) ? null : file.toAbsolutePath().getParent();
        return (parent == null) ? Path.of(System.getProperty("user.dir")) : parent;
    }

    private void find() {
        dialogs.readString("Text to find:", "Find", searched)
                .filter(found -> !found.isEmpty())
                .ifPresent(found -> {
                    searched = found;
                    findNext();
                });
    }

    private void findNext() {
        if (searched.isEmpty()) {
            find();
        } else if (text.find(searched)) {
            focus();
        } else {
            dialogs.showInfo("The text \"" + searched + "\" was not found.", "Find");
        }
    }

    private void replace() {
        Optional<String> replaced = dialogs.readString("Text to replace:", "Replace all", searched)
                .filter(found -> !found.isEmpty());
        if (replaced.isEmpty()) {
            return;
        }
        searched = replaced.get();
        dialogs.readString("Replace all with:", "Replace all", "").ifPresent(replacement -> {
            int count = text.replaceAll(searched, replacement);
            dialogs.showInfo("Replaced occurrences: " + count, "Replace all");
            focus();
        });
    }

    private void refresh() {
        EditorText.Position caret = text.getCaret();
        int column = text.getLine(caret.getLine()).codePointCount(0, caret.getColumn());
        String name = (file == null) ? "New file" : file.getFileName().toString();
        // The same numbers as in messages of compilers
        title.text((caret.getLine() + 1) + ":" + column + "  " + name + (text.isDirty() ? CHANGED : ""));
        undo.enabled(text.canUndo());
        redo.enabled(text.canRedo());
        cut.enabled(text.hasSelection());
        copy.enabled(text.hasSelection());
    }
}
