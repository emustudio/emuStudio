/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.i8086;

import net.emustudio.cpu.testsuite.CpuRunner;
import net.emustudio.cpu.testsuite.CpuVerifier;
import net.emustudio.cpu.testsuite.TestRunner;
import net.emustudio.cpu.testsuite.memory.ByteMemoryStub;
import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.cpu.CPU.RunState;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.emustudio.plugins.cpu.i8086.api.Context8086;
import org.easymock.Capture;
import org.junit.After;
import org.junit.Before;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

@RunWith(Parameterized.class)
public abstract class InstructionsTest {
    static final int AX = 0, CX = 1, DX = 2, BX = 3, SP = 4, BP = 5, SI = 6, DI = 7;
    static final int ES = 0, CS = 1, SS = 2, DS = 3;
    static final int CF = 1, PF = 4, AF = 0x10, ZF = 0x40, SF = 0x80, IF = 0x200, DF = 0x400, OF = 0x800;
    static final int CODE = 0x10000, STACK = 0x400, SOURCE = 0x500, DESTINATION = 0x600;

    @Parameterized.Parameters(name = "{0}")
    public static List<String> models() {
        return List.of("8086", "8088");
    }

    private final String model;
    final ByteMemoryStub memory = new ByteMemoryStub(Numbers.Strategy.LITTLE_ENDIAN);
    CpuImpl cpu;
    private Runner runner;
    Verifier verifier;
    int outputPort, outputValue;

    public InstructionsTest(String model) {
        this.model = model;
    }

    @Before
    public void setUp() throws Exception {
        memory.setMemory(new byte[1 << 20]);
        Capture<Context8086> context = Capture.newInstance();
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.getMemory(0L, Byte.class)).andReturn(memory);
        pool.register(eq(0L), capture(context), eq(Context8086.class));
        ApplicationApi api = createNiceMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        PluginSettings settings = createNiceMock(PluginSettings.class);
        expect(settings.getString("model")).andReturn(Optional.of(model));
        expect(settings.getInt("frequency_khz")).andReturn(Optional.empty());
        replay(pool, api, settings);

        cpu = new CpuImpl(0L, api, settings);
        context.getValue().attachBus(new Context8086.Bus() {
            @Override
            public int readPort(int port) {
                assertEquals(0x20, port);
                return 0xa5;
            }

            @Override
            public void writePort(int port, int value) {
                outputPort = port;
                outputValue = value;
            }
        });
        cpu.initialize();
        runner = new Runner();
        verifier = new Verifier();
    }

    @After
    public void tearDown() {
        if (cpu != null) cpu.destroy();
    }

    void check(Consumer<Runner> setup, Consumer<Runner> verify, int... encoding) {
        TestRunner<Runner, Integer> test = new TestRunner<>(runner);
        test.injectNoOperand(r -> {
            for (int i = 0; i < encoding.length; i++) memory.write(CODE + i, (byte) encoding[i]);
            setup.accept(r);
            try {
                DecodedInstruction instruction = cpu.getDecoder().decode(CODE);
                assertEquals(CODE, instruction.address());
                assertEquals(encoding.length, instruction.length());
            } catch (InvalidInstructionException e) {
                throw new AssertionError("Edigen could not decode the instruction at the test address", e);
            }
        });
        test.verifyAfterTest(context -> verify.accept(runner));
        test.accept(0, 0);
    }

    void expectRegister(int register, int value) {
        assertEquals(value, runner.engine.general[register]);
    }

    void accumulator(int input, int flags, int expected, int set, int clear, int... encoding) {
        check(r -> {
            r.setRegister(AX, input);
            r.setFlags(flags);
        }, r -> {
            expectRegister(AX, expected);
            verifier.checkFlags(set);
            verifier.checkNotFlags(clear);
        }, encoding);
    }

    final class Runner extends CpuRunner<CpuImpl> {
        private final EmulatorEngine engine;

        Runner() {
            super(InstructionsTest.this.cpu, memory);
            engine = cpu.getEngine();
        }

        @Override public void reset() {
            cpu.reset(CODE);
            expectRunState(RunState.STATE_RUNNING);
        }
        @Override public int getPC() { return engine.address(); }
        @Override public int getSP() { return engine.general[SP]; }
        @Override public List<Integer> getRegisters() {
            return Arrays.stream(engine.general).boxed().collect(Collectors.toList());
        }
        @Override public void setRegister(int register, int value) { engine.general[register] = value; }
        @Override public void setFlags(int flags) { engine.flags = 0xf002 | flags; }
        @Override public int getFlags() { return engine.flags; }

        void setSegment(int register, int value) { engine.segments[register] = value; }
        int getSegment(int register) { return engine.segments[register]; }

        void storeWord(int address, int value) {
            memory.write(address, (byte) value);
            memory.write(address + 1, (byte) (value >>> 8));
        }
    }

    final class Verifier extends CpuVerifier {
        Verifier() { super(memory); }
        @Override public void checkFlags(int mask) { assertEquals(mask, runner.getFlags() & mask); }
        @Override public void checkNotFlags(int mask) { assertEquals(0, runner.getFlags() & mask); }
    }
}
