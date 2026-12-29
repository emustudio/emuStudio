/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.ProgramLoader;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.plugins.memory.bytemem.api.AddressRange;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import org.easymock.Capture;
import org.easymock.CaptureType;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class MemoryImplTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private final Settings settings = new Settings();
    private final Dialogs dialogs = createMock(Dialogs.class);
    private RunMode runMode = RunMode.CLI_AUTO;

    private MemoryImpl createMemory(ContextPool pool) {
        return createMemory(pool, createNiceMock(Debugging.class));
    }

    private MemoryImpl createMemory(ContextPool pool, Debugging debugging) {
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(pool).anyTimes();
        expect(applicationApi.getDebugging()).andReturn(debugging).anyTimes();
        expect(applicationApi.getRunMode()).andReturn(runMode).anyTimes();
        expect(applicationApi.getDialogs()).andReturn(dialogs).anyTimes();
        replay(applicationApi, debugging);
        return new MemoryImpl(0L, applicationApi, settings);
    }

    @SuppressWarnings("unchecked")
    private ByteMemoryContext createContext() throws PluginInitializationException {
        Capture<ByteMemoryContext> context = newCapture();
        ContextPool pool = createNiceMock(ContextPool.class);
        pool.register(same(ByteMemoryContext.class), capture(context));
        expect(pool.get(CompilerContext.class)).andReturn(Optional.empty()).anyTimes();
        replay(pool);
        createMemory(pool).initialize();
        return context.getValue();
    }

    @Test
    public void testVersionIsFromTheBuild() {
        MemoryImpl memory = createMemory(createNiceMock(ContextPool.class));
        assertFalse(memory.getDescriptor().getVersion().contains("@"));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testMemoryContextsAreRegistered() {
        Capture<MemoryContext<Byte>> memoryContext = newCapture();
        Capture<ByteMemoryContext> byteContext = newCapture();
        ContextPool pool = createMock(ContextPool.class);
        pool.register(same(MemoryContext.class), capture(memoryContext));
        expectLastCall().once();
        pool.register(same(ByteMemoryContext.class), capture(byteContext));
        expectLastCall().once();
        replay(pool);

        createMemory(pool);

        verify(pool);
        assertEquals(Byte.class, memoryContext.getValue().getCellType());
        assertSame(memoryContext.getValue(), byteContext.getValue());
    }

    @Test
    public void testBanksAreFromSettings() throws Exception {
        settings.values.put(MemoryImpl.SETTING_BANKS, 4L);
        settings.values.put(MemoryImpl.SETTING_COMMON_BOUNDARY, 0xC000L);

        ByteMemoryContext context = createContext();

        assertEquals(4, context.getBanksCount());
        assertEquals(0xC000, context.getCommonBoundary());
    }

    @Test
    public void testSizeIsFromSettings() throws Exception {
        assertEquals(0x10000, createContext().getSize());

        settings.values.put(MemoryImpl.SETTING_SIZE, "48K");
        assertEquals(0xC000, createContext().getSize());
    }

    @Test
    public void testSizeIsNumberWithOptionalUnit() {
        assertEquals(1024 * 1024, MemoryImpl.parseSize("1M"));
        assertEquals(16 * 1024 * 1024, MemoryImpl.parseSize("16 m"));
        assertEquals(48 * 1024, MemoryImpl.parseSize(" 48k "));
        assertEquals(32 * 1024, MemoryImpl.parseSize("0x20K"));
        assertEquals(1, MemoryImpl.parseSize("1"));
        assertEquals(0x4000, MemoryImpl.parseSize("4000h"));
        assertEquals(5, MemoryImpl.parseSize("101b"));
        assertEquals(1000, MemoryImpl.parseSize("1000d"));
    }

    @Test
    public void testWrongSizeIsRejected() {
        for (String size : new String[]{"", "K", "0", "-1", "17M", "0x1000001", "64KB", "1.5M", "0x7FFFFFFFFFFFFFFFK"}) {
            IllegalArgumentException e = assertThrows(size, IllegalArgumentException.class,
                    () -> MemoryImpl.parseSize(size));
            assertTrue(e.getMessage(), e.getMessage().endsWith("but it is '" + size + "'"));
        }
    }

    @Test
    public void testRomRangesAreFromSettings() throws Exception {
        settings.values.put(MemoryImpl.SETTING_ROM_STARTS, List.of(0xF800L, 0x0000L));
        settings.values.put(MemoryImpl.SETTING_ROM_ENDS, List.of(0xFFFFL, 0x00FFL));

        ByteMemoryContext context = createContext();
        context.write(0xF900, (byte) 1);

        assertEquals(List.of(new AddressRange(0, 0xFF), new AddressRange(0xF800, 0xFFFF)),
                context.getReadOnlyRanges());
        assertEquals(0, (byte) context.read(0xF900));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testSavedRomRangesAreUsedByNextComputer() throws Exception {
        Capture<ByteMemoryContext> context = newCapture();
        ContextPool pool = createNiceMock(ContextPool.class);
        pool.register(same(ByteMemoryContext.class), capture(context));
        replay(pool);
        MemoryImpl memory = createMemory(pool);
        List<AddressRange> ranges = List.of(new AddressRange(0, 0xFF), new AddressRange(0xF800, 0xFFFF));
        ranges.forEach(range -> ((MemoryContextImpl) context.getValue()).setReadOnly(range, true));

        assertEquals(List.of(), createContext().getReadOnlyRanges());
        memory.saveRomRanges();
        assertEquals(ranges, createContext().getReadOnlyRanges());
    }

    @Test
    public void testRomRangesWithDifferentCountsAreRejected() {
        settings.values.put(MemoryImpl.SETTING_ROM_STARTS, List.of(0xF800L, 0L));
        settings.values.put(MemoryImpl.SETTING_ROM_ENDS, List.of(0xFFFFL));

        assertThrows(IllegalArgumentException.class, () -> createMemory(createNiceMock(ContextPool.class)));
    }

    @Test
    public void testRomRangeOutOfMemoryIsRejected() {
        settings.values.put(MemoryImpl.SETTING_ROM_STARTS, List.of(0xF800L));
        settings.values.put(MemoryImpl.SETTING_ROM_ENDS, List.of(0x10000L));

        assertThrows(IllegalArgumentException.class, () -> createMemory(createNiceMock(ContextPool.class)));
    }

    @Test
    public void testImagesAreLoadedAtStart() throws Exception {
        Path boot = folder.getRoot().toPath().resolve("boot.bin");
        Files.write(boot, new byte[]{1, 2});
        Path rom = folder.getRoot().toPath().resolve("rom.bin");
        Files.write(rom, new byte[]{3, 4});
        Path basic = folder.getRoot().toPath().resolve("basic.bin");
        Files.write(basic, new byte[]{5});
        settings.values.put(MemoryImpl.SETTING_BANKS, 2L);
        settings.values.put(MemoryImpl.SETTING_COMMON_BOUNDARY, 0x8000L);
        settings.values.put(MemoryImpl.SETTING_ROM_STARTS, List.of(0xFF00L));
        settings.values.put(MemoryImpl.SETTING_ROM_ENDS, List.of(0xFFFFL));
        settings.values.put(MemoryImpl.SETTING_IMAGES, List.of(boot, rom, basic));
        settings.values.put(MemoryImpl.SETTING_IMAGE_ADDRESSES, List.of(0x100L, 0xFF00L));
        settings.values.put(MemoryImpl.SETTING_IMAGE_BANKS, List.of(1L));

        ByteMemoryContext context = createContext();

        assertEquals(1, context.peekBank(1, 0x100));
        assertEquals(2, context.peekBank(1, 0x101));
        assertEquals(0, context.peekBank(0, 0x100));
        assertEquals(3, context.peekBank(0, 0xFF00));
        assertEquals(4, context.peekBank(1, 0xFF01));
        assertEquals(5, context.peekBank(0, 0));
        assertEquals(0, context.getSelectedBank());
    }

    @Test
    public void testMissingImageFailsInitializationInAutomation() {
        settings.values.put(MemoryImpl.SETTING_IMAGES, List.of(folder.getRoot().toPath().resolve("missing.bin")));

        PluginInitializationException e = assertThrows(PluginInitializationException.class, this::createContext);
        assertTrue(e.getMessage(), e.getMessage().contains("missing.bin"));
    }

    @Test
    public void testMissingImageIsSkipped() throws Exception {
        runMode = RunMode.GUI;
        Path rom = Files.write(folder.getRoot().toPath().resolve("rom.bin"), new byte[]{3});
        settings.values.put(MemoryImpl.SETTING_IMAGES,
                List.of(folder.getRoot().toPath().resolve("missing.bin"), rom));
        settings.values.put(MemoryImpl.SETTING_IMAGE_ADDRESSES, List.of(0L, 0x100L));
        dialogs.showError(contains("missing.bin"), anyString());
        replay(dialogs);

        ByteMemoryContext context = createContext();

        assertEquals(3, context.peekBank(0, 0x100));
        verify(dialogs);
    }

    @Test
    public void testMoreImageAddressesThanImagesFailInitialization() {
        settings.values.put(MemoryImpl.SETTING_IMAGE_ADDRESSES, List.of(0L));

        assertThrows(PluginInitializationException.class, this::createContext);
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testLoaderOfCompiledProgramsIsRegisteredAndLoads() throws Exception {
        Capture<MemoryContext<Byte>> context = newCapture();
        Capture<ProgramLoader<ByteCode>> loader = newCapture();
        CompilerContext<ByteCode> compiler = createMock(CompilerContext.class);
        compiler.addProgramLoader(eq("memory"), capture(loader));
        expectLastCall().once();
        replay(compiler);
        ContextPool pool = createNiceMock(ContextPool.class);
        pool.register(same(MemoryContext.class), capture(context));
        expect(pool.get(CompilerContext.class)).andReturn(Optional.of(compiler));
        replay(pool);

        createMemory(pool).initialize();
        verify(compiler);

        CompiledProgram<ByteCode> program = new CompiledProgram<>(
                new ByteCode(List.of(new ByteCode.Block(0x100, new byte[]{0x3E, 0x05, 0x76}))),
                Path.of("program.asm"), OptionalInt.of(0x100));
        assertTrue(loader.getValue().canLoad(program));
        loader.getValue().load(program);
        assertArrayEquals(new Byte[]{0x3E, 0x05, 0x76}, context.getValue().read(0x100, 3));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testLoaderRejectsProgramOutOfMemory() throws Exception {
        Capture<ProgramLoader<ByteCode>> loader = newCapture();
        CompilerContext<ByteCode> compiler = createNiceMock(CompilerContext.class);
        compiler.addProgramLoader(eq("memory"), capture(loader));
        replay(compiler);
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.get(CompilerContext.class)).andReturn(Optional.of(compiler));
        replay(pool);

        createMemory(pool).initialize();

        CompiledProgram<ByteCode> program = new CompiledProgram<>(
                new ByteCode(List.of(new ByteCode.Block(0xFFFF, new byte[2]))), Path.of("big.asm"), OptionalInt.empty());
        assertFalse(loader.getValue().canLoad(program));
    }

    @Test
    public void testInitializeWithoutCompilerWorks() throws Exception {
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.get(CompilerContext.class)).andReturn(Optional.empty());
        replay(pool);

        createMemory(pool).initialize();
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testSelectedBankAndCellsAreSymbols() throws Exception {
        settings.values.put(MemoryImpl.SETTING_BANKS, 3L);
        settings.values.put(MemoryImpl.SETTING_COMMON_BOUNDARY, 0x4000L);
        Capture<ByteMemoryContext> context = newCapture();
        ContextPool pool = createNiceMock(ContextPool.class);
        pool.register(same(ByteMemoryContext.class), capture(context));
        expect(pool.get(CompilerContext.class)).andReturn(Optional.empty());
        replay(pool);
        Capture<Symbol<?>> symbols = newCapture(CaptureType.ALL);
        Debugging debugging = createNiceMock(Debugging.class);
        debugging.register(capture(symbols));
        expectLastCall().anyTimes();

        createMemory(pool, debugging).initialize();
        context.getValue().selectBank(2);
        context.getValue().write(0x10, (byte) 0xAB);

        Map<String, Symbol<?>> byName = new HashMap<>();
        for (Symbol<?> symbol : symbols.getValues()) {
            byName.put(symbol.getName(), symbol);
        }
        assertEquals(2, byName.get("bank").getNumber());
        assertEquals(0xAB, byName.get("mem").getNumber(new Symbol.Arguments() {
            @Override
            public long number(int index) {
                return 0x10;
            }

            @Override
            public String text(int index) {
                throw new IndexOutOfBoundsException();
            }
        }));
    }

    private static final class Settings implements PluginSettings {
        private final Map<String, Object> values = new HashMap<>();

        @Override
        public <T> Optional<T> get(String name, Class<T> type) {
            return Optional.ofNullable(values.get(name)).map(type::cast);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> Optional<List<T>> getList(String name, Class<T> itemType) {
            return Optional.ofNullable((List<T>) values.get(name));
        }

        @Override
        public void set(String name, Object value) {
            values.put(name, value);
        }

        @Override
        public void remove(String name) {
            values.remove(name);
        }
    }
}
