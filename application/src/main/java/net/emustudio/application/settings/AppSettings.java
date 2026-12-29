/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.file.FileConfig;
import net.emustudio.emulib.application.RunMode;

import java.nio.file.Path;
import java.util.Objects;

@SuppressWarnings("unused")
public class AppSettings extends BasicSettingsImpl {
    public final static String KEY_USE_SCHEMA_GRID = "useSchemaGrid";
    public final static String KEY_SCHEMA_GRID_GAP = "schemaGridGap";
    public final static String KEY_THEME = "theme";
    public final static String KEY_SAVE_DEBUGGER_STATE = "saveDebuggerState";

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

    public enum Theme {
        LIGHT, DARK
    }
}
