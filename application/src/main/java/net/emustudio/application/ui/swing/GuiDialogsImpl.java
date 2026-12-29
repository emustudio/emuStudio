/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
import java.util.stream.Stream;

public class GuiDialogsImpl implements ExtendedDialogs {
    private volatile Component parent;
    private Path lastDirectory = Path.of("").toAbsolutePath(); // UI thread only

    @Override
    public void setParent(Component parent) {
        this.parent = parent;
    }

    /**
     * Returns the window above which a dialog is shown: the active one, because it can be a dialog which blocks others.
     */
    private Component parent() {
        Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        return (active != null && active.isShowing()) ? active : parent;
    }

    @Override
    public void showError(String message, String title) {
        onUiThread(() -> {
            JOptionPane.showMessageDialog(parent(), message, title, JOptionPane.ERROR_MESSAGE);
            return null;
        });
    }

    @Override
    public void showInfo(String message, String title) {
        onUiThread(() -> {
            JOptionPane.showMessageDialog(parent(), message, title, JOptionPane.INFORMATION_MESSAGE);
            return null;
        });
    }

    @Override
    public Answer ask(String message, String title) {
        return onUiThread(() -> {
            switch (JOptionPane.showConfirmDialog(parent(), message, title, JOptionPane.YES_NO_CANCEL_OPTION)) {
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
                JOptionPane.showInputDialog(parent(), message, title, JOptionPane.QUESTION_MESSAGE, null, null, initial)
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
            Object chosen = JOptionPane.showInputDialog(parent(), message, title, JOptionPane.QUESTION_MESSAGE, null,
                    choices.toArray(), choices.get(items.indexOf(initial)));
            return choices.stream().filter(choice -> choice == chosen).findFirst().map(Choice::getItem);
        });
    }

    @Override
    public Optional<Path> openFile(String title, Path directory, List<FileType> types) {
        return openFiles(title, directory, types, false).stream().findFirst();
    }

    @Override
    public List<Path> openFiles(String title, Path directory, List<FileType> types) {
        return openFiles(title, directory, types, true);
    }

    private List<Path> openFiles(String title, Path directory, List<FileType> types, boolean more) {
        return onUiThread(() -> {
            JFileChooser chooser = createFileChooser(title, directory, types);
            chooser.setMultiSelectionEnabled(more);
            while (chooser.showOpenDialog(parent()) == JFileChooser.APPROVE_OPTION) {
                List<Path> files = Stream.of(more ? chooser.getSelectedFiles() : new File[]{chooser.getSelectedFile()})
                        .map(File::toPath)
                        .collect(Collectors.toList());
                Optional<Path> missing = files.stream().filter(file -> !Files.isRegularFile(file)).findFirst();
                if (missing.isEmpty()) {
                    lastDirectory = chooser.getCurrentDirectory().toPath();
                    return files;
                }
                JOptionPane.showMessageDialog(
                        parent(), "File does not exist: " + missing.get(), title, JOptionPane.ERROR_MESSAGE
                );
            }
            return List.of();
        });
    }

    @Override
    public Optional<Path> saveFile(String title, Path directory, List<FileType> types) {
        return onUiThread(() -> {
            JFileChooser chooser = createFileChooser(title, directory, types);
            while (chooser.showSaveDialog(parent()) == JFileChooser.APPROVE_OPTION) {
                Path file = appendMissingExtension(chooser.getSelectedFile(), chooser.getFileFilter());
                if (Files.notExists(file) || JOptionPane.showConfirmDialog(
                        parent(), "File " + file + " already exists. Overwrite it?", title, JOptionPane.YES_NO_OPTION
                ) == JOptionPane.YES_OPTION) {
                    lastDirectory = chooser.getCurrentDirectory().toPath();
                    return Optional.of(file);
                }
            }
            return Optional.empty();
        });
    }

    @Override
    public Optional<Path> chooseDirectory(String title, Path directory) {
        return onUiThread(() -> {
            JFileChooser chooser = createFileChooser(title, directory, List.of());
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (chooser.showOpenDialog(parent()) == JFileChooser.APPROVE_OPTION) {
                lastDirectory = chooser.getSelectedFile().toPath();
                return Optional.of(lastDirectory);
            }
            return Optional.empty();
        });
    }

    private <T> Optional<T> readNumber(String message, String title, String initial, Function<String, T> parse) {
        return onUiThread(() -> {
            Object text = initial;
            while ((text = JOptionPane.showInputDialog(
                    parent(), message, title, JOptionPane.QUESTION_MESSAGE, null, null, text)) != null) {
                try {
                    return Optional.of(parse.apply(String.valueOf(text).trim()));
                } catch (NumberFormatException e) {
                    JOptionPane.showMessageDialog(parent(), "Invalid number: " + text, title, JOptionPane.ERROR_MESSAGE);
                }
            }
            return Optional.empty();
        });
    }

    private JFileChooser createFileChooser(String title, Path directory, List<FileType> types) {
        JFileChooser chooser = new JFileChooser((directory == null ? lastDirectory : directory).toFile());
        chooser.setDialogTitle(title);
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
