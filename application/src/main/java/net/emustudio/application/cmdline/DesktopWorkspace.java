/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import javax.swing.filechooser.FileSystemView;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Per-user copies of bundled files for installed packages, whose installation directory is read-only.
 */
final class DesktopWorkspace {
    private static final String NAME = "emuStudio";
    private static final String SEEDED_MARKER = ".emustudio-seeded";
    private static final String XDG_DOCUMENTS = "XDG_DOCUMENTS_DIR=";

    private DesktopWorkspace() {
    }

    /**
     * Returns the directory with the original examples and media. Only installed launchers set it.
     */
    static Optional<Path> bundledContent() {
        return Optional.ofNullable(System.getProperty("emustudio.content")).map(Path::of);
    }

    static Path configDirectory() {
        Path home = userHome();
        if (isWindows()) {
            return environmentDirectory("APPDATA", home.resolve("AppData/Roaming")).resolve(NAME);
        }
        if (isMac()) {
            return home.resolve("Library/Application Support").resolve(NAME);
        }
        return xdgConfigHome(home).resolve("emustudio");
    }

    static Path workspaceDirectory() throws IOException {
        Path home = userHome();
        Path documents;
        if (isWindows()) {
            // Resolves the Documents known folder, including a redirected one.
            documents = FileSystemView.getFileSystemView().getDefaultDirectory().toPath();
        } else if (isMac()) {
            documents = home.resolve("Documents");
        } else {
            documents = xdgDocumentsDirectory(home, xdgConfigHome(home));
        }
        Path workspace = documents.resolve(NAME);
        // Without its Documents permission, a Flatpak would write to a temporary home and lose the files.
        if (System.getenv("FLATPAK_ID") != null && !Files.isDirectory(workspace)) {
            throw new IOException("Flatpak could not access " + workspace);
        }
        return workspace;
    }

    /**
     * Copies the named files and folders once. Later calls keep the user's edits and deletions.
     */
    static void seed(Path source, Path target, String... names) throws IOException {
        Files.createDirectories(target);
        Path marker = target.resolve(SEEDED_MARKER);
        if (Files.exists(marker)) {
            return;
        }
        for (String name : names) {
            copyMissing(source.resolve(name), target.resolve(name));
        }
        Files.write(marker, new byte[0]);
    }

    static Path xdgDocumentsDirectory(Path home, Path configHome) throws IOException {
        Path userDirs = configHome.resolve("user-dirs.dirs");
        if (Files.isRegularFile(userDirs)) {
            for (String line : Files.readAllLines(userDirs)) {
                if (line.startsWith(XDG_DOCUMENTS)) {
                    String value = line.substring(XDG_DOCUMENTS.length()).replace("\"", "");
                    Path documents = Path.of(value.replace("$HOME", home.toString()));
                    if (documents.isAbsolute()) {
                        return documents;
                    }
                }
            }
        }
        return home.resolve("Documents");
    }

    private static void copyMissing(Path source, Path target) throws IOException {
        try (Stream<Path> files = Files.walk(source)) {
            for (Path file : (Iterable<Path>) files::iterator) {
                Path copy = target.resolve(source.relativize(file));
                if (Files.isDirectory(file)) {
                    Files.createDirectories(copy);
                } else if (Files.notExists(copy)) {
                    Files.copy(file, copy);
                }
            }
        }
    }

    private static Path xdgConfigHome(Path home) {
        return environmentDirectory("XDG_CONFIG_HOME", home.resolve(".config"));
    }

    private static Path environmentDirectory(String name, Path fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() || !Path.of(value).isAbsolute() ? fallback : Path.of(value);
    }

    private static Path userHome() {
        return Path.of(System.getProperty("user.home"));
    }

    private static boolean isWindows() {
        return System.getProperty("os.name").startsWith("Windows");
    }

    private static boolean isMac() {
        return System.getProperty("os.name").startsWith("Mac");
    }
}
