/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.brainduck;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.debugger.StepView;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import org.easymock.Capture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Objects;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class CpuImplTest {
    private CpuImpl cpu;
    private CPUContext observedContext;
    private MemoryStub memory;
    private DeviceStub ioDevice;

    @SuppressWarnings("unchecked")
    @Before
    public void setUp() throws Exception {
        memory = new MemoryStub();
        ioDevice = new DeviceStub();

        Capture<BrainCPUContextImpl> cpuContextCapture = Capture.newInstance();

        ContextPool contextPool = createNiceMock(ContextPool.class);
        expect(contextPool.get(0, ByteMemoryContext.class)).andReturn(memory).anyTimes();
        expect(contextPool.getMemory(0, Byte.class)).andReturn(memory).anyTimes();
        contextPool.register(eq(0L), capture(cpuContextCapture), same(BrainCPUContext.class));
        expectLastCall().once();
        contextPool.register(eq(0L), anyObject(), eq(CPUContext.class));
        expectLastCall().andAnswer(() -> {
            observedContext = getCurrentArgument(1);
            return null;
        }).once();
        replay(contextPool);

        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        CPUContext execution = createNiceMock(CPUContext.class);
        replay(execution);
        expect(applicationApi.getContextPool()).andReturn(contextPool).anyTimes();
        replay(applicationApi);

        cpu = new CpuImpl(0L, applicationApi, PluginSettings.UNAVAILABLE);
        cpu.initialize();

        BrainCPUContext cpuContext = cpuContextCapture.getValue();
        cpuContext.attachDevice(ioDevice);
    }

    @After
    public void tearDown() {
        cpu.destroy();
    }

    @Test
    public void testVersionIsKnown() {
        assertNotEquals("(unknown)", cpu.getPluginDescriptor().version());
    }

    @Test
    public void testCopyrightIsKnown() {
        assertNotEquals("(unknown)", cpu.getPluginDescriptor().copyright());
    }

    @Test
    public void testGetDescription() {
        assertNotNull(cpu.getPluginDescriptor().description());
        assertFalse(cpu.getPluginDescriptor().description().isEmpty());
    }

    @Test
    public void testSetInstructionLocationNegative() {
        memory.setProgram(new byte[]{0});
        cpu.reset();
        assertFalse(cpu.setInstructionLocation(-1));
    }

    @Test
    public void testSetInstructionLocationValid() {
        memory.setProgram(new byte[]{0});
        cpu.reset();
        assertTrue(cpu.setInstructionLocation(5));
        assertEquals(5, observedContext.getInstructionLocation());
    }

    private void setupEmulator(byte[] program, byte[] data, byte[] input) {
        memory.setProgram(Objects.requireNonNull(program));
        cpu.reset();
        if (data != null) {
            memory.setData(data);
        }
        if (input != null) {
            ioDevice.setInput(input);
        }
    }

    private void emulateWithBreakpoint(byte[] program, byte[] input, int breakpoint) throws Exception {
        setupEmulator(program, null, input);
        Debugging.Observer listener = new Debugging.Observer() {
            @Override
            public boolean beforeStep() {
                int address = observedContext.getInstructionLocation();
                return address == breakpoint;
            }

            @Override
            public boolean afterStep(boolean completed, java.util.Optional<net.emustudio.emulib.plugin.cpu.DecodedInstruction> instruction, java.util.OptionalInt nextAddress, java.util.Optional<StepView> capture) {
                return false;
            }
        };
        AutoCloseable observation = cpu.observe(listener, Debugging.Capture.FULL);
        try {
            assertEquals(CPU.RunState.STATE_STOPPED_BREAK, cpu.execute());
        } finally {
            observation.close();
        }
    }

    private void emulate(byte[] program, byte[] data, byte[] input) throws Exception {
        setupEmulator(program, data, input);
        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, cpu.execute());
    }

    @Test
    public void testResetSetsCorrectlyP() {
        memory.setProgram(new byte[]{7, 4, 8});

        cpu.reset();
        assertEquals(4, cpu.getEngine().P);
    }

    @Test(timeout = 3000)
    public void testClearCell() throws Exception {
        // [-]
        memory.setProgram(new byte[]{7, 4, 8});

        cpu.reset();

        memory.setData(new byte[]{2});

        cpu.step(); // [
        cpu.step(); // -

        assertEquals(1, memory.read(memory.getDataStart()).byteValue());

        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, cpu.execute());

        assertEquals(0, memory.read(memory.getDataStart()).byteValue());
        assertEquals(4, observedContext.getInstructionLocation());
    }

    @Test(timeout = 3000)
    public void testSimpleOutput() throws Exception {
        // +[,.--]
        byte[] program = new byte[]{3, 7, 6, 5, 4, 4, 8};
        byte[] input = new byte[]{4, 3, 2};

        emulate(program, null, input);

        assertTrue(ioDevice.wasInputRead());

        List<Byte> output = ioDevice.getOutput();

        assertEquals(3, output.size());
        assertEquals(4, output.get(0).byteValue());
        assertEquals(3, output.get(1).byteValue());
        assertEquals(2, output.get(2).byteValue());
    }

    @Test(timeout = 3000)
    public void testMoveCell() throws Exception {
        // [->+<]
        byte[] program = new byte[]{7, 4, 1, 3, 2, 8};
        byte[] data = new byte[]{4};

        emulate(program, data, null);

        assertEquals(memory.getDataStart(), cpu.getEngine().P);
        assertEquals(0, memory.read(memory.getDataStart()).byteValue());
        assertEquals(4, memory.read(memory.getDataStart() + 1).byteValue());
    }

    @Test(timeout = 3000)
    public void testCopyCell() throws Exception {
        // [->+>+<<]
        byte[] program = new byte[]{7, 4, 1, 3, 1, 3, 2, 2, 8};
        byte[] data = new byte[]{4};

        emulate(program, data, null);

        assertEquals(memory.getDataStart(), cpu.getEngine().P);
        assertEquals(0, memory.read(memory.getDataStart()).byteValue());
        assertEquals(4, memory.read(memory.getDataStart() + 1).byteValue());
        assertEquals(4, memory.read(memory.getDataStart() + 2).byteValue());
    }

    @Test(timeout = 3000)
    public void testCopyCell2() throws Exception {
        // [->+>+<<]>>[-<<+>>]
        byte[] program = new byte[]{
                7, 4, 1, 3, 1, 3, 2, 2, 8, 1, 1, 7, 4, 2, 2, 3,
                1, 1, 8
        };
        byte[] data = new byte[]{4};

        emulate(program, data, null);

        assertEquals(memory.getDataStart() + 2, cpu.getEngine().P);
        assertEquals(4, memory.read(memory.getDataStart()).byteValue());
        assertEquals(4, memory.read(memory.getDataStart() + 1).byteValue());
        assertEquals(0, memory.read(memory.getDataStart() + 2).byteValue());
    }

    @Test(timeout = 3000)
    public void testAddition() throws Exception {
        // ,>++++++[<-------->-],[<+>-],<.>.
        byte[] program = new byte[]{
                6, 1, 3, 3, 3, 3, 3, 3, 7, 2, 4, 4, 4, 4, 4, 4,
                4, 4, 1, 4, 8, 6, 7, 2, 3, 1, 4, 8, 6, 2, 5, 1,
                5
        };
        byte[] input = new byte[]{'4', '4', '\n'};

        emulate(program, null, input);

        assertEquals(memory.getDataStart() + 1, cpu.getEngine().P);
        assertEquals('8', memory.read(memory.getDataStart()).byteValue());
        assertEquals('\n', memory.read(memory.getDataStart() + 1).byteValue());

        assertTrue(ioDevice.wasInputRead());

        List<Byte> output = ioDevice.getOutput();
        assertEquals(2, output.size());
        assertEquals('8', output.get(0).byteValue());
        assertEquals('\n', output.get(1).byteValue());
    }

    @Test(timeout = 3000)
    public void testMoreAddition() throws Exception {
        // ,>++++++[<-------->-],[<+>-],<.>.
        byte[] program = new byte[]{
                6, 1, 3, 3, 3, 3, 3, 3, 7, 2, 4, 4, 4, 4, 4, 4,
                4, 4, 1, 4, 8, 6, 7, 2, 3, 1, 4, 8, 6, 2, 5, 1,
                5};
        byte[] input = new byte[]{'8', '8', 'a'};

        emulate(program, null, input);

        assertEquals(memory.getDataStart() + 1, cpu.getEngine().P);
        assertEquals(64, memory.read(memory.getDataStart()).byteValue()); // 64 is ASCII for '0' + 16
        assertEquals('a', memory.read(memory.getDataStart() + 1).byteValue());

        assertTrue(ioDevice.wasInputRead());

        List<Byte> output = ioDevice.getOutput();
        assertEquals(2, output.size());
        assertEquals(64, output.get(0).byteValue());
        assertEquals('a', output.get(1).byteValue());
    }

    @Test(timeout = 3000)
    public void testMultiplyThreeTimesFive() throws Exception {
        // +++[>+++++<-]
        byte[] program = new byte[]{3, 3, 3, 7, 1, 3, 3, 3, 3, 3, 2, 4, 8};

        emulate(program, null, null);

        assertEquals(memory.getDataStart(), cpu.getEngine().P);
        assertEquals(0, memory.read(memory.getDataStart()).byteValue());
        assertEquals(3 * 5, memory.read(memory.getDataStart() + 1).byteValue());
    }

    @Test(timeout = 3000)
    public void testMultiply() throws Exception {
        // [>>>+>+<<<<-]>>>>[<<<<+>>>>-]<[<<[>>>+>+<<<<-]>>>>[<<<<+>>>>-]<[<<+>>-]<-]

        byte[] program = new byte[]{
                7, 1, 1, 1, 3, 1, 3, 2, 2, 2, 2, 4, 8, 1, 1, 1,
                1, 7, 2, 2, 2, 2, 3, 1, 1, 1, 1, 4, 8, 2, 7, 2,
                2, 7, 1, 1, 1, 3, 1, 3, 2, 2, 2, 2, 4, 8, 1, 1,
                1, 1, 7, 2, 2, 2, 2, 3, 1, 1, 1, 1, 4, 8, 2, 7,
                2, 2, 3, 1, 1, 4, 8, 2, 4, 8
        };
        byte[] data = new byte[]{20, 5};

        emulate(program, data, null);

        assertEquals(memory.getDataStart() + 3, cpu.getEngine().P);
        assertEquals(20, memory.read(memory.getDataStart()).byteValue());
        assertEquals(5, memory.read(memory.getDataStart() + 1).byteValue());
        assertEquals(20 * 5, memory.read(memory.getDataStart() + 2).byteValue());
    }

    @Test(timeout = 3000)
    public void testDecrementZeroGives255() throws Exception {
        // -
        byte[] program = new byte[]{4};

        emulate(program, null, null);

        assertEquals(memory.getDataStart(), cpu.getEngine().P);
        assertEquals(255, memory.read(memory.getDataStart()) & 0xFF);
    }

    @Test(timeout = 3000)
    public void testTwoLoopsInLoop() throws Exception {
        // +[[-]+[-]]
        byte[] program = new byte[]{3, 7, 7, 4, 8, 3, 7, 4, 8, 8};

        emulate(program, null, null);
        assertEquals(11, observedContext.getInstructionLocation());
    }

    @Test(timeout = 3000)
    public void testMinusPlusGivesZero() throws Exception {
        // -+
        byte[] program = new byte[]{4, 3};

        emulate(program, null, null);
        assertEquals(0, memory.read(cpu.getEngine().P).byteValue());
    }

    @Test(timeout = 3000)
    public void testSelfPrint() throws Exception {
        // +++++[>+++++++++<-],[[>--.++>+<<-]>+.->[<.>-]<<,]
        byte[] program = new byte[]{
                3, 3, 3, 3, 3, 7, 1, 3, 3, 3, 3, 3, 3, 3, 3, 3,
                2, 4, 8, 6, 7, 7, 1, 4, 4, 5, 3, 3, 1, 3, 2, 2,
                4, 8, 1, 3, 5, 4, 1, 7, 2, 5, 1, 4, 8, 2, 2, 6,
                8
        };
        byte[] input = new byte[]{1, 0};

        emulateWithBreakpoint(program, input, 19);

        assertEquals(19, observedContext.getInstructionLocation());
        assertEquals(45, memory.read(cpu.getEngine().P + 1).shortValue());

        cpu.step(); // ,
        assertEquals(1, memory.read(cpu.getEngine().P).shortValue());

        cpu.step(); // [
        cpu.step(); // [
        cpu.step(); // >
        assertEquals(memory.getDataStart() + 1, cpu.getEngine().P);
        assertEquals(45, memory.read(cpu.getEngine().P).shortValue());

        cpu.step(); // -
        cpu.step(); // -
        assertEquals(43, memory.read(cpu.getEngine().P).shortValue());

        cpu.step(); // .

        cpu.step(); // +
        cpu.step(); // +
        assertEquals(45, memory.read(cpu.getEngine().P).shortValue());

        cpu.step(); // >
        assertEquals(memory.getDataStart() + 2, cpu.getEngine().P);
        assertEquals(0, memory.read(cpu.getEngine().P).shortValue());
        assertEquals(29, observedContext.getInstructionLocation());
        assertEquals(3, memory.read(observedContext.getInstructionLocation()).shortValue());

        cpu.step(); // +
        assertEquals(1, memory.read(cpu.getEngine().P).shortValue());

        cpu.execute();

        assertTrue(ioDevice.wasInputRead());

        List<Byte> output = ioDevice.getOutput();
        assertEquals(3, output.size());
    }

    @Test(timeout = 3000)
    public void recordingStopsContinuousExecutionAfterExactGuestInstruction() throws Exception {
        setupEmulator(new byte[]{3, 3, 0}, null, null);
        java.util.List<StepView> events = new java.util.ArrayList<>();
        cpu.observe(new Debugging.Observer() {
            @Override
            public boolean afterStep(boolean completed, java.util.Optional<net.emustudio.emulib.plugin.cpu.DecodedInstruction> instruction, java.util.OptionalInt nextAddress, java.util.Optional<StepView> capture) {
                StepView event = capture.orElseThrow();
                events.add(event);
                return true;
            }

            @Override
            public boolean beforeStep() {
                return false;
            }
        }, Debugging.Capture.FULL);
        assertEquals(CPU.RunState.STATE_STOPPED_BREAK, cpu.execute());
        assertEquals(1, events.size());
        assertEquals(1, observedContext.getInstructionLocation());
        assertEquals(1, memory.read(cpu.getEngine().P).intValue());
    }

    @Test
    public void interruptedExecutionReturnsContinuingStateForHostToResolve() throws Exception {
        Thread.currentThread().interrupt();
        try {
            assertEquals(net.emustudio.emulib.plugin.cpu.CPU.RunState.STATE_RUNNING, cpu.execute());
        } finally {
            Thread.interrupted();
        }
    }
}
