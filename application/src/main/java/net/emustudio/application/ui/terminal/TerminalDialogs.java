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
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TerminalTextUtils;
import com.googlecode.lanterna.gui2.WindowBasedTextGUI;
import com.googlecode.lanterna.gui2.dialogs.DialogWindow;
import com.googlecode.lanterna.gui2.dialogs.ListSelectDialogBuilder;
import com.googlecode.lanterna.gui2.dialogs.MessageDialogBuilder;
import com.googlecode.lanterna.gui2.dialogs.MessageDialogButton;
import net.emustudio.application.gui.ExtendedDialogs;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.number.Numbers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Dialogs in the terminal. Any thread can show them; the caller waits until the user closes them. Escape cancels.
 */
public final class TerminalDialogs implements ExtendedDialogs {
    private static final int MAX_TEXT_WIDTH = 70;

    private final TerminalDisplay display;

    public TerminalDialogs(TerminalDisplay display) {
        this.display = Objects.requireNonNull(display);
    }

    @Override
    public void showInfo(String message, String title) {
        display.call(() -> message(title, message, MessageDialogButton.OK), null);
    }

    @Override
    public void showError(String message, String title) {
        display.call(() -> message(title, message, MessageDialogButton.OK), null);
    }

    @Override
    public Answer ask(String message, String title) {
        MessageDialogButton button = display.call(() -> message(
                title, message, MessageDialogButton.Yes, MessageDialogButton.No, MessageDialogButton.Cancel
        ), MessageDialogButton.Cancel);
        if (button == MessageDialogButton.Yes) {
            return Answer.YES;
        } else if (button == MessageDialogButton.No) {
            return Answer.NO;
        }
        return Answer.CANCEL;
    }

    @Override
    public Optional<String> readString(String message, String title, String initial) {
        return Optional.ofNullable(display.call(() -> input(title, message, initial, null), null));
    }

    @Override
    public Optional<Integer> readInteger(String message, String title, int initial) {
        return readNumber(message, title, String.valueOf(initial), Numbers::parseInt);
    }

    @Override
    public Optional<Double> readDouble(String message, String title, double initial) {
        return readNumber(message, title, String.valueOf(initial), Double::parseDouble);
    }

    @Override
    public Optional<Path> openFile(String title, Path directory, List<FileType> types) {
        return Optional.ofNullable(display.call(() -> {
            Path path;
            while ((path = choosePath(title, "Open", directory, types, false)) != null) {
                if (Files.isRegularFile(path)) {
                    return path;
                }
                message(title, "File does not exist: " + path, MessageDialogButton.OK);
            }
            return null;
        }, null));
    }

    @Override
    public Optional<Path> saveFile(String title, Path directory, List<FileType> types) {
        return Optional.ofNullable(display.call(() -> {
            Path chosen;
            while ((chosen = choosePath(title, "Save", directory, types, false)) != null) {
                Path path = appendMissingExtension(chosen, types);
                if (Files.notExists(path) || message(
                        title, "File " + path + " already exists. Overwrite it?",
                        MessageDialogButton.Yes, MessageDialogButton.No
                ) == MessageDialogButton.Yes) {
                    return path;
                }
            }
            return null;
        }, null));
    }

    @Override
    public Optional<Path> chooseDirectory(String title, Path directory) {
        return Optional.ofNullable(display.call(
                () -> choosePath(title, "Choose", directory, List.of(), true), null
        ));
    }

    /**
     * Lets the user choose one of the items.
     *
     * @param message text above the items
     * @param title   title
     * @param items   items
     * @return chosen item; empty if the user cancelled
     */
    public Optional<String> choose(String message, String title, List<String> items) {
        return Optional.ofNullable(display.call(() -> {
            ListSelectDialogBuilder<String> builder = new ListSelectDialogBuilder<String>()
                    .setTitle(title)
                    .setDescription(wrap(message))
                    .setCanCancel(true);
            items.forEach(builder::addListItem);
            return show(builder.build());
        }, null));
    }

    private <T> Optional<T> readNumber(String message, String title, String initial, Function<String, T> parse) {
        String text = display.call(() -> input(title, message, initial, content -> {
            try {
                parse.apply(content.trim());
                return null;
            } catch (NumberFormatException e) {
                return "Invalid number: " + content;
            }
        }), null);
        return (text == null) ? Optional.empty() : Optional.of(parse.apply(text.trim()));
    }

    private MessageDialogButton message(String title, String message, MessageDialogButton... buttons) {
        MessageDialogBuilder builder = new MessageDialogBuilder().setTitle(title).setText(wrap(message));
        for (MessageDialogButton button : buttons) {
            builder.addButton(button);
        }
        return show(builder.build());
    }

    private String input(String title, String message, String initial, Function<String, String> validator) {
        return show(new InputDialog(title, wrap(message), initial, Math.min(MAX_TEXT_WIDTH, width() - 10), validator));
    }

    private Path choosePath(String title, String action, Path directory, List<FileType> types, boolean directories) {
        return show(new PathDialog(title, action, directory, types, directories, dialogSize()));
    }

    private <T> T show(DialogWindow dialog) {
        dialog.setCloseWindowWithEscape(true);
        @SuppressWarnings("unchecked")
        T result = (T) dialog.showDialog(gui());
        return result;
    }

    private static Path appendMissingExtension(Path file, List<FileType> types) {
        if (types.isEmpty() || types.stream().anyMatch(type -> type.matches(file))) {
            return file;
        }
        List<String> extensions = types.get(0).getExtensions();
        if (extensions.isEmpty()) {
            return file;
        }
        return Path.of(file.toAbsolutePath() + "." + extensions.get(0));
    }

    private String wrap(String text) {
        int width = Math.max(20, Math.min(MAX_TEXT_WIDTH, width() - 10));
        return String.join("\n", TerminalTextUtils.getWordWrappedText(width, text.split("\n", -1)));
    }

    private TerminalSize dialogSize() {
        TerminalSize size = gui().getScreen().getTerminalSize();
        return new TerminalSize(Math.max(30, size.getColumns() - 16), Math.max(3, size.getRows() - 14));
    }

    private int width() {
        return gui().getScreen().getTerminalSize().getColumns();
    }

    private WindowBasedTextGUI gui() {
        return display.getTextGUI();
    }
}
