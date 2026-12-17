/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.application.settings.CannotUpdateSettingException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import org.junit.Test;

import java.nio.file.Path;
import java.util.Map;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class TerminalSettingsTest {
    private final Dialogs dialogs = niceMock(Dialogs.class);

    @Test
    public void missingSettingsUseDefaults() {
        TerminalSettings settings = new TerminalSettings(TestSettings.headless(), dialogs);

        assertEquals(Path.of("vt100-terminal.in"), settings.getInputPath());
        assertEquals(Path.of("vt100-terminal.out"), settings.getOutputPath());
        assertEquals(0, settings.getInputReadDelayMillis());
        assertEquals(80, settings.getColumns());
        assertEquals(24, settings.getRows());
        assertFalse(settings.isInputConfigured());
    }

    @Test
    public void configuredSettingsAreRead() {
        TestSettings configured = TestSettings.headless()
                .with("inputFileName", "keys.txt")
                .with("outputFileName", "screen.txt")
                .with("inputReadDelayMillis", 5)
                .with("columns", 132)
                .with("rows", 43);

        TerminalSettings settings = new TerminalSettings(configured, dialogs);

        assertEquals(Path.of("keys.txt"), settings.getInputPath());
        assertEquals(Path.of("screen.txt"), settings.getOutputPath());
        assertEquals(5, settings.getInputReadDelayMillis());
        assertEquals(132, settings.getColumns());
        assertEquals(43, settings.getRows());
        assertTrue(settings.isInputConfigured());
    }

    @Test
    public void unparsableNumbersFallBackToDefaults() {
        TestSettings configured = TestSettings.headless()
                .with("inputReadDelayMillis", "soon")
                .with("columns", "wide")
                .with("rows", "tall");

        TerminalSettings settings = new TerminalSettings(configured, dialogs);

        assertEquals(0, settings.getInputReadDelayMillis());
        assertEquals(80, settings.getColumns());
        assertEquals(24, settings.getRows());
    }

    @Test
    public void headlessTerminalRejectsNonPositiveSize() {
        assertThrows(IllegalArgumentException.class,
                () -> new TerminalSettings(TestSettings.headless().with("columns", 0), dialogs));
        assertThrows(IllegalArgumentException.class,
                () -> new TerminalSettings(TestSettings.headless().with("rows", -1), dialogs));
    }

    @Test
    public void headlessTerminalRejectsNegativeInputDelay() {
        TestSettings configured = TestSettings.headless().with("inputReadDelayMillis", -1);

        assertThrows(IllegalArgumentException.class, () -> new TerminalSettings(configured, dialogs));
    }

    @Test
    public void headlessTerminalRejectsSameFileForInputAndOutput() {
        TestSettings configured = TestSettings.headless()
                .with("inputFileName", "dir/../same.txt")
                .with("outputFileName", "same.txt");

        assertThrows(IllegalArgumentException.class, () -> new TerminalSettings(configured, dialogs));
    }

    @Test
    public void guiTerminalReplacesSameInputAndOutputFileWithDefaults() {
        TestSettings configured = TestSettings.gui()
                .with("inputFileName", "same.txt")
                .with("outputFileName", "same.txt");

        TerminalSettings settings = new TerminalSettings(configured, dialogs);

        assertTrue(settings.isGuiSupported());
        assertEquals(Path.of("vt100-terminal.in"), settings.getInputPath());
        assertEquals(Path.of("vt100-terminal.out"), settings.getOutputPath());
    }

    @Test
    public void writeStoresAllValues() {
        TestSettings stored = TestSettings.gui();
        TerminalSettings settings = new TerminalSettings(stored, dialogs);
        settings.setInputPath(Path.of("keys.txt"));
        settings.setOutputPath(Path.of("screen.txt"));
        settings.setInputReadDelayMillis(7);
        settings.setSize(100, 30);

        settings.write();

        assertEquals(Map.of(
                PluginSettings.EMUSTUDIO_NO_GUI, false,
                "inputFileName", "keys.txt",
                "outputFileName", "screen.txt",
                "inputReadDelayMillis", 7,
                "columns", 100,
                "rows", 30), stored.values);
    }

    @Test
    public void failedWriteShowsError() {
        TestSettings readOnly = new TestSettings() {
            @Override
            public void set(String key, Object value) {
                throw new CannotUpdateSettingException("read-only");
            }
        };
        Dialogs strictDialogs = strictMock(Dialogs.class);
        strictDialogs.showError("Could not save settings. Please see log file for details.", "VT100 Terminal");
        replay(strictDialogs);
        TerminalSettings settings = new TerminalSettings(readOnly, strictDialogs);

        settings.write();

        verify(strictDialogs);
    }
}
