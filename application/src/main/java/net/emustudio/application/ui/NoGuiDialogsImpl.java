/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.io.FileType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Dialogs in automation: messages are only logged and questions are answered at once, without waiting for a user.
 */
public class NoGuiDialogsImpl implements ExtendedDialogs {
    private final static Logger LOGGER = LoggerFactory.getLogger(NoGuiDialogsImpl.class);

    public static String formatMessage(String title, String message) {
        return "[" + title + "] " + message;
    }

    @Override
    public void showError(String message, String title) {
        LOGGER.error(formatMessage(title, message));
    }

    @Override
    public void showInfo(String message, String title) {
        LOGGER.info(formatMessage(title, message));
    }

    @Override
    public Answer ask(String message, String title) {
        warnUnanswered(title, message);
        return Answer.CANCEL;
    }

    @Override
    public Optional<String> readString(String message, String title, String initial) {
        return unanswered(title, message);
    }

    @Override
    public Optional<Integer> readInteger(String message, String title, int initial) {
        return unanswered(title, message);
    }

    @Override
    public Optional<Double> readDouble(String message, String title, double initial) {
        return unanswered(title, message);
    }

    @Override
    public <T> Optional<T> choose(String message, String title, List<T> items, T initial,
                                  Function<? super T, String> format) {
        Choice.of(items, initial, format);
        return unanswered(title, message);
    }

    @Override
    public Optional<Path> openFile(String title, Path directory, List<FileType> types) {
        return unanswered(title, "Open file");
    }

    @Override
    public List<Path> openFiles(String title, Path directory, List<FileType> types) {
        return openFile(title, directory, types).map(List::of).orElse(List.of());
    }

    @Override
    public Optional<Path> saveFile(String title, Path directory, List<FileType> types) {
        return unanswered(title, "Save file");
    }

    @Override
    public Optional<Path> chooseDirectory(String title, Path directory) {
        return unanswered(title, "Choose directory");
    }

    private static <T> Optional<T> unanswered(String title, String message) {
        warnUnanswered(title, message);
        return Optional.empty();
    }

    private static void warnUnanswered(String title, String message) {
        LOGGER.warn("Nobody can answer in automation: {}", formatMessage(title, message));
    }
}
