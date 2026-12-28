/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.settings.AppSettings.Theme;
import net.emustudio.emulib.application.RunMode;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class AppSettingsTest {
    private final Config config = Config.inMemory();
    private final AppSettings settings = new AppSettings(config, RunMode.GUI);

    @Test
    public void testMissingOrUnknownThemeIsLight() {
        assertEquals(Theme.LIGHT, settings.getTheme());

        config.set("theme", "purple");
        assertEquals(Theme.LIGHT, settings.getTheme());
    }

    @Test
    public void testThemeIgnoresCase() {
        config.set("theme", "dark");
        assertEquals(Theme.DARK, settings.getTheme());
    }
}
