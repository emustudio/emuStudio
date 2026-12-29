/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.ssem;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.MachineControl;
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

import java.nio.file.Path;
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

    CpuFixture() throws Exception {
        this(RunMode.GUI, null, null);
    }

    @SuppressWarnings("unchecked")
    CpuFixture(RunMode runMode, MachineControl machineControl, Path outputFile) throws Exception {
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
        expect(applicationApi.getRunMode()).andReturn(runMode).anyTimes();
        expect(applicationApi.getMachineControl()).andReturn(machineControl).anyTimes();
        replay(applicationApi);

        cpu = new CpuImpl(0L, applicationApi, new OutputFileSetting(outputFile));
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

    private static final class OutputFileSetting implements PluginSettings {
        private final Path outputFile;

        private OutputFileSetting(Path outputFile) {
            this.outputFile = outputFile;
        }

        @Override
        public <T> Optional<T> get(String name, Class<T> type) {
            return name.equals(CpuImpl.OUTPUT_FILE) ? Optional.ofNullable(type.cast(outputFile)) : Optional.empty();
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
