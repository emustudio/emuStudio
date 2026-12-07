/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem;

import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.easymock.EasyMock.createNiceMock;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.replay;
import static org.junit.Assert.*;

public class MemoryImplTest {
    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private MemoryImpl memory;

    @Before
    public void setUp() {
        memory = createMemory(new PluginSettingsMock().mock());
    }

    @After
    public void tearDown() {
        if (memory != null) {
            memory.destroy();
        }
    }

    @Test
    public void metadataIsAvailable() {
        assertNotEquals("(unknown)", memory.getPluginDescriptor().version());
        assertNotEquals("(unknown)", memory.getPluginDescriptor().copyright());
        assertFalse(memory.getPluginDescriptor().description().isEmpty());
    }

    @Test
    public void initializeNormalizesCoreSettings() throws PluginInitializationException {
        assertInitialization(settings(), 1, 0);
        assertInitialization(settings().set("banksCount", -1), 1, 0);
        assertInitialization(settings().set("banksCount", 0), 1, 0);
        assertInitialization(settings().set("banksCount", 3).set("commonBoundary", 128), 3, 128);
        assertInitialization(settings().set("commonBoundary", -5), 1, 0);
    }

    @Test
    public void parsesHumanReadableMemorySizes() {
        assertEquals(65536, MemoryImpl.parseSizeString("64K"));
        assertEquals(65536, MemoryImpl.parseSizeString("64k"));
        assertEquals(1048576, MemoryImpl.parseSizeString("1M"));
        assertEquals(1048576, MemoryImpl.parseSizeString("1m"));
        assertEquals(512, MemoryImpl.parseSizeString("512"));
    }

    @Test
    public void rejectsInvalidHumanReadableMemorySizes() {
        for (String size : List.of("", "K", "1G", "-1", "0", "0K", "-1M", "2048M")) {
            try {
                MemoryImpl.parseSizeString(size);
                fail("Expected invalid memory size: " + size);
            } catch (NumberFormatException ignored) {
            }
        }
    }

    @Test
    public void initializesFromPositiveMemorySizes() throws PluginInitializationException {
        for (String key : List.of("size", "memorySize")) {
            assertMemorySize(settings().set(key, 65536), 65536);
            assertMemorySize(settings().set(key, "64K"), 65536);
            assertMemorySize(settings().set(key, "1M"), 1048576);
        }
    }

    @Test
    public void initializeLoadsImagesAndRomRanges() throws Exception {
        Path image = image("init.bin", (byte) 1, (byte) 2, (byte) 3);
        MemoryImpl mem = createMemory(settings()
                .set("imageName0", image.toString()).set("imageAddress0", 0).set("imageBank0", 0)
                .set("ROMfrom0", 0).set("ROMto0", 1).mock());
        try {
            mem.initialize();
            MemoryContextImpl context = context(mem);
            assertEquals(Byte.valueOf((byte) 1), context.read(0));
            assertEquals(Byte.valueOf((byte) 3), context.read(2));
            assertTrue(context.isReadOnly(0));
            assertTrue(context.isReadOnly(1));
            assertFalse(context.isReadOnly(2));
        } finally {
            mem.destroy();
        }
    }

    @Test
    public void initializeIgnoresMissingImage() throws PluginInitializationException {
        MemoryImpl mem = createMemory(settings()
                .set("imageName0", "/nonexistent/file.bin").set("imageAddress0", 0).set("imageBank0", 0).mock());
        try {
            mem.initialize();
            assertEquals(256, context(mem).getSize());
        } finally {
            mem.destroy();
        }
    }

    @Test
    public void initializeRejectsNonPositiveMemorySizes() {
        for (String key : List.of("size", "memorySize")) {
            for (int size : List.of(0, -1)) {
                assertInvalidMemorySize(settings().set(key, size), key);
                assertInvalidMemorySize(settings().set(key, String.valueOf(size)), key);
            }
            assertInvalidMemorySize(settings().set(key, (long) Integer.MIN_VALUE - 1), key);
        }
    }

    @Test
    public void loadImageLoadsBytesAndMissingFileThrows() throws Exception {
        MemoryImpl mem = createMemory(settings().mock());
        Path image = image("direct.bin", (byte) 0x12, (byte) 0x34);
        Files.writeString(image.resolveSibling("direct.bin.meta"), "invalid sidecar");
        try {
            mem.initialize();
            mem.loadImage(image, 0, 0);
            assertEquals(Byte.valueOf((byte) 0x12), context(mem).read(0));
            try {
                mem.loadImage(Path.of("/nonexistent/file.bin"), 0, 0);
                fail("Expected IOException");
            } catch (IOException ignored) {
            }
        } finally {
            mem.destroy();
        }
    }

    @Test
    public void overflowingTapBlockRestoresBankAndKeepsEarlierWrites() throws Exception {
        byte[] validBlock = {
                0x13, 0, 0, 3, 0x51, 0x41, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20,
                1, 0, (byte) 0xFF, (byte) 0xFF, 0, 0, 0x12,
                3, 0, (byte) 0xFF, 0x5A, (byte) 0xA5
        };
        byte[] overflowingBlock = {
                0x13, 0, 0, 3, 0x51, 0x41, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20,
                2, 0, (byte) 0xFF, (byte) 0xFF, 0, 0, 0x11,
                4, 0, (byte) 0xFF, (byte) 0xAA, (byte) 0xBB, (byte) 0xEE
        };
        Path failingImage = image("overflow.tap", validBlock);
        Files.write(failingImage, overflowingBlock, StandardOpenOption.APPEND);
        Path validImage = image("valid.tap", validBlock);
        MemoryImpl mem = createMemory(settings()
                .set("size", "64K").set("banksCount", 2).set("commonBoundary", 65536).mock());
        try {
            mem.initialize();
            MemoryContextImpl context = context(mem);

            IOException failure = assertThrows(IOException.class, () -> mem.loadImage(failingImage, 0, 1));
            assertTrue(failure.getMessage(), failure.getMessage().contains("exceeds memory bank"));
            assertEquals(0, context.getSelectedBank());
            assertEquals(Byte.valueOf((byte) 0), context.read(0xFFFF));
            assertEquals(Byte.valueOf((byte) 0x5A), context.readBank(0xFFFF, 1));

            mem.loadImage(validImage, 0, 1);
            assertEquals(1, context.getSelectedBank());
            assertEquals(Byte.valueOf((byte) 0x5A), context.read(0xFFFF));
        } finally {
            mem.destroy();
        }
    }

    @Test
    public void saveCoreSettingsRewritesAndRemovesImages() {
        PluginSettingsMock settings = settings()
                .set("imageName0", "old0.bin").set("imageAddress0", 7)
                .set("imageName1", "old1.bin").set("imageAddress1", 8);
        MemoryImpl mem = createMemory(settings.mock());
        try {
            mem.saveCoreSettings(2, 100, List.of("a.bin", "b.bin"), List.of(1, 2), List.of(0, 1));
            assertEquals(2, settings.getInt("banksCount", 0));
            assertEquals(100, settings.getInt("commonBoundary", 0));
            assertEquals(Optional.of("b.bin"), settings.getString("imageName1"));
            assertEquals(Optional.of(1), settings.getInt("imageBank1"));
            mem.saveCoreSettings(1, 0, Collections.emptyList(), Collections.emptyList(), Collections.emptyList());
            assertFalse(settings.contains("imageName0"));
            assertFalse(settings.contains("imageName1"));
        } finally {
            mem.destroy();
        }
    }

    @Test
    public void saveRomRangesRewritesAndRemovesRanges() throws PluginInitializationException {
        PluginSettingsMock settings = settings();
        MemoryImpl mem = createMemory(settings.mock());
        try {
            mem.initialize();
            MemoryContextImpl context = context(mem);
            context.setReadOnly(new RangeTree.Range(10, 15));
            mem.saveROMRanges();
            assertEquals(Optional.of(10), settings.getInt("ROMfrom0"));
            assertEquals(Optional.of(15), settings.getInt("ROMto0"));
            context.setReadWrite(new RangeTree.Range(10, 15));
            mem.saveROMRanges();
            assertFalse(settings.contains("ROMfrom0"));
        } finally {
            mem.destroy();
        }
    }

    @Test
    public void guiSupportTracksNoGuiFlag() {
        MemoryImpl supported = createMemory(settings().mock());
        assertTrue(supported.isShowSettingsSupported());
        supported.destroy();
        MemoryImpl mem = createMemory(new PluginSettingsMock().set(PluginSettings.EMUSTUDIO_NO_GUI, true).mock());
        try {
            assertFalse(mem.isShowSettingsSupported());
            mem.showSettings(null);
        } finally {
            mem.destroy();
        }
    }

    private void assertMemorySize(PluginSettingsMock settings, int expectedSize) throws PluginInitializationException {
        MemoryImpl mem = createMemory(settings.mock());
        try {
            mem.initialize();
            assertEquals(expectedSize, context(mem).getSize());
        } finally {
            mem.destroy();
        }
    }

    private void assertInvalidMemorySize(PluginSettingsMock settings, String key) {
        MemoryImpl mem = createMemory(settings.mock());
        try {
            PluginInitializationException failure = assertThrows(PluginInitializationException.class, mem::initialize);
            assertTrue(failure.getMessage(), failure.getMessage().contains("'" + key + "'"));
            assertTrue(failure.getMessage(), failure.getMessage().contains("positive"));
        } finally {
            mem.destroy();
        }
    }

    private void assertInitialization(PluginSettingsMock settings, int banks, int commonBoundary)
            throws PluginInitializationException {
        MemoryImpl mem = createMemory(settings.mock());
        try {
            mem.initialize();
            assertEquals(256, context(mem).getSize());
            assertEquals(banks, context(mem).getBanksCount());
            assertEquals(commonBoundary, context(mem).getCommonBoundary());
        } finally {
            mem.destroy();
        }
    }

    private Path image(String name, byte... bytes) throws IOException {
        return Files.write(tempFolder.newFile(name).toPath(), bytes);
    }

    static MemoryImpl createMemory(PluginSettings settings) {
        ContextPool contextPool = createNiceMock(ContextPool.class);
        replay(contextPool);
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(contextPool).anyTimes();
        expect(applicationApi.getDialogs()).andReturn(createNiceMock(Dialogs.class)).anyTimes();
        replay(applicationApi);
        return new MemoryImpl(0, applicationApi, settings);
    }

    static MemoryContextImpl context(MemoryImpl memory) {
        try {
            Field field = MemoryImpl.class.getDeclaredField("context");
            field.setAccessible(true);
            return (MemoryContextImpl) field.get(memory);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    static PluginSettingsMock settings() {
        return new PluginSettingsMock().set("banksCount", 1).set("commonBoundary", 0).set("memorySize", 256);
    }
}
