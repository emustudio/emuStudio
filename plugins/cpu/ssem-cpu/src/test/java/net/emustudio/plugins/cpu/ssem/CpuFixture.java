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
package net.emustudio.plugins.cpu.ssem;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.cpu.testsuite.memory.ByteMemoryStub;
import org.easymock.Capture;

import java.util.List;
import java.util.Optional;

import static org.easymock.EasyMock.*;

/**
 * Creates an initialized CPU connected to a memory stub.
 */
final class CpuFixture {
    final ByteMemoryStub memory = new ByteMemoryStub(Numbers.Strategy.REVERSE_BITS);
    final RecordingDebugging debugging = new RecordingDebugging();
    final CpuImpl cpu;
    final CPUContext context;

    @SuppressWarnings("unchecked")
    CpuFixture() throws Exception {
        memory.setMemory(new short[CpuImpl.LINES * 4]);

        Capture<CPUContext> contextCapture = newCapture();
        ContextPool pool = createMock(ContextPool.class);
        pool.register(same(CPUContext.class), capture(contextCapture));
        expectLastCall().once();
        expect(pool.getOrThrow(MemoryContext.class)).andReturn(memory).anyTimes();
        replay(pool);

        Annotations annotations = createNiceMock(Annotations.class);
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
        context = contextCapture.getValue();
    }

    void setLines(int... words) {
        for (int line = 0; line < words.length; line++) {
            setLine(line, words[line]);
        }
    }

    void setLine(int line, int word) {
        Byte[] bytes = new Byte[4];
        Numbers.writeInt(word, bytes, Numbers.Strategy.REVERSE_BITS);
        memory.write(line * 4, bytes);
    }

    int getLine(int line) {
        return Numbers.readInt(memory.read(line * 4, 4), Numbers.Strategy.REVERSE_BITS);
    }

    static int instruction(int function, int line) {
        return (function << 13) | line;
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
