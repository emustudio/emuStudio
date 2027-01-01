/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.project;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.io.ParsingException;
import com.electronwill.nightconfig.toml.TomlFormat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;

/**
 * A folder with the file {@value FILE_NAME}, in TOML:
 * <pre>
 * name = "My program"
 * main = "src/main.asm"
 * </pre>
 * The name defaults to the name of the folder. The main file is compiled; its path is relative to the folder and the
 * file must be inside it. Other fields and comments are kept when the file is saved.
 */
public final class Project {
    public final static String FILE_NAME = "project.emu";
    private final static String KEY_NAME = "name";
    private final static String KEY_MAIN = "main";

    private final Path folder;
    private CommentedConfig config;

    private Project(Path folder, CommentedConfig config) {
        this.folder = folder;
        this.config = config;
    }

    /**
     * @param file file {@value FILE_NAME} of the project
     * @return the project
     * @throws IOException if the file has another name, cannot be read, or is not a valid project file
     */
    public static Project open(Path file) throws IOException {
        Path absolute = file.toAbsolutePath().normalize();
        if (!absolute.endsWith(FILE_NAME)) {
            throw new IOException("The project file must be named " + FILE_NAME + ": " + absolute);
        }
        Path folder = absolute.getParent();
        if (folder == null) {
            throw new IOException("The project file must be in a folder: " + absolute);
        }
        CommentedConfig config;
        try {
            config = TomlFormat.instance().createParser().parse(Files.readString(absolute));
        } catch (ParsingException e) {
            throw new IOException("The project file " + absolute + " is not valid TOML: " + e.getMessage(), e);
        }
        Project project = new Project(folder, config);
        project.validate();
        return project;
    }

    /**
     * Writes a new project file to the folder, or opens the project if the folder has one.
     *
     * @param folder folder of the project
     * @return the project
     * @throws IOException if the file cannot be read or written, or it is not a valid project file
     */
    public static Project create(Path folder) throws IOException {
        Path absolute = folder.toAbsolutePath().normalize();
        Path file = absolute.resolve(FILE_NAME);
        if (Files.exists(file)) {
            return open(file);
        }
        CommentedConfig config = TomlFormat.newConfig();
        Optional.ofNullable(absolute.getFileName()).ifPresent(name -> config.set(KEY_NAME, name.toString()));
        Project project = new Project(absolute, config);
        project.save();
        return project;
    }

    public Path getFolder() {
        return folder;
    }

    public Path getFile() {
        return folder.resolve(FILE_NAME);
    }

    /**
     * @return name of the project; name of the folder if it is not set
     */
    public String getName() {
        return Optional.ofNullable(config.<String>get(KEY_NAME))
                .filter(name -> !name.isBlank())
                .orElseGet(() -> Optional.ofNullable(folder.getFileName()).map(Path::toString).orElse(folder.toString()));
    }

    /**
     * @return absolute path of the main file, which might not exist; empty if it is not set
     */
    public Optional<Path> getMain() {
        return Optional.ofNullable(config.<String>get(KEY_MAIN)).map(this::resolve);
    }

    /**
     * Reads the project file again, because the user can edit it while the project is open. If the file was deleted, the
     * project stays as it was.
     *
     * @throws IOException if the file cannot be read, or is not a valid project file; then the project stays as it was
     */
    public void reload() throws IOException {
        if (Files.exists(getFile())) {
            config = open(getFile()).config;
        }
    }

    /**
     * Sets the main file and saves the project file. Changes made to the file since it was opened are kept.
     *
     * @param file file inside the project folder
     * @throws IllegalArgumentException if the file is not inside the project folder
     * @throws IOException              if the project file cannot be written, or it is not valid anymore
     */
    public void setMain(Path file) throws IOException {
        Path absolute = file.toAbsolutePath().normalize();
        if (!isInside(absolute)) {
            throw new IllegalArgumentException("The main file must be inside the project folder " + folder);
        }
        reload();
        String previous = config.set(KEY_MAIN, folder.relativize(absolute).toString().replace('\\', '/'));
        try {
            save();
        } catch (IOException e) {
            if (previous == null) {
                config.remove(KEY_MAIN);
            } else {
                config.set(KEY_MAIN, previous);
            }
            throw e;
        }
    }

    /**
     * @return true if the file is inside the project folder, in any depth
     */
    public boolean contains(Path file) {
        return isInside(file.toAbsolutePath().normalize());
    }

    private boolean isInside(Path absolute) {
        return absolute.startsWith(folder) && !absolute.equals(folder);
    }

    private void validate() throws IOException {
        Object name = config.get(KEY_NAME);
        if (name != null && !(name instanceof String)) {
            throw invalid(KEY_NAME, "must be a string");
        }
        Object main = config.get(KEY_MAIN);
        if (main == null) {
            return;
        }
        if (!(main instanceof String)) {
            throw invalid(KEY_MAIN, "must be a string");
        }
        String path = ((String) main).replace('\\', '/');
        try {
            if (path.isBlank() || Path.of(path).isAbsolute() || !isInside(resolve(path))) {
                throw invalid(KEY_MAIN, "must be a relative path of a file inside the project folder: " + main);
            }
        } catch (InvalidPathException e) {
            throw invalid(KEY_MAIN, "is not a valid path: " + main);
        }
    }

    private IOException invalid(String key, String problem) {
        return new IOException("Field \"" + key + "\" of the project file " + getFile() + " " + problem);
    }

    private Path resolve(String relative) {
        return folder.resolve(relative.replace('\\', '/')).normalize();
    }

    private void save() throws IOException {
        Path temporary = Files.createTempFile(folder, FILE_NAME, ".tmp");
        try {
            Files.writeString(temporary, TomlFormat.instance().createWriter().writeToString(config));
            try {
                Files.move(temporary, getFile(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(temporary, getFile(), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
