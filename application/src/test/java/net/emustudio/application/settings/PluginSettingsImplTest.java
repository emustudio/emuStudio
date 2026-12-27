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
import net.emustudio.application.gui.P;
import net.emustudio.emulib.plugin.PluginDescriptor;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class PluginSettingsImplTest {
    public static final PluginDescriptor DESCRIPTOR = PluginDescriptor.parse(
            "type: cpu\npluginClass: test.Plugin\ntitle: Test\nversion: 1.0.0\nsettings:\n"
                    + "  - {name: text, label: Text, type: string, default: hello}\n"
                    + "  - {name: count, label: Count, type: integer}\n"
                    + "  - {name: ratio, label: Ratio, type: float}\n"
                    + "  - {name: enabled, label: Enabled, type: boolean}\n"
                    + "  - {name: baud, label: Baud rate, type: integer, choices: [300, 9600], default: 9600}\n"
                    + "  - {name: image, label: Image, type: file, extensions: [bin]}\n"
                    + "  - {name: folder, label: Folder, type: directory}\n"
                    + "  - {name: date, label: Date, type: local_date}\n"
                    + "  - {name: time, label: Time, type: local_time}\n"
                    + "  - {name: moment, label: Moment, type: local_date_time}\n"
                    + "  - {name: stamp, label: Stamp, type: offset_date_time}\n"
                    + "  - {name: disks, label: Disks, type: list, itemType: file, default: [a.dsk, b.dsk]}\n",
            "test"
    );

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testDefaultsAreTheDeclaredDefaultsInConfigurationForm() {
        Config defaults = PluginSettingsImpl.defaults(DESCRIPTOR);

        assertEquals("hello", defaults.get("text"));
        assertEquals(9600L, (long) defaults.get("baud"));
        assertEquals(List.of("a.dsk", "b.dsk"), defaults.get("disks"));
        assertEquals(3, defaults.size());
    }

    @Test
    public void testUndeclaredSettingsAreReportedAndKept() {
        Config config = Config.inMemory();
        config.set("old", 1);
        config.set("text", "x");
        PluginSettingsImpl settings = new PluginSettingsImpl(DESCRIPTOR, config);

        assertEquals(List.of("old"), settings.getUndeclaredNames());
        settings.set("text", "y");
        settings.remove("text");
        assertEquals(1, (int) config.get("old"));
    }

    @Test
    public void testEveryChangeIsSaved() {
        AtomicInteger saves = new AtomicInteger();
        PluginSettingsImpl settings = new PluginSettingsImpl(
                DESCRIPTOR, Config.inMemory(), new Object(), saves::incrementAndGet
        );

        settings.set("count", 1L);
        settings.remove("count");

        assertEquals(2, saves.get());
    }

    @Test
    public void testEveryTypeIsReadBackFromTheFile() throws Exception {
        Path file = folder.getRoot().toPath().resolve("computer.toml");
        OffsetDateTime stamp = OffsetDateTime.of(1975, 1, 31, 23, 59, 59, 0, ZoneOffset.ofHours(1));
        try (ComputerConfig computer = ComputerConfig.create("Test", file)) {
            computer.setCPU(plugin("cpu", PluginDescriptor.Type.CPU));
            PluginSettingsImpl settings = new PluginSettingsImpl(
                    DESCRIPTOR, computer.getCPU().orElseThrow().getPluginSettings(), computer, computer::save
            );
            settings.set("text", "hi");
            settings.set("count", 42L);
            settings.set("ratio", 2.5);
            settings.set("enabled", true);
            settings.set("baud", 300L);
            settings.set("image", Path.of("rom.bin"));
            settings.set("folder", Path.of("disks"));
            settings.set("date", LocalDate.of(1975, 1, 31));
            settings.set("time", LocalTime.of(23, 59, 59));
            settings.set("moment", LocalDateTime.of(1975, 1, 31, 23, 59, 59));
            settings.set("stamp", stamp);
            settings.set("disks", List.of(Path.of("c.dsk")));
        }

        try (ComputerConfig computer = ComputerConfig.load(file)) {
            PluginSettingsImpl settings = new PluginSettingsImpl(
                    DESCRIPTOR, computer.getCPU().orElseThrow().getPluginSettings()
            );
            assertEquals(Optional.of("hi"), settings.get("text", String.class));
            assertEquals(Optional.of(42L), settings.get("count", Long.class));
            assertEquals(Optional.of(2.5), settings.get("ratio", Double.class));
            assertEquals(Optional.of(true), settings.get("enabled", Boolean.class));
            assertEquals(Optional.of(300L), settings.get("baud", Long.class));
            assertEquals(Optional.of(Path.of("rom.bin")), settings.get("image", Path.class));
            assertEquals(Optional.of(Path.of("disks")), settings.get("folder", Path.class));
            assertEquals(Optional.of(LocalDate.of(1975, 1, 31)), settings.get("date", LocalDate.class));
            assertEquals(Optional.of(LocalTime.of(23, 59, 59)), settings.get("time", LocalTime.class));
            assertEquals(Optional.of(LocalDateTime.of(1975, 1, 31, 23, 59, 59)), settings.get("moment", LocalDateTime.class));
            assertEquals(Optional.of(stamp), settings.get("stamp", OffsetDateTime.class));
            assertEquals(Optional.of(List.of(Path.of("c.dsk"))), settings.getList("disks", Path.class));
        }
    }

    @Test
    public void testSettingsOfOneComputerCanBeWrittenWhileSaving() throws Exception {
        Path file = folder.getRoot().toPath().resolve("computer.toml");
        try (ComputerConfig computer = ComputerConfig.create("Test", file)) {
            computer.setCPU(plugin("cpu", PluginDescriptor.Type.CPU));
            computer.setMemory(plugin("memory", PluginDescriptor.Type.MEMORY));
            PluginSettingsImpl saving = new PluginSettingsImpl(
                    DESCRIPTOR, computer.getCPU().orElseThrow().getPluginSettings(), computer, computer::save
            );
            PluginSettingsImpl editing = new PluginSettingsImpl(
                    DESCRIPTOR, computer.getMemory().orElseThrow().getPluginSettings(), computer, () -> {
            });
            AtomicBoolean saved = new AtomicBoolean();
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try {
                Future<?> editor = executor.submit(() -> {
                    while (!saved.get()) {
                        editing.set("count", 1L);
                        editing.remove("count");
                    }
                });
                try {
                    for (long i = 0; i < 100; i++) {
                        saving.set("count", i);
                    }
                } finally {
                    saved.set(true);
                }
                editor.get();
            } finally {
                executor.shutdownNow();
            }
        }

        try (ComputerConfig computer = ComputerConfig.load(file)) {
            assertEquals(99, computer.getCPU().orElseThrow().getPluginSettings().<Number>get("count").intValue());
        }
    }

    private static PluginConfig plugin(String id, PluginDescriptor.Type type) {
        return PluginConfig.create(id, type, id, id + ".jar", P.of(0, 0), Config.inMemory());
    }
}
