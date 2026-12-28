/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Finds the file which an include path in the source code names.
 */
public final class IncludePath {

    private IncludePath() {
    }

    /**
     * Resolves an include path against the directory of the edited file.
     * <p>
     * Both {@code /} and {@code \} separate directories on every system, as in the bundled assemblers.
     *
     * @param editedFile edited file, or null if it is not saved yet
     * @param text       text of the include path token, optionally in quotes ({@code "x"}, {@code 'x'} or {@code <x>})
     * @return the file; empty if the path is invalid, or if it is relative and the edited file is not saved
     */
    public static Optional<Path> resolve(Path editedFile, String text) {
        String name = unquote(text.trim())
                .replace("/", File.separator)
                .replace("\\", File.separator);
        if (name.isEmpty()) {
            return Optional.empty();
        }
        try {
            Path path = Path.of(name);
            if (path.isAbsolute()) {
                return Optional.of(path.normalize());
            }
            if (editedFile == null) {
                return Optional.empty();
            }
            Path directory = editedFile.toAbsolutePath().getParent();
            return Optional.ofNullable(directory).map(d -> d.resolve(path).normalize());
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }

    private static String unquote(String text) {
        if (text.length() >= 2) {
            char first = text.charAt(0);
            char last = text.charAt(text.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'') || (first == '<' && last == '>')) {
                return text.substring(1, text.length() - 1).trim();
            }
        }
        return text;
    }
}
