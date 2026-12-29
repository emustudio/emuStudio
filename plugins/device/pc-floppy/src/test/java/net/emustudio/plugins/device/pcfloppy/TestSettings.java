/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcfloppy;

import net.emustudio.emulib.application.PluginSettings;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import static org.easymock.EasyMock.*;

final class TestSettings {

    static PluginSettings emptySettings() {
        return settings(Map.of());
    }

    static PluginSettings settings(Map<String, ?> values) {
        PluginSettings settings = createNiceMock(PluginSettings.class);
        expect(settings.getPath(anyString()))
                .andAnswer(() -> Optional.ofNullable((Path) values.get((String) getCurrentArguments()[0]))).anyTimes();
        expect(settings.getInt(anyString()))
                .andAnswer(() -> Optional.ofNullable((Integer) values.get((String) getCurrentArguments()[0]))).anyTimes();
        expect(settings.getBoolean(anyString()))
                .andAnswer(() -> Optional.ofNullable((Boolean) values.get((String) getCurrentArguments()[0]))).anyTimes();
        replay(settings);
        return settings;
    }
}
