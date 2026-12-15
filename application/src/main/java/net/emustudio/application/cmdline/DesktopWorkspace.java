/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

final class DesktopWorkspace {
    private static final String APP_NAME = "emuStudio";
    private static final String SETTINGS_FILE = "emuStudio.toml";
    private static final String CONFIG_SEED_MARKER = ".defaults-copied";
    private static final Pattern XDG_DOCUMENTS = Pattern.compile(
            "^\\s*XDG_DOCUMENTS_DIR\\s*=\\s*\"((?:\\\\.|[^\"\\\\])*)\"\\s*(?:#.*)?$");
    private static final Pattern SHELL_ESCAPE = Pattern.compile("\\\\([\\\\\"$`])");

    private DesktopWorkspace() {
    }

    static boolean isInstalled() {
        return Boolean.getBoolean("emustudio.installed");
    }

    static Path installationDirectory() {
        return Path.of(System.getProperty("emustudio.home", System.getProperty("user.dir")));
    }

    static boolean isWindows() {
        return System.getProperty("os.name").startsWith("Windows");
    }

    private static boolean isMac() {
        return System.getProperty("os.name").startsWith("Mac");
    }

    static Path userConfigDirectory() {
        Path home = Path.of(System.getProperty("user.home"));
        if (isWindows()) {
            return environmentDirectory("APPDATA", home.resolve("AppData/Roaming")).resolve(APP_NAME);
        }
        if (isMac()) {
            return home.resolve("Library/Application Support").resolve(APP_NAME);
        }
        return environmentDirectory("XDG_CONFIG_HOME", home.resolve(".config")).resolve("emustudio");
    }

    static Path existingConfigurationDirectory(Path installation, Path userConfig) {
        return Files.isRegularFile(userConfig.resolve(CONFIG_SEED_MARKER), NOFOLLOW_LINKS) ? userConfig : installation;
    }

    static void seedConfiguration(Path installation, Path configBase) throws IOException {
        Files.createDirectories(configBase);
        Path marker = configBase.resolve(CONFIG_SEED_MARKER);
        if (Files.isRegularFile(marker, NOFOLLOW_LINKS)) {
            return;
        }
        copyTree(installation.resolve("config"), configBase.resolve("config"));
        copyIfMissing(installation.resolve(SETTINGS_FILE), configBase.resolve(SETTINGS_FILE));
        createMarker(marker);
    }

    static Path prepare() throws IOException {
        Path home = Path.of(System.getProperty("user.home"));
        Path documents;
        if (isWindows()) {
            documents = windowsDocumentsDirectory();
        } else if (isMac()) {
            documents = home.resolve("Documents");
        } else {
            Path xdgConfigHome = environmentDirectory("XDG_CONFIG_HOME", home.resolve(".config"));
            documents = xdgDocumentsDirectory(home, xdgConfigHome);
        }
        Path workspace = documents.resolve(APP_NAME);
        if (System.getenv("FLATPAK_ID") != null && !Files.isDirectory(workspace, NOFOLLOW_LINKS)) {
            throw new IOException("Flatpak could not access " + workspace);
        }
        seedWorkspace(contentDirectory(), workspace);
        return workspace;
    }

    private static Path contentDirectory() {
        String configured = System.getProperty("emustudio.content");
        if (configured != null) {
            return Path.of(configured);
        }
        Path installation = installationDirectory();
        if (System.getProperty("os.name").equals("Linux") && !Files.isDirectory(installation.resolve("examples"))) {
            for (Path share : new Path[]{Path.of("/usr/local/share/emustudio"), Path.of("/usr/share/emustudio")}) {
                if (Files.isDirectory(share.resolve("examples")) && Files.isDirectory(share.resolve("media"))) {
                    return share;
                }
            }
        }
        return installation;
    }

    static void seedWorkspace(Path originals, Path workspace) throws IOException {
        Files.createDirectories(workspace);
        if (!Files.isDirectory(workspace, NOFOLLOW_LINKS)) {
            throw new IOException("Workspace is not a directory: " + workspace);
        }

        Path marker = workspace.resolve(".emustudio-seeded");
        if (Files.isRegularFile(marker, NOFOLLOW_LINKS)) {
            return;
        }
        copyTree(originals.resolve("examples"), workspace.resolve("examples"));
        copyTree(originals.resolve("media"), workspace.resolve("media"));
        createMarker(marker);
    }

    static Path xdgDocumentsDirectory(Path home, Path configHome) throws IOException {
        Path userDirs = configHome.resolve("user-dirs.dirs");
        if (Files.exists(userDirs)) {
            for (String line : Files.readAllLines(userDirs)) {
                Matcher match = XDG_DOCUMENTS.matcher(line);
                if (match.matches()) {
                    String value = match.group(1);
                    if (value.equals("$HOME")) {
                        return home;
                    }
                    if (value.startsWith("$HOME/")) {
                        return Path.of(home + unescapeDirectory(value.substring("$HOME".length())));
                    }
                    Path directory = Path.of(unescapeDirectory(value));
                    if (directory.isAbsolute()) {
                        return directory;
                    }
                }
            }
        }
        return home.resolve("Documents");
    }

    private static String unescapeDirectory(String value) {
        return SHELL_ESCAPE.matcher(value).replaceAll("$1");
    }

    private static Path windowsDocumentsDirectory() throws IOException {
        String systemRoot = System.getenv("SystemRoot");
        if (systemRoot == null || systemRoot.isBlank()) {
            throw new IOException("Could not locate the Windows system directory");
        }
        Path powershell = Path.of(systemRoot, "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
        // On current Windows, CSIDL_PERSONAL resolves to FOLDERID_Documents through the shell.
        String script = "[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false); "
                + "[Environment]::GetFolderPath('MyDocuments', 'DoNotVerify')";
        Process process = new ProcessBuilder(powershell.toString(), "-NoProfile", "-NonInteractive", "-Command", script)
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start();
        try {
            if (process.waitFor(10, TimeUnit.SECONDS) && process.exitValue() == 0) {
                try (var output = process.getInputStream()) {
                    String directory = new String(output.readAllBytes(), StandardCharsets.UTF_8).strip();
                    if (!directory.isBlank() && Path.of(directory).isAbsolute()) {
                        return Path.of(directory);
                    }
                }
            }
            throw new IOException("Could not locate the Windows Documents folder");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while locating the Windows Documents folder", e);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private static Path environmentDirectory(String name, Path fallback) {
        String value = System.getenv(name);
        if (value != null && !value.isBlank()) {
            Path path = Path.of(value);
            if (path.isAbsolute()) {
                return path;
            }
        }
        return fallback;
    }

    private static void copyTree(Path source, Path destination) throws IOException {
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) throws IOException {
                Path target = destination.resolve(source.relativize(directory));
                try {
                    Files.createDirectory(target);
                } catch (FileAlreadyExistsException existing) {
                    if (!Files.isDirectory(target, NOFOLLOW_LINKS)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                if (attributes.isRegularFile()) {
                    copyIfMissing(file, destination.resolve(source.relativize(file)));
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void copyIfMissing(Path source, Path destination) throws IOException {
        if (Files.exists(destination, NOFOLLOW_LINKS)) {
            return;
        }

        Path staged = Files.createTempFile(destination.getParent(), ".emustudio-", ".tmp");
        try {
            try (var input = Files.newInputStream(source); var output = Files.newOutputStream(staged)) {
                input.transferTo(output);
            }
            publishCopy(staged, destination);
        } catch (FileAlreadyExistsException existing) {
            if (!Files.exists(destination, NOFOLLOW_LINKS)) {
                throw existing;
            }
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    private static void publishCopy(Path staged, Path destination) throws IOException {
        try {
            // A hard link publishes a complete file and atomically refuses an existing name.
            Files.createLink(destination, staged);
        } catch (FileAlreadyExistsException existing) {
            throw existing;
        } catch (UnsupportedOperationException | FileSystemException unsupported) {
            Files.move(staged, destination);
        }
    }

    private static void createMarker(Path marker) throws IOException {
        try {
            Files.createFile(marker);
        } catch (FileAlreadyExistsException existing) {
            if (!Files.isRegularFile(marker, NOFOLLOW_LINKS)) {
                throw existing;
            }
        }
    }
}
