/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;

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
import net.emustudio.plugins.cpu.intel8080.api.FrontPanelBus;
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
    final Context8080 context;
    final FrontPanelBus frontPanel;

    CpuFixture() throws Exception {
        this(new RecordingDebugging());
    }

    @SuppressWarnings("unchecked")
    CpuFixture(RecordingDebugging debugging) throws Exception {
        this.debugging = debugging;
        Capture<CPUContext> cpuContext = newCapture();
        Capture<Context8080> context8080 = newCapture();
        ContextPool pool = createMock(ContextPool.class);
        pool.register(same(CPUContext.class), capture(cpuContext));
        expectLastCall().once();
        pool.register(same(Context8080.class), capture(context8080));
        expectLastCall().once();
        Capture<FrontPanelBus> frontPanelBus = newCapture();
        pool.register(same(FrontPanelBus.class), capture(frontPanelBus));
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
        context = context8080.getValue();
        frontPanel = frontPanelBus.getValue();
        if (cpuContext.getValue() != context) {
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
