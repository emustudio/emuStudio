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
package net.emustudio.plugins.cpu.zilogZ80;

import net.emustudio.cpu.testsuite.memory.ByteMemoryStub;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import org.easymock.Capture;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.easymock.EasyMock.*;

/**
 * Creates an initialized CPU connected to a memory stub.
 */
final class CpuFixture {
    final ByteMemoryStub memory = new ByteMemoryStub(Numbers.Strategy.LITTLE_ENDIAN);
    final RecordingDebugging debugging;
    final Set<Integer> breakpoints = ConcurrentHashMap.newKeySet();
    final CpuImpl cpu;
    final ContextZ80 context;

    CpuFixture() throws Exception {
        this(new RecordingDebugging());
    }

    @SuppressWarnings("unchecked")
    CpuFixture(RecordingDebugging debugging) throws Exception {
        this.debugging = debugging;
        Capture<CPUContext> cpuContext = newCapture();
        Capture<Context8080> context8080 = newCapture();
        Capture<ContextZ80> contextZ80 = newCapture();
        ContextPool pool = createMock(ContextPool.class);
        pool.register(same(CPUContext.class), capture(cpuContext));
        expectLastCall().once();
        pool.register(same(Context8080.class), capture(context8080));
        expectLastCall().once();
        pool.register(same(ContextZ80.class), capture(contextZ80));
        expectLastCall().once();
        expect(pool.getOrThrow(MemoryContext.class)).andReturn(memory).anyTimes();
        replay(pool);

        Annotations annotations = createNiceMock(Annotations.class);
        expect(annotations.contains(anyInt(), same(Annotations.Kind.BREAKPOINT)))
                .andAnswer(() -> breakpoints.contains((Integer) getCurrentArgument(0))).anyTimes();
        replay(annotations);

        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(pool).anyTimes();
        expect(applicationApi.getAnnotations()).andReturn(annotations).anyTimes();
        expect(applicationApi.getDebugging()).andReturn(debugging).anyTimes();
        expect(applicationApi.getRunMode()).andReturn(RunMode.GUI).anyTimes();
        replay(applicationApi);

        cpu = new CpuImpl(0L, applicationApi, new NoSettings());
        cpu.initialize();
        verify(pool);
        context = contextZ80.getValue();
        if (cpuContext.getValue() != context || context8080.getValue() != context) {
            throw new IllegalStateException("The CPU registered two different contexts");
        }
    }

    void setProgram(int address, int... bytes) {
        if (memory.getSize() < 0x10000) {
            memory.setMemory(new byte[0x10000]);
        }
        for (int i = 0; i < bytes.length; i++) {
            memory.write(address + i, (byte) bytes[i]);
        }
    }

    int readWord(int address) {
        return (memory.read(address) & 0xFF) | (memory.read(address + 1) & 0xFF) << 8;
    }

    private static final class NoSettings implements PluginSettings {
        @Override
        public <T> Optional<T> get(String name, Class<T> type) {
            return Optional.empty();
        }

        @Override
        public <T> Optional<List<T>> getList(String name, Class<T> itemType) {
            return Optional.empty();
        }

        @Override
        public void set(String name, Object value) {
        }

        @Override
        public void remove(String name) {
        }
    }
}
