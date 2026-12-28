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
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.ExtendedDialogs;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.number.Numbers;

import javax.swing.*;
import javax.swing.filechooser.FileFilter;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public class GuiDialogsImpl implements ExtendedDialogs {
    private volatile Component parent;

    @Override
    public void setParent(Component parent) {
        this.parent = parent;
    }

    @Override
    public void showError(String message, String title) {
        onUiThread(() -> {
            JOptionPane.showMessageDialog(parent, message, title, JOptionPane.ERROR_MESSAGE);
            return null;
        });
    }

    @Override
    public void showInfo(String message, String title) {
        onUiThread(() -> {
            JOptionPane.showMessageDialog(parent, message, title, JOptionPane.INFORMATION_MESSAGE);
            return null;
        });
    }

    @Override
    public Answer ask(String message, String title) {
        return onUiThread(() -> {
            switch (JOptionPane.showConfirmDialog(parent, message, title, JOptionPane.YES_NO_CANCEL_OPTION)) {
                case JOptionPane.YES_OPTION:
                    return Answer.YES;
                case JOptionPane.NO_OPTION:
                    return Answer.NO;
                default:
                    return Answer.CANCEL;
            }
        });
    }

    @Override
    public Optional<String> readString(String message, String title, String initial) {
        return onUiThread(() -> Optional.ofNullable(
                JOptionPane.showInputDialog(parent, message, title, JOptionPane.QUESTION_MESSAGE, null, null, initial)
        ).map(String::valueOf));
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
    public <T> Optional<T> choose(String message, String title, List<T> items, T initial,
                                  Function<? super T, String> format) {
        List<Choice<T>> choices = Choice.of(items, initial, format);
        return onUiThread(() -> {
            Object chosen = JOptionPane.showInputDialog(parent, message, title, JOptionPane.QUESTION_MESSAGE, null,
                    choices.toArray(), choices.get(items.indexOf(initial)));
            return choices.stream().filter(choice -> choice == chosen).findFirst().map(Choice::getItem);
        });
    }

    @Override
    public Optional<Path> openFile(String title, Path directory, List<FileType> types) {
        return onUiThread(() -> {
            JFileChooser chooser = createFileChooser(title, directory, types);
            while (chooser.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION) {
                Path file = chooser.getSelectedFile().toPath();
                if (Files.isRegularFile(file)) {
                    return Optional.of(file);
                }
                JOptionPane.showMessageDialog(parent, "File does not exist: " + file, title, JOptionPane.ERROR_MESSAGE);
            }
            return Optional.empty();
        });
    }

    @Override
    public Optional<Path> saveFile(String title, Path directory, List<FileType> types) {
        return onUiThread(() -> {
            JFileChooser chooser = createFileChooser(title, directory, types);
            while (chooser.showSaveDialog(parent) == JFileChooser.APPROVE_OPTION) {
                Path file = appendMissingExtension(chooser.getSelectedFile(), chooser.getFileFilter());
                if (Files.notExists(file) || JOptionPane.showConfirmDialog(
                        parent, "File " + file + " already exists. Overwrite it?", title, JOptionPane.YES_NO_OPTION
                ) == JOptionPane.YES_OPTION) {
                    return Optional.of(file);
                }
            }
            return Optional.empty();
        });
    }

    @Override
    public Optional<Path> chooseDirectory(String title, Path directory) {
        return onUiThread(() -> {
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle(title);
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (directory != null) {
                chooser.setCurrentDirectory(directory.toFile());
            }
            if (chooser.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION) {
                return Optional.of(chooser.getSelectedFile().toPath());
            }
            return Optional.empty();
        });
    }

    private <T> Optional<T> readNumber(String message, String title, String initial, Function<String, T> parse) {
        return onUiThread(() -> {
            Object text = initial;
            while ((text = JOptionPane.showInputDialog(
                    parent, message, title, JOptionPane.QUESTION_MESSAGE, null, null, text)) != null) {
                try {
                    return Optional.of(parse.apply(String.valueOf(text).trim()));
                } catch (NumberFormatException e) {
                    JOptionPane.showMessageDialog(parent, "Invalid number: " + text, title, JOptionPane.ERROR_MESSAGE);
                }
            }
            return Optional.empty();
        });
    }

    private static JFileChooser createFileChooser(String title, Path directory, List<FileType> types) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(title);
        if (directory != null) {
            chooser.setCurrentDirectory(directory.toFile());
        }
        FileFilter firstFilter = null;
        for (FileType type : types) {
            String extensions = type.getExtensions().stream()
                    .map(e -> "*." + e)
                    .collect(Collectors.joining(", ", " (", ")"));
            FileFilter filter = new FileNameExtensionFilter(
                    type.getDescription() + extensions, type.getExtensions().toArray(new String[0])
            );
            chooser.addChoosableFileFilter(filter);
            if (firstFilter == null) {
                firstFilter = filter;
            }
        }
        if (firstFilter != null) {
            chooser.setFileFilter(firstFilter);
        }
        return chooser;
    }

    private static Path appendMissingExtension(File file, FileFilter filter) {
        if (filter instanceof FileNameExtensionFilter && !filter.accept(file)) {
            String extension = ((FileNameExtensionFilter) filter).getExtensions()[0];
            return Path.of(file.getAbsolutePath() + "." + extension);
        }
        return file.toPath();
    }

    private static <T> T onUiThread(Supplier<T> dialog) {
        if (SwingUtilities.isEventDispatchThread()) {
            return dialog.get();
        }
        AtomicReference<T> result = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> result.set(dialog.get()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the user", e);
        } catch (InvocationTargetException e) {
            throw new IllegalStateException(e.getCause());
        }
        return result.get();
    }
}
