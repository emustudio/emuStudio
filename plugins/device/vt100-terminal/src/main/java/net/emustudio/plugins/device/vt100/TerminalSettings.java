/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.application.settings.CannotUpdateSettingException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import javax.annotation.concurrent.NotThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@NotThreadSafe
public class TerminalSettings {
    private final static Logger LOGGER = LoggerFactory.getLogger(TerminalSettings.class);

    public final static String DEFAULT_INPUT_FILE_NAME = "vt100-terminal.in";
    public final static String DEFAULT_OUTPUT_FILE_NAME = "vt100-terminal.out";
    public final static int DEFAULT_COLUMNS = 80;
    public final static int DEFAULT_ROWS = 24;
    public final static int DEFAULT_INPUT_READ_DELAY_MILLIS = 0;

    private final static String KEY_INPUT_FILE_NAME = "inputFileName";
    private final static String KEY_OUTPUT_FILE_NAME = "outputFileName";
    private final static String KEY_INPUT_READ_DELAY_MILLIS = "inputReadDelayMillis";
    private final static String KEY_COLUMNS = "columns";
    private final static String KEY_ROWS = "rows";

    private final Dialogs dialogs;
    private final PluginSettings settings;
    private final boolean guiSupported;

    private final List<SizeChangedObserver> sizeChangedObservers = new ArrayList<>();

    private volatile Path inputPath = Path.of(DEFAULT_INPUT_FILE_NAME);
    private volatile Path outputPath = Path.of(DEFAULT_OUTPUT_FILE_NAME);
    private int inputReadDelayMillis = DEFAULT_INPUT_READ_DELAY_MILLIS;
    private int columns = DEFAULT_COLUMNS;
    private int rows = DEFAULT_ROWS;

    public interface SizeChangedObserver {
        void sizeChanged(int columns, int rows);
    }

    TerminalSettings(PluginSettings settings, Dialogs dialogs) {
        this.dialogs = Objects.requireNonNull(dialogs);
        this.settings = Objects.requireNonNull(settings);

        guiSupported = !settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
        readSettings();
    }

    public void addSizeChangedObserver(SizeChangedObserver observer) {
        this.sizeChangedObservers.add(observer);
    }

    public void destroy() {
        sizeChangedObservers.clear();
    }

    public boolean isGuiSupported() {
        return guiSupported;
    }

    public int getInputReadDelayMillis() {
        return inputReadDelayMillis;
    }

    public void setInputReadDelayMillis(int inputReadDelayMillis) {
        this.inputReadDelayMillis = inputReadDelayMillis;
    }

    public Path getInputPath() {
        return inputPath;
    }

    public boolean isInputConfigured() {
        return !inputPath.equals(Path.of(DEFAULT_INPUT_FILE_NAME));
    }

    public void setInputPath(Path inputPath) {
        this.inputPath = inputPath;
    }

    public Path getOutputPath() {
        return outputPath;
    }

    public void setOutputPath(Path outputFileName) {
        this.outputPath = outputFileName;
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
        sizeChangedObservers.forEach(a -> a.sizeChanged(columns, rows));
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

    private void readSettings() {
        this.inputPath = Path.of(settings.getString(KEY_INPUT_FILE_NAME).orElse(DEFAULT_INPUT_FILE_NAME));
        this.outputPath = Path.of(settings.getString(KEY_OUTPUT_FILE_NAME).orElse(DEFAULT_OUTPUT_FILE_NAME));
        try {
            this.inputReadDelayMillis = settings.getInt(KEY_INPUT_READ_DELAY_MILLIS).orElse(DEFAULT_INPUT_READ_DELAY_MILLIS);
        } catch (NumberFormatException e) {
            this.inputReadDelayMillis = DEFAULT_INPUT_READ_DELAY_MILLIS;
            LOGGER.error(
                    "Could not read '" + KEY_INPUT_READ_DELAY_MILLIS + "' setting. Using default value ({})", inputReadDelayMillis, e
            );
        }
        try {
            this.columns = settings.getInt(KEY_COLUMNS).orElse(DEFAULT_COLUMNS);
        } catch (NumberFormatException e) {
            this.columns = DEFAULT_COLUMNS;
            LOGGER.error(
                    "Could not read '" + KEY_COLUMNS + "' setting. Using default value ({})", columns, e
            );
        }
        try {
            this.rows = settings.getInt(KEY_ROWS).orElse(DEFAULT_ROWS);
        } catch (NumberFormatException e) {
            this.rows = DEFAULT_ROWS;
            LOGGER.error(
                    "Could not read '" + KEY_ROWS + "' setting. Using default value ({})", rows, e
            );
        }

        if (!guiSupported && (columns <= 0 || rows <= 0)) {
            throw new IllegalArgumentException("Terminal columns and rows must be positive");
        }
        if (!guiSupported && inputReadDelayMillis < 0) {
            throw new IllegalArgumentException("Terminal inputReadDelayMillis must be nonnegative");
        }
        if (!inputPath.toString().isBlank() && !outputPath.toString().isBlank()
                && inputPath.toAbsolutePath().normalize().equals(outputPath.toAbsolutePath().normalize())) {
            if (!guiSupported) throw new IllegalArgumentException("Terminal input and output must use different files");
            LOGGER.error("VT100 Terminal settings: Input path is not allowed to be equal to the output path. Setting to default.");
            this.inputPath = Path.of(DEFAULT_INPUT_FILE_NAME);
            this.outputPath = Path.of(DEFAULT_OUTPUT_FILE_NAME);
        }
    }
}
