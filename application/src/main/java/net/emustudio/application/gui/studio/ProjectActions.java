/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.studio;

import net.emustudio.application.gui.GuiAction;
import net.emustudio.application.gui.editor.TabbedEditor;
import net.emustudio.application.project.Project;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.Dialogs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The open project, and commands of the Project menu. At most one project is open. A tab belongs to the project if its
 * file is inside the project folder.
 */
final class ProjectActions {
    private final static Logger LOGGER = LoggerFactory.getLogger(ProjectActions.class);
    private final static FileType PROJECT_FILE = new FileType("emuStudio project", "emu");

    private final Dialogs dialogs;
    private final AppSettings settings;
    private final TabbedEditor editor;
    private final List<FileType> sourceTypes;
    private final List<Runnable> changeListeners = new ArrayList<>();
    private Project project; // null if no project is open

    final Action newProject = new GuiAction("New Project...", this::newProject).mnemonic(KeyEvent.VK_N);
    final Action openProject = new GuiAction("Open Project...", this::openProject).mnemonic(KeyEvent.VK_O);
    final Action closeProject = new GuiAction("Close Project", this::close).mnemonic(KeyEvent.VK_L);
    final Action setMain = new GuiAction("Set current file as main", this::setCurrentFileAsMain)
            .mnemonic(KeyEvent.VK_M);

    /**
     * @param sourceTypes types of source files of the compiler, offered when the user chooses the main file
     */
    ProjectActions(Dialogs dialogs, AppSettings settings, TabbedEditor editor, List<FileType> sourceTypes) {
        this.dialogs = Objects.requireNonNull(dialogs);
        this.settings = Objects.requireNonNull(settings);
        this.editor = Objects.requireNonNull(editor);
        this.sourceTypes = List.copyOf(sourceTypes);
        editor.setIncludeSearchFolders(this::searchFolders);
        updateActions();
    }

    Optional<Project> getProject() {
        return Optional.ofNullable(project);
    }

    /**
     * @param listener called when a project is opened or closed, or when its main file changes
     */
    void addChangeListener(Runnable listener) {
        changeListeners.add(Objects.requireNonNull(listener));
    }

    /**
     * @return folders where the compiler searches included files after the folder of the file with the directive: the
     * project folder if a project is open, and the standard library
     */
    List<Path> searchFolders() {
        List<Path> folders = new ArrayList<>();
        getProject().map(Project::getFolder).ifPresent(folders::add);
        folders.add(ConfigFiles.getStandardLibraryPath());
        return folders;
    }

    /**
     * Opens the last project if the user wants it. If it cannot be opened, emuStudio starts without it.
     */
    void reopenLastProject() {
        if (!settings.isLastProjectReopened()) {
            return;
        }
        settings.getLastProject().ifPresent(file -> {
            try {
                open(Project.open(file));
            } catch (IOException e) {
                LOGGER.warn("Could not reopen the last project {}", file, e);
            }
        });
    }

    /**
     * Opens the project, after closing the open one.
     *
     * @return false if the user cancelled closing the open project
     */
    boolean open(Project opened) {
        Objects.requireNonNull(opened);
        if (project != null && !project.getFolder().equals(opened.getFolder()) && !close()) {
            return false;
        }
        project = opened;
        editor.setProjectFolder(opened.getFolder());
        settings.setLastProject(opened.getFile());
        opened.getMain().filter(Files::isRegularFile).ifPresent(editor::openFile);
        notifyChanged();
        return true;
    }

    /**
     * Closes tabs of the project, after asking to save changed ones. Other tabs stay open.
     *
     * @return false if the user cancelled saving; then the project and all its tabs stay open
     */
    boolean close() {
        if (project == null) {
            return true;
        }
        if (!editor.closeFiles(project::contains)) {
            return false;
        }
        project = null;
        editor.setProjectFolder(null);
        settings.setLastProject(null);
        notifyChanged();
        return true;
    }

    /**
     * Returns the main file of the open project, as the project file names it now. If it is not set or does not exist,
     * asks the user for it and stores it.
     *
     * @return the existing main file; empty if no project is open, the project file is not valid anymore, or the user
     * did not choose a file inside the project
     */
    Optional<Path> mainFile() {
        if (project == null) {
            return Optional.empty();
        }
        try {
            project.reload();
        } catch (IOException e) {
            LOGGER.error("Could not read project file {}", project.getFile(), e);
            dialogs.showError("Could not read the project file: " + e.getMessage(), "Compile");
            return Optional.empty();
        }
        notifyChanged();
        Optional<Path> main = project.getMain().filter(Files::isRegularFile);
        if (main.isPresent()) {
            return main;
        }
        String title = project.getMain()
                .map(file -> "Main file " + file.getFileName() + " does not exist; choose the file to compile")
                .orElse("Main file is not set; choose the file to compile");
        Optional<Path> chosen = dialogs.openFile(title, project.getFolder(), sourceTypes);
        return chosen.filter(this::storeMain);
    }

    private void newProject() {
        dialogs.chooseDirectory("New project: choose a folder", startFolder()).ifPresent(folder -> {
            Path file = folder.resolve(Project.FILE_NAME);
            if (Files.exists(file)) {
                openProject(file);
            } else if (close()) {
                try {
                    open(Project.create(folder));
                } catch (IOException e) {
                    LOGGER.error("Could not create project in {}", folder, e);
                    dialogs.showError("Could not create the project: " + e.getMessage(), "New project");
                }
            }
        });
    }

    private void openProject() {
        dialogs.openFile("Open project", startFolder(), List.of(PROJECT_FILE)).ifPresent(this::openProject);
    }

    private void openProject(Path file) {
        try {
            open(Project.open(file));
        } catch (IOException e) {
            LOGGER.error("Could not open project {}", file, e);
            dialogs.showError("Could not open the project: " + e.getMessage(), "Open project");
        }
    }

    private void setCurrentFileAsMain() {
        Optional<Path> file = editor.getCurrentFile().map(File::toPath);
        if (file.isEmpty()) {
            dialogs.showError("Save the file to the project folder first.", "Set main file");
        } else {
            storeMain(file.get());
        }
    }

    private boolean storeMain(Path file) {
        if (!project.contains(file)) {
            dialogs.showError("The main file must be inside the project folder " + project.getFolder(), "Set main file");
            return false;
        }
        try {
            project.setMain(file);
            notifyChanged();
            return true;
        } catch (IOException e) {
            LOGGER.error("Could not save project file {}", project.getFile(), e);
            dialogs.showError("Could not save the project file: " + e.getMessage(), "Set main file");
            return false;
        }
    }

    private Path startFolder() {
        return getProject().map(Project::getFolder)
                .or(() -> editor.getCurrentFile().map(File::toPath))
                .orElse(null);
    }

    private void notifyChanged() {
        updateActions();
        changeListeners.forEach(Runnable::run);
    }

    private void updateActions() {
        closeProject.setEnabled(project != null);
        setMain.setEnabled(project != null);
    }
}
