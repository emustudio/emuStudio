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
package net.emustudio.plugins.cpu.brainduck;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.memory.bytemem.MemoryContextImpl;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import org.easymock.Capture;

import java.util.List;
import java.util.Optional;

import static org.easymock.EasyMock.*;

/**
 * Creates an initialized CPU connected to the byte memory and to a terminal stub.
 */
final class CpuFixture {
    private static final String INSTRUCTIONS = "><+-.,[]";

    final MemoryContextImpl memory = new MemoryContextImpl(1, 0);
    final FakeAnnotations annotations = new FakeAnnotations();
    final RecordingDebugging debugging = new RecordingDebugging();
    final TerminalStub terminal = new TerminalStub();
    final CpuImpl cpu;
    final CPUContext context;

    CpuFixture() throws Exception {
        this(true);
    }

    @SuppressWarnings("unchecked")
    CpuFixture(boolean withTerminal) throws Exception {
        Capture<CPUContext> contextCapture = newCapture();
        ContextPool pool = createMock(ContextPool.class);
        pool.register(same(CPUContext.class), capture(contextCapture));
        expectLastCall().once();
        expect(pool.getOrThrow(ByteMemoryContext.class)).andReturn(memory).anyTimes();
        Optional<DeviceContext> device = withTerminal ? Optional.of(terminal) : Optional.empty();
        expect(pool.get(DeviceContext.class)).andReturn(device).anyTimes();
        replay(pool);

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

    /**
     * Writes a program to the memory at address 0, and resets the CPU.
     *
     * @param source brainfuck source; other characters are ignored
     * @return address of the halt instruction after the program
     */
    int load(String source) {
        byte[] code = program(source);
        Byte[] cells = new Byte[code.length + 1];
        for (int i = 0; i < code.length; i++) {
            cells[i] = code[i];
        }
        cells[code.length] = CpuImpl.HALT;
        memory.write(0, cells);
        cpu.reset(0);
        return code.length;
    }

    void setData(int address, int... values) {
        for (int i = 0; i < values.length; i++) {
            memory.write(address + i, (byte) values[i]);
        }
    }

    int data(int address) {
        return memory.read(address) & 0xFF;
    }

    static byte[] program(String source) {
        byte[] code = new byte[source.length()];
        int length = 0;
        for (char c : source.toCharArray()) {
            int instruction = INSTRUCTIONS.indexOf(c);
            if (instruction >= 0) {
                code[length++] = (byte) (instruction + 1);
            }
        }
        byte[] result = new byte[length];
        System.arraycopy(code, 0, result, 0, length);
        return result;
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
