/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.rasp;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.application.ui.debugger.DebuggerColumn;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.debugger.StepView;
import net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.swing.*;

import static net.emustudio.programs.RaspOpcodes.HALT;
import static net.emustudio.programs.RaspOpcodes.JMP;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class CpuImplTest {
    private CpuImpl cpu;
    private CPUContext observedContext;
    private MemoryStub memory;
    private AbstractTapeContext inputTape;
    private AbstractTapeContext outputTape;
    private ContextPool contextPool;
    private ApplicationApi applicationApi;
    private CPUContext execution;
    private boolean initialized = false;

    @Before
    public void setup() throws Exception {
        contextPool = createNiceMock(ContextPool.class);
        memory = new MemoryStub();
        inputTape = createNiceMock(AbstractTapeContext.class);
        outputTape = createNiceMock(AbstractTapeContext.class);
        expect(inputTape.readData(anyInt())).andStubReturn(java.util.Optional.empty());
        expect(outputTape.readData(anyInt())).andStubReturn(java.util.Optional.empty());

        expect(contextPool.get(eq(0L), eq(RaspMemoryContext.class))).andReturn(memory).anyTimes();
        expect(contextPool.get(eq(0L), eq(AbstractTapeContext.class), eq("input"))).andReturn(inputTape).anyTimes();
        expect(contextPool.get(eq(0L), eq(AbstractTapeContext.class), eq("output"))).andReturn(outputTape).anyTimes();
        contextPool.register(eq(0L), anyObject(), eq(CPUContext.class));
        expectLastCall().andAnswer(() -> {
            observedContext = getCurrentArgument(1);
            return null;
        }).once();
        replay(contextPool);

        execution = createNiceMock(CPUContext.class);
        replay(execution);
        applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(contextPool).anyTimes();
        replay(applicationApi);

        this.cpu = new CpuImpl(0, applicationApi, PluginSettings.UNAVAILABLE);
    }

    private void initCpu() throws Exception {
        if (!initialized) {
            replay(inputTape, outputTape);
            cpu.initialize();
            initialized = true;
        }
    }

    @After
    public void tearDown() {
        cpu.destroy();
    }

    @Test
    public void testAddressSpaceDoesNotDependOnLoadedProgram() {
        assertEquals(Integer.MAX_VALUE, cpu.getAddressSpaceSize());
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
    public void testGetDisassemblerAfterInit() throws Exception {
        initCpu();
        assertNotNull(cpu.getDecoder());
    }

    @Test
    public void testSetAndGetInstructionLocation() throws Exception {
        initCpu();
        assertTrue(cpu.setInstructionLocation(10));
        assertEquals(10, observedContext.getInstructionLocation());
    }

    @Test
    public void testSetInstructionLocationNegative() throws Exception {
        initCpu();
        assertFalse(cpu.setInstructionLocation(-1));
    }

    @Test
    public void testSetInstructionLocationZero() throws Exception {
        initCpu();
        assertTrue(cpu.setInstructionLocation(0));
        assertEquals(0, observedContext.getInstructionLocation());
    }

    @Test
    public void testResetSetsIP() throws Exception {
        initCpu();
        cpu.reset(5);
        assertEquals(5, observedContext.getInstructionLocation());
    }

    @Test
    public void testGetACCReturnsMemoryAtZero() throws Exception {
        initCpu();
        memory.write(0, 42);
        assertEquals(42, cpu.getACC());
    }

    @Test
    public void testStepHaltInstruction() throws Exception {
        initCpu();
        memory.write(0, HALT);
        cpu.reset(0);

        // step() is void in AbstractCPU - just verify it doesn't throw
        cpu.step();
    }

    @Test
    public void testStepLoadAndHalt() throws Exception {
        initCpu();
        memory.write(0, 4); // LOAD_C
        memory.write(1, 99);
        memory.write(2, HALT);
        cpu.reset(0);

        cpu.step(); // load_c 99
        assertEquals(99, cpu.getACC());

        cpu.step(); // halt
    }

    @Test
    public void testExecuteHaltsNormally() throws Exception {
        initCpu();
        memory.write(0, HALT);
        cpu.reset(0);

        cpu.execute();
        // Wait briefly for execution to complete
        try {
            Thread.sleep(300);
        } catch (InterruptedException ignored) {
        }
    }

    @Test
    public void testGetStatusPanelReturnsNullWhenGuiIsNull() throws Exception {
        initCpu();
        // applicationApi.getGUI() returns null by default (niceMock)
        JPanel panel = cpu.getStatusPanel();
        assertNull(panel);
    }

    @Test
    public void testGetStatusPanelReturnsPanel() throws Exception {
        reset(applicationApi);
        expect(applicationApi.getContextPool()).andReturn(contextPool).anyTimes();
        GUI gui = createNiceMock(GUI.class);
        expect(gui.section(anyString(), anyString(), anyString(), anyString()))
                .andReturn(new JPanel()).anyTimes();
        expect(gui.panel(anyString(), anyString(), anyString()))
                .andReturn(new JPanel()).anyTimes();
        expect(gui.label(anyString())).andReturn(new JLabel()).anyTimes();
        replay(gui);
        expect(applicationApi.getGUI()).andReturn(gui).anyTimes();
        replay(applicationApi);

        initCpu();
        JPanel panel = cpu.getStatusPanel();
        assertNotNull(panel);
    }

    @Test
    public void testGetStatusPanelReturnsSamePanel() throws Exception {
        reset(applicationApi);
        expect(applicationApi.getContextPool()).andReturn(contextPool).anyTimes();
        GUI gui = createNiceMock(GUI.class);
        expect(gui.section(anyString(), anyString(), anyString(), anyString()))
                .andReturn(new JPanel()).anyTimes();
        expect(gui.panel(anyString(), anyString(), anyString()))
                .andReturn(new JPanel()).anyTimes();
        expect(gui.label(anyString())).andReturn(new JLabel()).anyTimes();
        replay(gui);
        expect(applicationApi.getGUI()).andReturn(gui).anyTimes();
        replay(applicationApi);

        initCpu();
        JPanel panel1 = cpu.getStatusPanel();
        JPanel panel2 = cpu.getStatusPanel();
        assertSame(panel1, panel2);
    }

    @Test
    public void testDestroyDoesNotThrow() throws Exception {
        initCpu();
        cpu.destroy();
    }

    @Test
    public void testStepBadInstruction() throws Exception {
        initCpu();
        memory.write(0, 99); // invalid opcode
        cpu.reset(0);

        // step() is void - just verify it doesn't throw
        cpu.step();
    }

    @Test
    public void testDebuggerColumns() throws Exception {
        initCpu();
        java.util.List<DebuggerColumn<?>> columns = cpu.getDebuggerColumns(cpu.getDecoder());
        assertEquals(3, columns.size());
        assertEquals("address", columns.get(0).getTitle());
        assertEquals("label", columns.get(1).getTitle());
        assertEquals("instruction", columns.get(2).getTitle());
    }

    @Test
    public void testGetStatusPanelWithGui() throws Exception {
        reset(applicationApi);
        expect(applicationApi.getContextPool()).andReturn(contextPool).anyTimes();
        GUI gui = createNiceMock(GUI.class);
        expect(gui.section(anyString(), anyString(), anyString(), anyString()))
                .andReturn(new JPanel()).anyTimes();
        expect(gui.panel(anyString(), anyString(), anyString()))
                .andReturn(new JPanel()).anyTimes();
        expect(gui.label(anyString())).andReturn(new JLabel()).anyTimes();
        replay(gui);
        expect(applicationApi.getGUI()).andReturn(gui).anyTimes();
        replay(applicationApi);

        initCpu();
        JPanel panel = cpu.getStatusPanel();
        assertNotNull(panel);
    }

    @Test(timeout = 5000)
    public void testExecuteWithBadInstructionStops() throws Exception {
        initCpu();
        memory.write(0, 99); // invalid opcode
        cpu.reset(0);
        cpu.execute();
        Thread.sleep(300);
    }

    @Test(timeout = 3000)
    public void recordingStopsContinuousExecutionAfterExactGuestInstruction() throws Exception {
        initCpu();
        memory.write(0, JMP);
        memory.write(1, 0); // Infinite loop unless the recording stop is respected.
        cpu.reset(0);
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
        assertEquals(net.emustudio.emulib.plugin.cpu.CPU.RunState.STATE_STOPPED_BREAK, cpu.execute());
        assertEquals(1, events.size());
        assertEquals(0, observedContext.getInstructionLocation());
    }

    @Test
    public void interruptedExecutionReturnsContinuingStateForHostToResolve() throws Exception {
        initCpu();
        Thread.currentThread().interrupt();
        try {
            assertEquals(net.emustudio.emulib.plugin.cpu.CPU.RunState.STATE_RUNNING, cpu.execute());
        } finally {
            Thread.interrupted();
        }
    }
}
