/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.file.FileConfig;
import net.emustudio.emulib.application.RunMode;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

@SuppressWarnings("unused")
public class AppSettings extends BasicSettingsImpl {
    public final static String KEY_USE_SCHEMA_GRID = "useSchemaGrid";
    public final static String KEY_SCHEMA_GRID_GAP = "schemaGridGap";
    public final static String KEY_THEME = "theme";
    public final static String KEY_SAVE_DEBUGGER_STATE = "saveDebuggerState";
    public final static String KEY_REOPEN_LAST_PROJECT = "reopenLastProject";
    public final static String KEY_LAST_PROJECT = "lastProject";

    private final static int DEFAULT_GRID_GAP = 20;

    private final RunMode runMode;

    public AppSettings(Config config, RunMode runMode) {
        super(config, () -> {
        });
        this.runMode = Objects.requireNonNull(runMode);
    }

    public static AppSettings fromFile(Path file, RunMode runMode) {
        FileConfig config = FileConfig.builder(file).autosave().concurrent().sync().build();
        config.load();
        return new AppSettings(config, runMode);
    }

    public RunMode getRunMode() {
        return runMode;
    }

    public boolean useSchemaGrid() {
        return getBoolean(KEY_USE_SCHEMA_GRID, true);
    }

    public void setUseSchemaGrid(boolean useGrid) {
        setBoolean(KEY_USE_SCHEMA_GRID, useGrid);
    }

    public int getSchemaGridGap() {
        return getInt(KEY_SCHEMA_GRID_GAP, DEFAULT_GRID_GAP);
    }

    public void setSchemaGridGap(int value) {
        setInt(KEY_SCHEMA_GRID_GAP, value);
    }

    /**
     * @return theme of the GUI; light if the setting is missing or unknown
     */
    public Theme getTheme() {
        String name = getString(KEY_THEME).orElse("");
        return Theme.DARK.name().equalsIgnoreCase(name.trim()) ? Theme.DARK : Theme.LIGHT;
    }

    public void setTheme(Theme theme) {
        setString(KEY_THEME, theme.name());
    }

    /**
     * @return true if breakpoints, watches and annotations of each computer are saved and restored
     */
    public boolean isDebuggerStateSaved() {
        return getBoolean(KEY_SAVE_DEBUGGER_STATE, true);
    }

    public void setDebuggerStateSaved(boolean saved) {
        setBoolean(KEY_SAVE_DEBUGGER_STATE, saved);
    }

    /**
     * @return true if the last open project is opened again at startup
     */
    public boolean isLastProjectReopened() {
        return getBoolean(KEY_REOPEN_LAST_PROJECT, true);
    }

    public void setLastProjectReopened(boolean reopened) {
        setBoolean(KEY_REOPEN_LAST_PROJECT, reopened);
    }

    /**
     * @return project file of the last open project, for all computers; empty if it was closed
     */
    public Optional<Path> getLastProject() {
        return getString(KEY_LAST_PROJECT).filter(path -> !path.isBlank()).flatMap(path -> {
            try {
                return Optional.of(Path.of(path));
            } catch (InvalidPathException e) {
                return Optional.empty();
            }
        });
    }

    /**
     * @param projectFile project file of the open project; null if the project was closed
     */
    public void setLastProject(Path projectFile) {
        if (projectFile == null) {
            remove(KEY_LAST_PROJECT);
        } else {
            setString(KEY_LAST_PROJECT, projectFile.toAbsolutePath().normalize().toString());
        }
    }

    public enum Theme {
        LIGHT, DARK
    }
}
