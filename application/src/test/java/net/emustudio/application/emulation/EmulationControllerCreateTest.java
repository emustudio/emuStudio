/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation;

import net.emustudio.application.ApplicationApiImpl;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.emulation.debugger.UserAnnotations;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.DebuggerConfig;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.application.virtualcomputer.TestComputer;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;

import static net.emustudio.application.TestCpu.context;
import static net.emustudio.application.TestCpu.mockCpu;
import static net.emustudio.application.virtualcomputer.TestComputer.plugin;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/**
 * Wires the machine of an initialized virtual computer.
 */
public class EmulationControllerCreateTest {
    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    private static ApplicationApiImpl api(ContextPoolImpl contexts) {
        return new ApplicationApiImpl(contexts, mock(Dialogs.class), null);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void savedAnnotationsLoadWithoutMemoryReadsAndStaySharedWithPlugins() throws Exception {
        Path computerPath = temporary.getRoot().toPath().resolve("computer.toml");
        int labelAddress = 3;
        String label = "saved label";
        CPU cpu = mockCpu();
        MemoryContext<Byte> memoryContext = mock(MemoryContext.class);
        when(cpu.getAddressSpaceSize()).thenReturn(16);
        try (ComputerConfig config = ComputerConfig.create("Test computer", computerPath)) {
            new DebuggerConfig(config.getConfig())
                    .setAnnotations(List.of(new UserAnnotations.Entry(labelAddress, label, "CODE")));
        }

        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.register(1, context(cpu), CPUContext.class);
        contexts.register(2, memoryContext, MemoryContext.class);
        ApplicationApiImpl api = api(contexts);
        try (VirtualComputer computer = TestComputer.of(ComputerConfig.load(computerPath),
                plugin("cpu", cpu), plugin("memory", mock(Memory.class)))) {
            computer.initialize(contexts);
            try (EmulationController emulation = EmulationController.create(computer, contexts, api)) {
                DebuggerSession debugger = emulation.getDebugger().orElseThrow();
                assertEquals(label, debugger.annotations().get(labelAddress).label);
                assertTrue(api.getAnnotations().at(labelAddress).stream().anyMatch(entry -> label.equals(entry.text)));
                verify(memoryContext, never()).read(anyInt());
                verify(memoryContext, never()).read(anyInt(), anyInt());
                verify(memoryContext, never()).peek(anyInt());

                debugger.editAnnotations(annotations -> annotations.remove(annotations.get(labelAddress)));

                assertTrue("Debugger edits should reach the plugin annotation API",
                        api.getAnnotations().at(labelAddress).isEmpty());
            }
        }
    }

    @Test
    public void earlierBusContextCannotOverrideConfiguredCpuProgramCounter() throws Exception {
        int cpuAddress = 6;
        int busAddress = 2;
        CPU cpu = mockCpu();
        when(cpu.getAddressSpaceSize()).thenReturn(16);
        when(context(cpu).getInstructionLocation()).thenReturn(cpuAddress);
        CPUContext busContext = mock(CPUContext.class);
        when(busContext.getInstructionLocation()).thenReturn(busAddress);

        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.register(2, busContext, CPUContext.class);
        contexts.register(1, context(cpu), CPUContext.class);
        try (VirtualComputer computer = TestComputer.of(
                ComputerConfig.create("Test computer", temporary.getRoot().toPath().resolve("machine.toml")),
                plugin("cpu", cpu), plugin("bus", mock(Device.class)))) {
            ComputerConfig config = computer.getComputerConfig();
            config.setConnections(List.of(PluginConnection.create("cpu", "bus", true, List.of())));
            new DebuggerConfig(config.getConfig()).setBreakpoints(List.of(cpuAddress));
            computer.initialize(contexts);

            try (EmulationController emulation = EmulationController.create(computer, contexts, api(contexts))) {
                DebuggerSession debugger = emulation.getDebugger().orElseThrow();
                boolean stopsBeforeInstruction = debugger.beforeStep();

                assertSame(context(cpu), emulation.cpuContext());
                assertEquals("Execution should report the configured CPU's program counter",
                        cpuAddress, emulation.getInstructionLocation());
                assertTrue("Debugger should stop at the configured CPU's program counter", stopsBeforeInstruction);
                assertEquals(OptionalInt.of(cpuAddress), debugger.takeBreakpointHit());
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void inspectionFollowsCpuAddressMappingAndInvalidatesAfterAnEdit() throws Exception {
        int cpuAddress = 0;
        int backingAddress = 5;
        byte mappedValue = 42;
        CPU cpu = mockCpu();
        when(cpu.getAddressSpaceSize()).thenReturn(16);
        MemoryContext<Byte> backingMemory = mock(MemoryContext.class);
        AbstractMemoryContext<Byte> mappedMemory = mock(AbstractMemoryContext.class,
                withSettings().useConstructor().defaultAnswer(CALLS_REAL_METHODS));
        // The bus maps CPU address 0 to a different cell in backing memory.
        when(backingMemory.peek(cpuAddress)).thenReturn((byte) 0);
        when(backingMemory.peek(backingAddress)).thenReturn(mappedValue);
        doAnswer(call -> backingMemory.peek(backingAddress)).when(mappedMemory).peek(cpuAddress);
        ComputerConfig config = mock(ComputerConfig.class);
        when(config.getConnections()).thenReturn(List.of(
                PluginConnection.create("cpu", "bus", true, List.of()),
                PluginConnection.create("bus", "memory", true, List.of())));
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.register(1, context(cpu), CPUContext.class);
        contexts.register(2, backingMemory, MemoryContext.class);
        contexts.register(3, mappedMemory, MemoryContext.class);

        try (VirtualComputer computer = TestComputer.of(config,
                plugin("cpu", cpu), plugin("memory", mock(Memory.class)), plugin("bus", mock(Device.class)))) {
            computer.initialize(contexts);
            EmulationController emulation = EmulationController.create(computer, contexts, api(contexts));
            try (emulation) {
                DebuggerSession debugger = emulation.getDebugger().orElseThrow();
                MemoryContext<?> inspectionMemory = emulation.getInspectionMemory().orElseThrow();

                Object inspectedByte = inspectionMemory.peek(cpuAddress);

                assertSame("The debugger and window share the CPU-visible memory", debugger.memory, inspectionMemory);
                assertEquals("Inspection should read the mapped backing cell", Byte.valueOf(mappedValue), inspectedByte);
                verify(mappedMemory, never()).read(anyInt());

                // Simulate the event a mapped provider publishes after a write.
                long revision = debugger.memoryRevision();

                mappedMemory.notifyMemoryContentChanged(cpuAddress);

                assertTrue(debugger.memoryRevision() > revision);

                emulation.close();
                long closedRevision = debugger.memoryRevision();

                mappedMemory.notifyMemoryContentChanged(cpuAddress);

                assertEquals("Closing the machine detaches its debugger from memory",
                        closedRevision, debugger.memoryRevision());
            }
        }
    }

    @Test
    public void resetResetsAllPresentPlugins() throws Exception {
        Compiler compiler = mock(Compiler.class);
        Memory memory = mock(Memory.class);
        CPU cpu = mockCpu();
        Device device = mock(Device.class);
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.register(3L, context(cpu), CPUContext.class);

        try (VirtualComputer computer = TestComputer.of(mock(ComputerConfig.class), plugin("compiler", compiler),
                plugin("memory", memory), plugin("cpu", cpu), plugin("device", device))) {
            computer.initialize(contexts);
            try (EmulationController emulation = EmulationController.create(computer, contexts, api(contexts))) {
                emulation.reset().join();

                verify(compiler).reset();
                verify(memory).reset();
                verify(cpu).reset();
                verify(device).reset();
            }
        }
    }

    @Test
    public void memoryOnlyMachineInspectsConfiguredMemoryAndResetsWithoutADebugger() throws Exception {
        Memory memory = mock(Memory.class);
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        MemoryContext<?> memoryContext = mock(MemoryContext.class);
        contexts.register(2L, mock(MemoryContext.class), MemoryContext.class);
        contexts.register(1L, memoryContext, MemoryContext.class);

        try (VirtualComputer computer = TestComputer.of(mock(ComputerConfig.class), plugin("memory", memory))) {
            computer.initialize(contexts);
            EmulationController emulation = EmulationController.create(computer, contexts, api(contexts));
            try (emulation) {
                assertTrue(emulation.getDebugger().isEmpty());
                assertSame(memoryContext, emulation.getInspectionMemory().orElseThrow());
                assertEquals(-1, emulation.getInstructionLocation());

                emulation.reset().join();

                verify(memory).reset();
            }
            assertTrue(emulation.isBusy());
        }
    }

    @Test
    public void cpuWithoutContextIsRejected() throws Exception {
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        try (VirtualComputer computer = TestComputer.of(mock(ComputerConfig.class), plugin("cpu", mockCpu()))) {
            computer.initialize(contexts);

            assertThrows(net.emustudio.emulib.application.ContextNotFoundException.class,
                    () -> EmulationController.create(computer, contexts, api(contexts)));
        }
    }
}
