/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.emulib.plugin.compiler.IncludeResolver;

import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Finds the file which an include path in the source code names, in the same order as the assemblers.
 */
public final class IncludePath {

    private IncludePath() {
    }

    /**
     * Finds an included file beside the edited file, and then in the search folders. A path in angle brackets is
     * searched in the search folders first, as {@code INCBIN <x>} in the 8080 and Z80 assemblers.
     * <p>
     * Both {@code /} and {@code \} separate directories on every system, as in the bundled assemblers.
     *
     * @param editedFile    edited file, or null if it is not saved yet
     * @param text          text of the include path token, optionally in quotes ({@code "x"}, {@code 'x'} or {@code <x>})
     * @param searchFolders folders searched after the folder of the edited file, in this order
     * @return the found file, or the file beside the edited one if it does not exist; empty if the path is invalid, or
     * if it is relative and found nowhere while the edited file is not saved
     */
    public static Optional<Path> resolve(Path editedFile, String text, List<Path> searchFolders) {
        String trimmed = text.trim();
        String name = unquote(trimmed);
        IncludeResolver includes = new IncludeResolver(searchFolders);
        Optional<Path> found = trimmed.startsWith("<")
                ? includes.findInSearchFolders(name).or(() -> includes.find(editedFile, name))
                : includes.find(editedFile, name);
        return found.or(() -> beside(editedFile, name));
    }

    private static Optional<Path> beside(Path editedFile, String text) {
        String name = text.replace("/", File.separator).replace("\\", File.separator);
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
