/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import net.emustudio.application.gui.LogCapture;
import net.emustudio.emulib.application.AmbiguousContextException;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.compiler.AbstractCompilerContext;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.Assert.*;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ContextPoolImplTest {
    private static final long EMUSTUDIO_ID = 555;

    private final ContextPoolImpl contexts = new ContextPoolImpl(EMUSTUDIO_ID);
    private final TestConnections connections = new TestConnections();

    @Test
    public void connectedPluginSeesTheContextUntilItsOwnerUnregistersIt() throws Exception {
        CPUContext cpu = mock(CPUContext.class);
        contexts.setComputer(connections.connect(1, 0));
        contexts.register(0, cpu, CPUContext.class);

        CPUContext found = contexts.get(1, CPUContext.class);
        boolean removedByOtherPlugin = contexts.unregister(1, CPUContext.class);
        boolean removedOtherInterface = contexts.unregister(0, MemoryContext.class);
        boolean removedByOwner = contexts.unregister(0, CPUContext.class);

        assertSame(cpu, found);
        assertFalse(removedByOtherPlugin);
        assertFalse(removedOtherInterface);
        assertTrue(removedByOwner);
        assertThrows(ContextNotFoundException.class, () -> contexts.get(1, CPUContext.class));
    }

    @Test
    public void lookupRequiresAConnectionUnlessTheRequesterIsEmuStudio() throws Exception {
        CPUContext cpu = mock(CPUContext.class);
        contexts.register(0, cpu, CPUContext.class);

        // Without a loaded virtual computer only emuStudio may look up contexts.
        assertThrows(ContextNotFoundException.class, () -> contexts.get(1, CPUContext.class));
        assertSame(cpu, contexts.get(EMUSTUDIO_ID, CPUContext.class));

        contexts.setComputer(connections.connect(0, 1));

        assertThrows(ContextNotFoundException.class, () -> contexts.get(1, CPUContext.class));
        assertSame(cpu, contexts.get(EMUSTUDIO_ID, CPUContext.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void lookupNeverReturnsTheRequestersOwnContext() {
        DeviceContext<Short, Short> device = shortDevice();
        contexts.register(21, device, DeviceContext.class);
        contexts.setComputer((requester, provider) -> requester == provider);

        assertThrows(ContextNotFoundException.class, () -> contexts.get(21, DeviceContext.class));
        assertThrows(ContextNotFoundException.class, () -> contexts.getDevice(21, Short.class, Short.class));
    }

    @Test
    public void lookupMatchesOnlyTheExactRegisteredInterface() throws Exception {
        contexts.setComputer(connections.connect(1, 0));
        contexts.register(0, mock(SpecialCpuContext.class), SpecialCpuContext.class);
        contexts.register(0, mock(MemoryContext.class), MemoryContext.class);

        assertThrows(ContextNotFoundException.class, () -> contexts.get(1, CPUContext.class));
        assertThrows(ContextNotFoundException.class, () -> contexts.get(1, ByteMemoryContext.class));
        assertNotNull(contexts.get(1, SpecialCpuContext.class));
    }

    @Test
    public void sameShapeInterfacesHaveIndependentRegistrationAndRemoval() throws Exception {
        FirstContext first = mock(FirstContext.class);
        SecondContext second = mock(SecondContext.class);
        contexts.register(0, first, FirstContext.class);

        assertThrows(ContextNotFoundException.class, () -> contexts.get(EMUSTUDIO_ID, SecondContext.class));

        contexts.register(0, second, SecondContext.class);
        contexts.unregister(0, FirstContext.class);

        assertThrows(ContextNotFoundException.class, () -> contexts.get(EMUSTUDIO_ID, FirstContext.class));
        assertSame(second, contexts.get(EMUSTUDIO_ID, SecondContext.class));
    }

    @Test
    public void registrationRequiresAnInterfaceImplementedByTheContext() {
        assertThrows(IllegalArgumentException.class,
                () -> contexts.register(1, mock(CPUContext.class), MemoryContext.class));
        assertThrows(IllegalArgumentException.class,
                () -> contexts.register(0, new ContextClass(), ContextClass.class));
        assertThrows(NullPointerException.class, () -> contexts.get(0, null));
    }

    @Test
    public void namedLookupSelectsTheConnectedInstancePortAndExactInterface() throws Exception {
        long requester = 41;
        CPUContext connectedCpu = mock(CPUContext.class);
        OtherContext connectedOther = mock(OtherContext.class);
        contexts.setComputer(connections
                .route(requester, "input", requester, "source")
                .route(requester, "input", 9, "source"));
        contexts.register(requester, "source", mock(CPUContext.class), CPUContext.class);
        contexts.register(10, "source", mock(CPUContext.class), CPUContext.class);
        contexts.register(9, "source", connectedOther, OtherContext.class);
        contexts.register(9, "output", mock(CPUContext.class), CPUContext.class);
        contexts.register(9, "source", connectedCpu, CPUContext.class);

        CPUContext found = contexts.get(requester, CPUContext.class, "input");

        assertSame(connectedCpu, found);
        assertThrows(ContextNotFoundException.class, () -> contexts.get(requester, CPUContext.class));
        assertThrows(ContextNotFoundException.class, () -> contexts.get(requester, CPUContext.class, "output"));

        // Removing every CPU registration of plugin 9 leaves its other context on the same port.
        contexts.unregister(9, CPUContext.class);

        assertThrows(ContextNotFoundException.class, () -> contexts.get(requester, CPUContext.class, "input"));
        assertSame(connectedOther, contexts.get(requester, OtherContext.class, "input"));
    }

    @Test
    public void explicitDefaultPortReportsAmbiguityButImplicitLookupTakesTheFirstProvider() throws Exception {
        long requester = 41;
        CPUContext firstCpu = mock(CPUContext.class);
        contexts.setComputer(connections
                .connect(requester, 9).connect(requester, 10)
                .route(requester, "default", 9, "default")
                .route(requester, "default", 10, "default"));
        contexts.register(9, firstCpu, CPUContext.class);
        contexts.register(10, mock(CPUContext.class), CPUContext.class);

        AmbiguousContextException ambiguous = assertThrows(AmbiguousContextException.class,
                () -> contexts.get(requester, CPUContext.class, "default"));
        CPUContext implicit = contexts.get(requester, CPUContext.class);

        assertTrue(ambiguous.getMessage(), ambiguous.getMessage().contains(
                "Plugin 41 requested " + CPUContext.class.getName() + " on port default"));
        assertTrue(ambiguous.getMessage(), ambiguous.getMessage().contains("9:default"));
        assertTrue(ambiguous.getMessage(), ambiguous.getMessage().contains("10:default"));
        assertSame(firstCpu, implicit);
    }

    @Test
    public void oneContextCanBeRegisteredOnTwoExplicitPorts() throws Exception {
        long requester = 41;
        CPUContext cpu = mock(CPUContext.class);
        contexts.setComputer(connections
                .route(requester, "input", 9, "left")
                .route(requester, "output", 9, "right"));
        contexts.register(9, "left", cpu, CPUContext.class);
        contexts.register(9, "right", cpu, CPUContext.class);

        assertSame(cpu, contexts.get(requester, CPUContext.class, "input"));
        assertSame(cpu, contexts.get(requester, CPUContext.class, "output"));
    }

    @Test
    public void bothRegistrationOverloadsShareTheDefaultPort() {
        contexts.register(9, mock(CPUContext.class), CPUContext.class);
        contexts.register(10, "default", mock(CPUContext.class), CPUContext.class);

        assertThrows(IllegalStateException.class,
                () -> contexts.register(9, "default", mock(CPUContext.class), CPUContext.class));
        assertThrows(IllegalStateException.class,
                () -> contexts.register(10, mock(CPUContext.class), CPUContext.class));
    }

    @Test
    public void explicitPortsRejectDuplicateAndInvalidIds() {
        contexts.register(9, "input", mock(CPUContext.class), CPUContext.class);
        contexts.register(9, mock(OtherContext.class), OtherContext.class);

        assertThrows(IllegalStateException.class,
                () -> contexts.register(9, "input", mock(CPUContext.class), CPUContext.class));
        assertThrows(IllegalArgumentException.class,
                () -> contexts.register(9, "Input tape", mock(CPUContext.class), CPUContext.class));
        assertThrows(IllegalArgumentException.class, () -> contexts.get(9, CPUContext.class, ""));
    }

    @Test
    public void compilerLookupSelectsTheConnectedOutputWithTheRequestedPayload() throws Exception {
        long consumer = 41;
        long textCompiler = 9;
        long integerCompiler = 10;
        CompilerContext<Integer> integerOutput = compilerOutput(Integer.class);
        contexts.setComputer(connections.connect(consumer, textCompiler).connect(consumer, integerCompiler));
        contexts.register(21, compilerOutput(Integer.class), CompilerContext.class);
        contexts.register(textCompiler, compilerOutput(String.class), CompilerContext.class);
        contexts.register(integerCompiler, integerOutput, CompilerContext.class);

        CompilerContext<Integer> found = contexts.getCompiler(consumer, Integer.class);

        assertSame(integerOutput, found);
        assertThrows(ContextNotFoundException.class, () -> contexts.getCompiler(consumer, Double.class));
        assertThrows(ContextNotFoundException.class, () -> contexts.getCompiler(integerCompiler, Integer.class));
        assertThrows(ContextNotFoundException.class, () -> contexts.getCompiler(42, Integer.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void memoryLookupPrefersTheConnectedMemoryOverTheRequestersOwn() throws Exception {
        long backingMemory = 21;
        long bus = 9;
        MemoryContext<Short> busMemory = mock(MemoryContext.class);
        contexts.setComputer(connections.connect(backingMemory, bus));
        contexts.register(backingMemory, mock(MemoryContext.class), MemoryContext.class);
        contexts.register(bus, busMemory, MemoryContext.class);

        MemoryContext<?> destination = contexts.get(backingMemory, MemoryContext.class);

        assertSame(busMemory, destination);
    }

    @Test
    public void deviceLookupChecksBothDataTypesAndKeepsRegistrationOrder() throws Exception {
        DeviceContext<Short, Short> firstDevice = shortDevice();
        DeviceContext<Short, Short> secondDevice = shortDevice();
        contexts.setComputer(connections.connect(1, 0).connect(1, 2));
        contexts.register(0, firstDevice, DeviceContext.class);
        contexts.register(2, secondDevice, DeviceContext.class);

        assertSame(firstDevice, contexts.getDevice(1, Short.class, Short.class));
        assertThrows(ContextNotFoundException.class, () -> contexts.getDevice(1, Integer.class, Short.class));
        assertThrows(ContextNotFoundException.class, () -> contexts.getDevice(1, Short.class, Integer.class));

        contexts.unregister(0, DeviceContext.class);

        assertSame(secondDevice, contexts.getDevice(1, Short.class, Short.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void writeOnlyDeviceIsFoundWithVoidReadType() throws Exception {
        DeviceContext<Void, Short> writeOnlyDevice = mock(DeviceContext.class);
        doReturn(Void.class).when(writeOnlyDevice).getReadType();
        doReturn(Short.class).when(writeOnlyDevice).getWriteType();
        contexts.setComputer(connections.connect(1, 0));
        contexts.register(0, writeOnlyDevice, DeviceContext.class);

        assertSame(writeOnlyDevice, contexts.getDevice(1, Void.class, Short.class));
        assertThrows(ContextNotFoundException.class, () -> contexts.getDevice(1, Short.class, Short.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void logsLookupsOnlyAfterTheContextPassesValidation() throws Exception {
        CPUContext cpu = mock(CPUContext.class);
        MemoryContext<Short> memory = mock(MemoryContext.class);
        when(cpu.getName()).thenReturn("CPU endpoint");
        when(memory.getName()).thenReturn("Memory endpoint");
        when(memory.getCellTypeClass()).thenReturn(Short.class);
        contexts.setComputer(connections
                .connect(1, 2)
                .route(1, "cpu", 0, "output")
                .name(1, "Requester #1")
                .name(0, "CPU #0"));
        contexts.register(0, "output", cpu, CPUContext.class);
        contexts.register(2, memory, MemoryContext.class);
        String memoryLookup = "Resolved context Requester #1 -> 2 (MemoryContext: Memory endpoint)";

        try (LogCapture logs = new LogCapture(ContextPoolImpl.class)) {
            contexts.get(1, CPUContext.class, "cpu");
            assertThrows(ContextNotFoundException.class, () -> contexts.getMemory(1, Byte.class));

            assertTrue(logs.contains("Resolved context Requester #1 -> CPU #0 (CPUContext: CPU endpoint)"));
            assertFalse(logs.contains(memoryLookup));

            contexts.getMemory(1, Short.class);

            assertTrue(logs.contains(memoryLookup));
        }
    }

    @SuppressWarnings("unchecked")
    private static DeviceContext<Short, Short> shortDevice() {
        DeviceContext<Short, Short> device = mock(DeviceContext.class);
        doReturn(Short.class).when(device).getReadType();
        doReturn(Short.class).when(device).getWriteType();
        return device;
    }

    private static <C> CompilerContext<C> compilerOutput(Class<C> payloadClass) {
        return new AbstractCompilerContext<>() {
            @Override
            public Class<C> getPayloadClass() {
                return payloadClass;
            }

            @Override
            public String getName() {
                return payloadClass.getSimpleName() + " program";
            }
        };
    }

    /** Plugin connections of a virtual computer, declared link by link. */
    private static final class TestConnections implements PluginConnections {
        private final Set<List<Long>> links = new HashSet<>();
        private final Map<String, List<Port>> routes = new HashMap<>();
        private final Map<Long, String> names = new HashMap<>();

        TestConnections connect(long requester, long provider) {
            links.add(List.of(requester, provider));
            return this;
        }

        TestConnections route(long requester, String localPort, long provider, String remotePort) {
            routes.computeIfAbsent(requester + ":" + localPort, key -> new ArrayList<>()).add(new Port(provider, remotePort));
            return this;
        }

        TestConnections name(long pluginId, String name) {
            names.put(pluginId, name);
            return this;
        }

        @Override
        public boolean isConnected(long requester, long provider) {
            return links.contains(List.of(requester, provider));
        }

        @Override
        public List<Port> findConnectedPorts(long requester, String localPort) {
            return routes.getOrDefault(requester + ":" + localPort, List.of());
        }

        @Override
        public Optional<String> findPluginName(long pluginId) {
            return Optional.ofNullable(names.get(pluginId));
        }
    }

    interface OtherContext extends Context {
    }

    interface SpecialCpuContext extends CPUContext {
    }

    interface ByteMemoryContext extends MemoryContext<Byte> {
    }

    interface FirstContext extends Context {
        int value();
    }

    interface SecondContext extends Context {
        int value();
    }

    static class ContextClass implements Context {
        @Override
        public String getName() {
            return "Test context";
        }
    }
}
