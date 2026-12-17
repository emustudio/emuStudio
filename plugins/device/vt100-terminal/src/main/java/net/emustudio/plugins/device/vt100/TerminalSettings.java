/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.application.settings.CannotUpdateSettingException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.concurrent.NotThreadSafe;
import java.nio.file.Path;
import java.util.Objects;

@NotThreadSafe
public final class TerminalSettings {
    private static final Logger LOGGER = LoggerFactory.getLogger(TerminalSettings.class);

    static final String DEFAULT_INPUT_FILE_NAME = "vt100-terminal.in";
    static final String DEFAULT_OUTPUT_FILE_NAME = "vt100-terminal.out";
    public static final int DEFAULT_COLUMNS = 80;
    public static final int DEFAULT_ROWS = 24;

    private static final String KEY_INPUT_FILE_NAME = "inputFileName";
    private static final String KEY_OUTPUT_FILE_NAME = "outputFileName";
    private static final String KEY_INPUT_READ_DELAY_MILLIS = "inputReadDelayMillis";
    private static final String KEY_COLUMNS = "columns";
    private static final String KEY_ROWS = "rows";

    private final PluginSettings settings;
    private final Dialogs dialogs;
    private final boolean guiSupported;

    private Path inputPath;
    private Path outputPath;
    private int inputReadDelayMillis;
    private int columns;
    private int rows;

    TerminalSettings(PluginSettings settings, Dialogs dialogs) {
        this.settings = Objects.requireNonNull(settings);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.guiSupported = !settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);

        inputPath = Path.of(settings.getString(KEY_INPUT_FILE_NAME).orElse(DEFAULT_INPUT_FILE_NAME));
        outputPath = Path.of(settings.getString(KEY_OUTPUT_FILE_NAME).orElse(DEFAULT_OUTPUT_FILE_NAME));
        inputReadDelayMillis = readInt(KEY_INPUT_READ_DELAY_MILLIS, 0);
        columns = readInt(KEY_COLUMNS, DEFAULT_COLUMNS);
        rows = readInt(KEY_ROWS, DEFAULT_ROWS);
        validate();
    }

    boolean isGuiSupported() {
        return guiSupported;
    }

    boolean isInputConfigured() {
        return !inputPath.equals(Path.of(DEFAULT_INPUT_FILE_NAME));
    }

    public Path getInputPath() {
        return inputPath;
    }

    public void setInputPath(Path inputPath) {
        this.inputPath = inputPath;
    }

    public Path getOutputPath() {
        return outputPath;
    }

    public void setOutputPath(Path outputPath) {
        this.outputPath = outputPath;
    }

    public int getInputReadDelayMillis() {
        return inputReadDelayMillis;
    }

    public void setInputReadDelayMillis(int inputReadDelayMillis) {
        this.inputReadDelayMillis = inputReadDelayMillis;
    }

    public int getColumns() {
        return columns;
    }

    public int getRows() {
        return rows;
    }

    public void setSize(int columns, int rows) {
        this.columns = columns;
        this.rows = rows;
    }

    public void write() {
        try {
            settings.set(KEY_INPUT_READ_DELAY_MILLIS, inputReadDelayMillis);
            settings.set(KEY_OUTPUT_FILE_NAME, outputPath.toString());
            settings.set(KEY_INPUT_FILE_NAME, inputPath.toString());
            settings.set(KEY_COLUMNS, columns);
            settings.set(KEY_ROWS, rows);
        } catch (CannotUpdateSettingException e) {
            LOGGER.error("Could not update settings", e);
            dialogs.showError("Could not save settings. Please see log file for details.", "VT100 Terminal");
        }
    }

    private int readInt(String key, int defaultValue) {
        try {
            return settings.getInt(key).orElse(defaultValue);
        } catch (NumberFormatException e) {
            LOGGER.error("Could not read '{}' setting. Using default value ({})", key, defaultValue, e);
            return defaultValue;
        }
    }

    private void validate() {
        if (!guiSupported && (columns <= 0 || rows <= 0)) {
            throw new IllegalArgumentException("Terminal columns and rows must be positive");
        }
        if (!guiSupported && inputReadDelayMillis < 0) {
            throw new IllegalArgumentException("Terminal inputReadDelayMillis must be nonnegative");
        }
        if (!inputPath.toString().isBlank() && !outputPath.toString().isBlank()
                && inputPath.toAbsolutePath().normalize().equals(outputPath.toAbsolutePath().normalize())) {
            if (!guiSupported) {
                throw new IllegalArgumentException("Terminal input and output must use different files");
            }
            LOGGER.error("VT100 Terminal settings: Input path is not allowed to be equal to the output path. Setting to default.");
            inputPath = Path.of(DEFAULT_INPUT_FILE_NAME);
            outputPath = Path.of(DEFAULT_OUTPUT_FILE_NAME);
        }
    }
}
