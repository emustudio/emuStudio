/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8086.api.Context8086;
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
    final TestMemory memory;
    final RecordingDebugging debugging;
    final Set<Integer> breakpoints = ConcurrentHashMap.newKeySet();
    final CpuImpl cpu;
    final Context8086 context;

    CpuFixture(TestMemory memory, String model) throws Exception {
        this(memory, model, null);
    }

    @SuppressWarnings("unchecked")
    CpuFixture(TestMemory memory, String model, Context8086.Bus bus) throws Exception {
        this.memory = memory;
        this.debugging = new RecordingDebugging();
        Capture<CPUContext> cpuContext = newCapture();
        Capture<Context8086> context8086 = newCapture();
        ContextPool pool = createMock(ContextPool.class);
        pool.register(same(CPUContext.class), capture(cpuContext));
        expectLastCall().once();
        pool.register(same(Context8086.class), capture(context8086));
        expectLastCall().once();
        expect(pool.getOrThrow(MemoryContext.class)).andReturn(memory).anyTimes();
        expect(pool.get(Context8086.Bus.class)).andReturn(Optional.ofNullable(bus)).anyTimes();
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

        cpu = new CpuImpl(0L, applicationApi, new ModelSettings(model));
        cpu.initialize();
        verify(pool);
        context = context8086.getValue();
        if (cpuContext.getValue() != context) {
            throw new IllegalStateException("The CPU registered two different contexts");
        }
    }

    private static final class ModelSettings implements PluginSettings {
        private final String model;

        private ModelSettings(String model) {
            this.model = model;
        }

        @Override
        public <T> Optional<T> get(String name, Class<T> type) {
            return name.equals(CpuImpl.SETTING_MODEL) ? Optional.of(type.cast(model)) : Optional.empty();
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
