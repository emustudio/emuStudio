/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem;

import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;
import net.emustudio.emulib.plugin.compiler.AbstractCompilerContext;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import static org.easymock.EasyMock.createNiceMock;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.replay;
import static org.junit.Assert.*;

public class MemoryImplTest {
    private static final long PROGRAM_MEMORY_ID = 17L;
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
    public void loadsAnEarlierBuildExplicitlyIntoNativeMemory() throws Exception {
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.get(PROGRAM_MEMORY_ID, MemoryContext.class))
                .andThrow(new ContextNotFoundException("No connected memory view"));
        CompilerBuilds compiler = new CompilerBuilds();
        MemoryImpl memory = connectProgramCompiler(pool, compiler);
        CompiledProgram<ByteCode> first = programAt(4, (byte) 42);
        CompiledProgram<ByteCode> next = programAt(4, (byte) 10);
        List<Boolean> loadAvailability = new ArrayList<>();
        compiler.output.addPublicationListener((program, loadable) -> loadAvailability.add(loadable));

        try {
            memory.initialize();
            compiler.publish(first);
            compiler.publish(next);

            assertEquals(List.of(true, true), loadAvailability);
            assertEquals(Byte.valueOf((byte) 0), context(memory).read(4));

            compiler.loadProgram(first);

            assertEquals(Byte.valueOf((byte) 42), context(memory).read(4));
        } finally {
            memory.destroy();
        }

        CompiledProgram<ByteCode> afterDestroy = programAt(4, (byte) 8);
        compiler.publish(afterDestroy);

        assertEquals(List.of(true, true, false), loadAvailability);
    }

    @Test
    public void loadsThroughConnectedByteMemoryView() throws Exception {
        MemoryContextImpl addressView = new MemoryContextImpl();
        addressView.init(16, 1, 0);
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.get(PROGRAM_MEMORY_ID, MemoryContext.class)).andReturn(addressView);
        CompilerBuilds compiler = new CompilerBuilds();
        MemoryImpl memory = connectProgramCompiler(pool, compiler);
        CompiledProgram<ByteCode> program = programAt(4, (byte) 42);

        try {
            memory.initialize();
            compiler.publish(program);
            compiler.loadProgram(program);

            assertEquals(Byte.valueOf((byte) 42), addressView.read(4));
            assertEquals(Byte.valueOf((byte) 0), context(memory).read(4));
        } finally {
            memory.destroy();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void connectedNonByteMemoryCannotLoadCompiledBytes() throws Exception {
        MemoryContext<Integer> addressView = createNiceMock(MemoryContext.class);
        expect(addressView.getCellTypeClass()).andReturn(Integer.class);
        replay(addressView);
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.get(PROGRAM_MEMORY_ID, MemoryContext.class)).andReturn(addressView);
        CompilerBuilds compiler = new CompilerBuilds();
        MemoryImpl memory = connectProgramCompiler(pool, compiler);
        CompiledProgram<ByteCode> program = programAt(4, (byte) 42);
        List<Boolean> loadAvailability = new ArrayList<>();
        compiler.output.addPublicationListener((published, loadable) -> loadAvailability.add(loadable));

        try {
            memory.initialize();
            compiler.publish(program);

            assertEquals(List.of(false), loadAvailability);
            assertEquals(Byte.valueOf((byte) 0), context(memory).read(4));
        } finally {
            memory.destroy();
        }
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
    public void tapeFileClipsCodeAtTheEndOfMemoryAndKeepsEarlierWrites() throws Exception {
        byte[] validBlock = {
                0x13, 0, 0, 3, 0x51, 0x41, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20,
                1, 0, (byte) 0xFE, (byte) 0xFF, 0, 0, 0x13,
                3, 0, (byte) 0xFF, 0x5A, (byte) 0xA5
        };
        byte[] overflowingBlock = {
                0x13, 0, 0, 3, 0x51, 0x41, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20, 0x20,
                2, 0, (byte) 0xFF, (byte) 0xFF, 0, 0, 0x11,
                4, 0, (byte) 0xFF, (byte) 0xAA, (byte) 0xBB, (byte) 0xEE
        };
        byte[] tape = new byte[validBlock.length + overflowingBlock.length];
        System.arraycopy(validBlock, 0, tape, 0, validBlock.length);
        System.arraycopy(overflowingBlock, 0, tape, validBlock.length, overflowingBlock.length);
        Path image = image("overflow.tap", tape);
        MemoryImpl mem = createMemory(settings()
                .set("size", "64K").set("banksCount", 2).set("commonBoundary", 65536).mock());
        try {
            mem.initialize();
            MemoryContextImpl context = context(mem);

            mem.loadImage(image, 0, 1);

            assertEquals(1, context.getSelectedBank());
            assertEquals(Byte.valueOf((byte) 0), context.readBank(0xFFFE, 0));
            assertEquals(Byte.valueOf((byte) 0), context.readBank(0xFFFF, 0));
            assertEquals(Byte.valueOf((byte) 0x5A), context.read(0xFFFE));
            assertEquals(Byte.valueOf((byte) 0xAA), context.read(0xFFFF));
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

    private static MemoryImpl createMemory(PluginSettings settings) {
        ContextPool pool = createNiceMock(ContextPool.class);
        try {
            expect(pool.getCompiler(0L, ByteCode.class))
                    .andThrow(new ContextNotFoundException("No compiler is configured")).anyTimes();
        } catch (ContextNotFoundException failure) {
            throw new AssertionError(failure);
        }
        replay(pool);
        return createMemory(0L, settings, pool);
    }

    private static MemoryImpl connectProgramCompiler(ContextPool pool, CompilerBuilds compiler)
            throws ContextNotFoundException {
        expect(pool.getCompiler(PROGRAM_MEMORY_ID, ByteCode.class)).andReturn(compiler.output);
        replay(pool);
        return createMemory(PROGRAM_MEMORY_ID, settings().mock(), pool);
    }

    private static MemoryImpl createMemory(long pluginId, PluginSettings settings, ContextPool pool) {
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(pool).anyTimes();
        expect(applicationApi.getDialogs()).andReturn(createNiceMock(Dialogs.class)).anyTimes();
        replay(applicationApi);
        return new MemoryImpl(pluginId, applicationApi, settings);
    }

    private static CompiledProgram<ByteCode> programAt(int address, byte value) {
        return new CompiledProgram<>(new ByteCode(address, new byte[]{value}), OptionalInt.empty(),
                List.of(), Map.of(), SourceCodePosition.ColumnUnit.UNKNOWN, List.of());
    }

    private static final class CompilerBuilds extends AbstractCompiler {
        private final AbstractCompilerContext<ByteCode> output = new AbstractCompilerContext<>(ByteCode.class) {
            @Override
            public String getName() {
                return "Test compiler";
            }
        };

        private CompilerBuilds() {
            super(1L, ApplicationApi.UNAVAILABLE, PluginSettings.UNAVAILABLE);
        }

        void publish(CompiledProgram<ByteCode> program) {
            publishProgram(output, program);
        }

        @Override protected void compile(Path inputPath, Path outputPath) {}
        @Override public LexicalAnalyzer createLexer() { return null; }
        @Override public List<FileType> getSourceFileTypes() { return List.of(); }
        @Override public List<FileType> getOutputFileTypes() { return List.of(); }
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
