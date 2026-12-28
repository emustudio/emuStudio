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
package net.emustudio.plugins.cpu.rasp;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.StepObserver;
import net.emustudio.plugins.device.abstracttape.AbstractTapeContextImpl;
import net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext;
import net.emustudio.plugins.device.abstracttape.api.TapeSymbol;
import net.emustudio.plugins.memory.rasp.MemoryContextImpl;
import net.emustudio.plugins.memory.rasp.api.RaspLabel;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;
import net.emustudio.plugins.memory.rasp.api.RaspProgram;
import org.easymock.Capture;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.easymock.EasyMock.*;

/**
 * Creates an initialized CPU connected to a real memory and two real tapes.
 */
final class CpuFixture {
    final MemoryContextImpl memory = new MemoryContextImpl();
    final AbstractTapeContextImpl input = new AbstractTapeContextImpl("first");
    final AbstractTapeContextImpl output = new AbstractTapeContextImpl("second");
    final RecordingDebugging debugging = new RecordingDebugging();
    final CpuImpl cpu;
    final CPUContext context;

    CpuFixture() throws Exception {
        Capture<CPUContext> contextCapture = newCapture();
        ContextPool pool = createMock(ContextPool.class);
        pool.register(same(CPUContext.class), capture(contextCapture));
        expectLastCall().once();
        expect(pool.getOrThrow(RaspMemoryContext.class)).andReturn(memory).once();
        expect(pool.getOrThrow(AbstractTapeContext.class, "input")).andReturn(input).once();
        expect(pool.getOrThrow(AbstractTapeContext.class, "output")).andReturn(output).once();
        replay(pool);

        cpu = new CpuImpl(0L, applicationApi(pool, debugging), new NoSettings());
        cpu.initialize();
        verify(pool);
        context = contextCapture.getValue();
    }

    static ApplicationApi applicationApi(ContextPool pool, Debugging debugging) {
        Annotations annotations = createNiceMock(Annotations.class);
        replay(annotations);

        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(pool).anyTimes();
        expect(applicationApi.getAnnotations()).andReturn(annotations).anyTimes();
        expect(applicationApi.getDebugging()).andReturn(debugging).anyTimes();
        expect(applicationApi.getRunMode()).andReturn(RunMode.GUI).anyTimes();
        replay(applicationApi);
        return applicationApi;
    }

    /**
     * Loads cells from the given address on, and resets the CPU to that address.
     */
    void load(List<Integer> inputs, List<RaspLabel> labels, int start, int... cells) {
        Map<Integer, Integer> map = new HashMap<>();
        for (int i = 0; i < cells.length; i++) {
            map.put(start + i, cells[i]);
        }
        memory.load(new RaspProgram(map, labels, inputs, start));
        cpu.reset(start);
    }

    void load(int start, int... cells) {
        load(List.of(), List.of(), start, cells);
    }

    TapeSymbol outputAt(int position) {
        return output.getSymbolAt(position).orElse(TapeSymbol.EMPTY);
    }

    int ip() {
        return context.getInstructionLocation();
    }

    /**
     * Remembers reported transfers as "input source[address]=value" or "output source[address]=value".
     */
    static final class Transfers implements StepObserver {
        final List<String> transfers = new ArrayList<>();

        @Override
        public void beforeStep(int address) {
        }

        @Override
        public void input(String source, int address, Object value) {
            transfers.add("input " + source + "[" + address + "]=" + value);
        }

        @Override
        public void output(String source, int address, Object value) {
            transfers.add("output " + source + "[" + address + "]=" + value);
        }

        @Override
        public void interrupt(String description) {
        }

        @Override
        public void afterStep(int nextAddress, long cycles, CPU.RunState state) {
        }
    }

    static final class NoSettings implements PluginSettings {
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
