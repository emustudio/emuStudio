/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100.interaction;

import net.emustudio.emulib.SleepUtils;
import net.emustudio.plugins.device.vt100.TerminalSettings;
import net.emustudio.plugins.device.vt100.api.Keyboard;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

public class KeyboardFromFile extends Keyboard {
    private final long delayNanos;
    private final Path inputFile;
    private final boolean inputConfigured;

    public KeyboardFromFile(TerminalSettings settings) {
        this.delayNanos = settings.getInputReadDelayMillis() * 1000000L;
        this.inputFile = Objects.requireNonNull(settings.getInputPath());
        this.inputConfigured = settings.isInputConfigured();
    }

    public void process() {
        if (inputFile.toString().isBlank() || (!inputConfigured && Files.notExists(inputFile))) return;
        if (!Files.isRegularFile(inputFile) || !Files.isReadable(inputFile)) {
            throw new IllegalArgumentException("Cannot read terminal input " + inputFile);
        }
        try (FileInputStream in = new FileInputStream(inputFile.toFile())) {
            int key;
            while ((key = in.read()) != -1) {
                notifyOnKey((byte) key);
                if (delayNanos > 0) {
                    SleepUtils.preciseSleepNanos(delayNanos);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read terminal input " + inputFile, e);
        }
    }
}
