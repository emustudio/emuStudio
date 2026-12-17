/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.settings;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.emulib.application.settings.PluginSettings;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class PluginSettingsImplTest {
    private static final String PREFIX = PluginSettings.EMUSTUDIO_PREFIX;

    private final Config pluginConfig = Config.inMemory();
    private final AtomicInteger saves = new AtomicInteger();

    @Test
    public void prefixedKeysAreReadOnlyViewsOfApplicationSettings() {
        Config stored = Config.inMemory();
        stored.set(AppSettings.KEY_NOGUI, false);
        AppSettings application = new AppSettings(stored, true);
        application.set("string", "value");
        application.set("boolean", true);
        application.set("int", 7);
        application.set("long", 8L);
        application.set("double", 1.25);
        application.set("array", List.of("a", "b"));
        PluginSettingsImpl settings = settings(application);

        assertEquals(Optional.of(true), settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI));
        assertEquals(Optional.of("value"), settings.getString(PREFIX + "string"));
        assertEquals(Optional.of(true), settings.getBoolean(PREFIX + "boolean"));
        assertEquals(Optional.of(7), settings.getInt(PREFIX + "int"));
        assertEquals(Optional.of(8L), settings.getLong(PREFIX + "long"));
        assertEquals(Optional.of(1.25), settings.getDouble(PREFIX + "double"));
        assertEquals(List.of("a", "b"), settings.getArray(PREFIX + "array"));
        assertEquals(Optional.empty(), settings.getString(PREFIX + "missing"));
        assertEquals(List.of(), settings.getArray(PREFIX + "missing"));
        assertRejectsPrefix(() -> settings.set(PREFIX + "key", "value"));
        assertRejectsPrefix(() -> settings.set(PREFIX + "key", null));
        assertRejectsPrefix(() -> settings.getSubSettings(PREFIX + "key"));
        assertRejectsPrefix(() -> settings.setSubSettings(PREFIX + "key"));
    }

    @Test
    public void everySupportedLocalValueRoundTripsAndEachChangeIsSaved() {
        PluginSettingsImpl settings = settings();

        settings.set("name", "emuStudio");
        settings.set("flag", true);
        settings.set("count", 42);
        settings.set("bigNum", 100000L);
        settings.set("ratio", 2.718);
        settings.set("list", List.of("one", "two"));
        settings.set("removed", "value");
        settings.set("removed", null);

        assertEquals(Optional.of("emuStudio"), settings.getString("name"));
        assertEquals(Optional.of(true), settings.getBoolean("flag"));
        assertEquals(Optional.of(42), settings.getInt("count"));
        assertEquals(Optional.of(100000L), settings.getLong("bigNum"));
        assertEquals(Optional.of(2.718), settings.getDouble("ratio"));
        assertEquals(List.of("one", "two"), settings.getArray("list"));
        assertEquals(Optional.empty(), settings.getString("removed"));
        assertEquals(8, saves.get());
    }

    @Test
    public void missingOrMismatchedLocalValuesAreEmpty() {
        PluginSettingsImpl settings = settings();
        settings.set("text", "value");
        settings.set("tooBigForInt", Long.MAX_VALUE);

        assertEquals(Optional.empty(), settings.getString("missing"));
        assertEquals(Optional.empty(), settings.getLong("missing"));
        assertEquals(Optional.empty(), settings.getSubSettings("missing"));
        assertEquals(Optional.empty(), settings.getBoolean("text"));
        assertEquals(Optional.empty(), settings.getInt("text"));
        assertEquals(Optional.empty(), settings.getDouble("text"));
        assertEquals(List.of(), settings.getArray("text"));
        assertEquals(Optional.empty(), settings.getSubSettings("text"));
        assertEquals(Optional.empty(), settings.getInt("tooBigForInt"));
    }

    @Test
    public void integralNumbersConvertBetweenNumericTypes() {
        pluginConfig.set("int", 5);
        pluginConfig.set("long", 6L);

        PluginSettingsImpl settings = settings();

        assertEquals(Optional.of(5L), settings.getLong("int"));
        assertEquals(Optional.of(6), settings.getInt("long"));
        assertEquals(Optional.of(5.0), settings.getDouble("int"));
    }

    @Test
    public void unsupportedValueTypesAreRejected() {
        PluginSettingsImpl settings = settings();

        assertThrows(IllegalArgumentException.class, () -> settings.set("object", new Object()));
        assertThrows(IllegalArgumentException.class, () -> settings.set("numbers", List.of(1, 2)));
    }

    @Test
    public void subSettingsShareTheSaveCallbackAndApplicationSettings() {
        AppSettings application = new AppSettings(Config.inMemory(), false);
        application.set("shared", "app");
        PluginSettingsImpl settings = settings(application);

        PluginSettings nested = settings.setSubSettings("nested");
        nested.set("message", "hello");

        assertEquals(Optional.of("hello"), settings.getSubSettings("nested").orElseThrow().getString("message"));
        assertEquals(Optional.of("app"), nested.getString(PREFIX + "shared"));
        assertEquals(2, saves.get());
    }

    private PluginSettingsImpl settings() {
        return settings(new AppSettings(Config.inMemory(), false));
    }

    private PluginSettingsImpl settings(AppSettings application) {
        return new PluginSettingsImpl(pluginConfig, application, saves::incrementAndGet);
    }

    private static void assertRejectsPrefix(ThrowingRunnable mutation) {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, mutation);
        assertTrue(failure.getMessage(), failure.getMessage().contains(PREFIX));
    }
}
