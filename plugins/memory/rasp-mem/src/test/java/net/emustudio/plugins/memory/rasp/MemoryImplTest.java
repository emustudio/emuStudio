/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.rasp;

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
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;
import net.emustudio.plugins.memory.rasp.api.RaspProgram;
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

    @Test
    public void testRaspMemoryContextIsRegistered() {
        Capture<RaspMemoryContext> context = newCapture();
        ContextPool pool = createMock(ContextPool.class);
        pool.register(same(RaspMemoryContext.class), capture(context));
        expectLastCall().once();
        replay(pool);

        createMemory(pool);

        verify(pool);
        assertEquals(Integer.class, context.getValue().getCellType());
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testLoaderOfCompiledProgramsIsRegisteredAndLoads() throws Exception {
        Capture<ProgramLoader<RaspProgram>> loader = newCapture();
        CompilerContext<RaspProgram> compiler = createMock(CompilerContext.class);
        compiler.addProgramLoader(eq("memory"), capture(loader));
        expectLastCall().once();
        replay(compiler);
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.get(CompilerContext.class)).andReturn(Optional.of(compiler));
        replay(pool);
        MemoryImpl memory = createMemory(pool);

        memory.initialize();
        verify(compiler);

        RaspProgram rasp = new RaspProgram(Map.of(5, 18), List.of(), List.of(3), 5);
        CompiledProgram<RaspProgram> program = new CompiledProgram<>(rasp, Path.of("program.brasp"), OptionalInt.of(5));
        assertTrue(loader.getValue().canLoad(program));
        loader.getValue().load(program);
        assertEquals(18, (int) memory.getContext().read(5));
        assertEquals(5, memory.getContext().getEntryPoint());
        assertEquals(List.of(3), memory.getContext().getInputs());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Test
    public void testLoaderRejectsByteCode() throws Exception {
        Capture<ProgramLoader> loader = newCapture();
        CompilerContext compiler = createNiceMock(CompilerContext.class);
        compiler.addProgramLoader(eq("memory"), capture(loader));
        replay(compiler);
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.get(CompilerContext.class)).andReturn(Optional.of(compiler));
        replay(pool);

        createMemory(pool).initialize();

        CompiledProgram<ByteCode> program = new CompiledProgram<>(new ByteCode(List.of()), Path.of("x.bin"),
                OptionalInt.empty());
        assertFalse(loader.getValue().canLoad(program));
    }

    @Test
    public void testInitializeWithoutCompilerWorks() throws Exception {
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.get(CompilerContext.class)).andReturn(Optional.empty());
        replay(pool);

        createMemory(pool).initialize();
    }

    @Test
    public void testImageIsLoadedAtStartAndInputDataAtEachReset() throws Exception {
        Path image = folder.getRoot().toPath().resolve("program.brasp");
        new RaspProgram(Map.of(5, 18, 6, 1), List.of(), List.of(3), 5).save(image);
        Path input = Files.write(folder.getRoot().toPath().resolve("data.txt"), List.of("-7", " 0x10 "));
        settings.values.put(MemoryImpl.SETTING_IMAGE, image);
        settings.values.put(MemoryImpl.SETTING_INPUT_FILE, input);
        settings.values.put(MemoryImpl.SETTING_INPUT_ADDRESS, 6L);
        control.setProgramStart(5);
        replay(control);

        MemoryImpl memory = createMemory(noCompiler());
        memory.initialize();
        memory.getContext().load(new RaspProgram(Map.of(5, 18, 6, 2, 8, 3), List.of(), List.of(), 5));
        memory.reset();

        assertArrayEquals(new Integer[]{18, -7, 16, 3}, memory.getContext().read(5, 4));
        verify(control);
    }

    @Test
    public void testWrongInputDataFailInitializationInAutomation() throws Exception {
        Path input = Files.write(folder.getRoot().toPath().resolve("data.txt"), List.of("1", "x"));
        settings.values.put(MemoryImpl.SETTING_INPUT_FILE, input);
        assertWrongInput("line 2 is not a 32-bit number");

        settings.values.put(MemoryImpl.SETTING_INPUT_ADDRESS, 65535L);
        assertWrongInput("2 numbers from address 65535 do not fit in the memory");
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
        Path image = folder.getRoot().toPath().resolve("missing.brasp");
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
