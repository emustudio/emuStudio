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
package net.emustudio.plugins.memory.ssem;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.ProgramLoader;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.easymock.Capture;
import org.junit.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class MemoryImplTest {

    @SuppressWarnings("unchecked")
    private MemoryImpl createMemory(ContextPool pool) {
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(pool).anyTimes();
        replay(applicationApi);
        return new MemoryImpl(0L, applicationApi, createNiceMock(PluginSettings.class));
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
}
