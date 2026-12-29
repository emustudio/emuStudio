/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ssem;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.ProgramLoader;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.ui.Dialogs;
import org.easymock.Capture;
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
    private final MachineControl control = createMock(MachineControl.class);
    private final Dialogs dialogs = createMock(Dialogs.class);
    private RunMode runMode = RunMode.CLI_AUTO;

    @SuppressWarnings("unchecked")
    private MemoryImpl createMemory(ContextPool pool) {
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(pool).anyTimes();
        expect(applicationApi.getRunMode()).andReturn(runMode).anyTimes();
        expect(applicationApi.getMachineControl()).andReturn(control).anyTimes();
        expect(applicationApi.getDialogs()).andReturn(dialogs).anyTimes();
        replay(applicationApi);
        return new MemoryImpl(0L, applicationApi, settings);
    }

    @Test
    public void testVersionIsFromTheBuild() {
        MemoryImpl memory = createMemory(createNiceMock(ContextPool.class));
        assertFalse(memory.getDescriptor().getVersion().contains("@"));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testMemoryContextIsRegistered() {
        Capture<MemoryContext<Byte>> context = newCapture();
        ContextPool pool = createMock(ContextPool.class);
        pool.register(same(MemoryContext.class), capture(context));
        expectLastCall().once();
        replay(pool);

        createMemory(pool);

        verify(pool);
        assertEquals(Byte.class, context.getValue().getCellType());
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
        ContextPool pool = createMock(ContextPool.class);
        pool.register(same(MemoryContext.class), capture(context));
        expect(pool.get(CompilerContext.class)).andReturn(Optional.of(compiler));
        replay(pool);

        createMemory(pool).initialize();
        verify(compiler);

        CompiledProgram<ByteCode> program = new CompiledProgram<>(
                new ByteCode(List.of(new ByteCode.Block(4, new byte[]{0x68, 0x06, 0, 0}))),
                Path.of("program.bssem"), OptionalInt.of(4));
        assertTrue(loader.getValue().canLoad(program));
        loader.getValue().load(program);
        assertArrayEquals(new Byte[]{0x68, 0x06, 0, 0}, context.getValue().read(4, 4));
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
                new ByteCode(List.of(new ByteCode.Block(0, new byte[129]))), Path.of("big.bssem"), OptionalInt.empty());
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
    public void testImageIsLoadedAtStartAndInputDataAtEachReset() throws Exception {
        Path image = Files.write(folder.getRoot().toPath().resolve("program.bssem"),
                new byte[]{0, 0, 0, 1, 1, 2, 3, 4, 5, 6, 7, 8});
        Path input = Files.write(folder.getRoot().toPath().resolve("data.bin"), new byte[]{(byte) 0xA0, 0, 0, 0});
        settings.values.put(MemoryImpl.SETTING_IMAGE, image);
        settings.values.put(MemoryImpl.SETTING_INPUT_FILE, input);
        settings.values.put(MemoryImpl.SETTING_INPUT_ADDRESS, 4L);
        control.setProgramStart(8);
        replay(control);
        Capture<MemoryContext<Byte>> context = newCapture();
        ContextPool pool = createNiceMock(ContextPool.class);
        pool.register(same(MemoryContext.class), capture(context));
        expect(pool.get(CompilerContext.class)).andReturn(Optional.empty());
        replay(pool);

        MemoryImpl memory = createMemory(pool);
        memory.initialize();
        context.getValue().write(4, new Byte[]{9, 9, 9, 9});
        memory.reset();

        assertArrayEquals(new Byte[]{1, 2, 3, 4, (byte) 0xA0, 0, 0, 0}, context.getValue().read(0, 8));
        verify(control);
    }

    @Test
    public void testWrongInputDataFailInitializationInAutomation() throws Exception {
        Path input = Files.write(folder.getRoot().toPath().resolve("data.bin"), new byte[6]);
        settings.values.put(MemoryImpl.SETTING_INPUT_FILE, input);
        assertWrongInput("it must have 32-bit words, but it has 6 bytes");

        Files.write(input, new byte[8]);
        settings.values.put(MemoryImpl.SETTING_INPUT_ADDRESS, 2L);
        assertWrongInput("address 2 is not the first byte of a line");

        settings.values.put(MemoryImpl.SETTING_INPUT_ADDRESS, 124L);
        assertWrongInput("8 bytes from address 124 do not fit in the memory");
    }

    private void assertWrongInput(String reason) throws Exception {
        Path file = (Path) settings.values.get(MemoryImpl.SETTING_INPUT_FILE);
        MemoryImpl memory = createMemory(noCompiler());
        assertEquals("Cannot load " + file + ": " + reason,
                assertThrows(PluginInitializationException.class, memory::initialize).getMessage());
    }

    @Test
    public void testWrongInputFileIsReportedAtResetInGui() throws Exception {
        runMode = RunMode.GUI;
        Path file = folder.getRoot().toPath().resolve("missing");
        settings.values.put(MemoryImpl.SETTING_INPUT_FILE, file);
        dialogs.showError(eq("Cannot load " + file + ": the file does not exist"), anyString());
        replay(dialogs);

        MemoryImpl memory = createMemory(noCompiler());
        memory.initialize();
        memory.reset();
        verify(dialogs);
    }

    @Test
    public void testWrongImageFailsInitializationOnlyInAutomation() throws Exception {
        Path image = folder.getRoot().toPath().resolve("missing.bssem");
        settings.values.put(MemoryImpl.SETTING_IMAGE, image);
        String message = "Cannot load " + image + ": the file does not exist";
        dialogs.showError(eq(message), anyString());
        replay(control, dialogs);

        assertEquals(message,
                assertThrows(PluginInitializationException.class, () -> createMemory(noCompiler()).initialize()).getMessage());

        runMode = RunMode.GUI;
        createMemory(noCompiler()).initialize();
        verify(dialogs);
    }

    private static ContextPool noCompiler() throws PluginInitializationException {
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.get(CompilerContext.class)).andReturn(Optional.empty()).anyTimes();
        replay(pool);
        return pool;
    }

    private static final class Settings implements PluginSettings {
        private final Map<String, Object> values = new HashMap<>();

        @Override
        public <T> Optional<T> get(String name, Class<T> type) {
            return Optional.ofNullable(values.get(name)).map(type::cast);
        }

        @Override
        public <T> Optional<List<T>> getList(String name, Class<T> itemType) {
            throw new UnsupportedOperationException();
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
