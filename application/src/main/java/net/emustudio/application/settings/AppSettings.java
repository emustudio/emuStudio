/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.file.FileConfig;
import net.emustudio.emulib.application.RunMode;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

@SuppressWarnings("unused")
public class AppSettings extends BasicSettingsImpl {
    public final static String KEY_USE_SCHEMA_GRID = "useSchemaGrid";
    public final static String KEY_SCHEMA_GRID_GAP = "schemaGridGap";
    public final static String KEY_LOOK_AND_FEEL = "lookAndFeel";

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

    public Optional<String> getLookAndFeel() {
        return getString(KEY_LOOK_AND_FEEL);
    }
}
