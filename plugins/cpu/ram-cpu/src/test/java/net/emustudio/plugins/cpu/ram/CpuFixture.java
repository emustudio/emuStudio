/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.ram;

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
import net.emustudio.plugins.memory.ram.MemoryContextImpl;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamLabel;
import net.emustudio.plugins.memory.ram.api.RamMemoryContext;
import net.emustudio.plugins.memory.ram.api.RamProgram;
import net.emustudio.plugins.memory.ram.api.RamValue;
import org.easymock.Capture;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.easymock.EasyMock.*;

/**
 * Creates an initialized CPU connected to a real memory and three real tapes.
 */
final class CpuFixture {
    final MemoryContextImpl memory = new MemoryContextImpl();
    final AbstractTapeContextImpl storage = new AbstractTapeContextImpl("first");
    final AbstractTapeContextImpl input = new AbstractTapeContextImpl("second");
    final AbstractTapeContextImpl output = new AbstractTapeContextImpl("third");
    final RecordingDebugging debugging = new RecordingDebugging();
    final CpuImpl cpu;
    final CPUContext context;

    CpuFixture() throws Exception {
        Capture<CPUContext> contextCapture = newCapture();
        ContextPool pool = createMock(ContextPool.class);
        pool.register(same(CPUContext.class), capture(contextCapture));
        expectLastCall().once();
        expect(pool.getOrThrow(RamMemoryContext.class)).andReturn(memory).once();
        expect(pool.getOrThrow(AbstractTapeContext.class, "storage")).andReturn(storage).once();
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

    void load(List<RamValue> inputs, RamInstruction... instructions) throws Exception {
        load(inputs, List.of(), instructions);
    }

    void load(List<RamValue> inputs, List<RamLabel> labels, RamInstruction... instructions) throws Exception {
        memory.load(new RamProgram(List.of(instructions), labels, inputs));
        cpu.reset(0);
    }

    void setRegister(int register, TapeSymbol symbol) {
        storage.setSymbolAt(register, symbol);
    }

    TapeSymbol register(int register) {
        return storage.getSymbolAt(register).orElse(TapeSymbol.EMPTY);
    }

    TapeSymbol outputAt(int position) {
        return output.getSymbolAt(position).orElse(TapeSymbol.EMPTY);
    }

    int ip() {
        return context.getInstructionLocation();
    }

    static RamInstruction instr(RamInstruction.Opcode opcode, RamInstruction.Direction direction, int operand) {
        return RamInstruction.of(opcode, direction, RamValue.number(operand));
    }

    static RamInstruction constant(RamInstruction.Opcode opcode, int operand) {
        return instr(opcode, RamInstruction.Direction.CONSTANT, operand);
    }

    static RamInstruction direct(RamInstruction.Opcode opcode, int operand) {
        return instr(opcode, RamInstruction.Direction.DIRECT, operand);
    }

    static RamInstruction indirect(RamInstruction.Opcode opcode, int operand) {
        return instr(opcode, RamInstruction.Direction.INDIRECT, operand);
    }

    static RamInstruction jump(RamInstruction.Opcode opcode, int address) {
        return RamInstruction.jump(opcode, new RamLabel(address, "l" + address));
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
        public void read(int address, Object value) {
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
