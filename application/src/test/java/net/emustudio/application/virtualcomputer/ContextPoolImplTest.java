/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.compiler.AbstractCompilerContext;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.application.AmbiguousContextException;
import net.emustudio.emulib.application.ContextNotFoundException;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ContextPoolImplTest {
    private static final int emuStudioId = 555;

    private CPUContext cpuContextMock;
    private CPUContext cpuContextMockAnother;
    private MemoryContext<Short> shortMemoryContextMock;
    private MemoryContext<Short> shortMemoryContextMockAnother;
    private OtherContext compilerContextMock;
    private OtherContext compilerContextMockAnother;
    private DeviceContext<Short, Short> shortDeviceContextMock;
    private DeviceContext<Short, Short> shortDeviceContextMockAnother;
    private ContextPoolImpl contextPool;

    @SuppressWarnings("unchecked")
    @Before
    public void setUp() {
        cpuContextMock = mock(CPUContext.class);
        cpuContextMockAnother = mock(CPUContext.class);
        shortMemoryContextMock = mock(MemoryContext.class);
        shortMemoryContextMockAnother = mock(MemoryContext.class);
        compilerContextMock = mock(OtherContext.class);
        compilerContextMockAnother = mock(OtherContext.class);
        shortDeviceContextMock = mock(DeviceContext.class);
        shortDeviceContextMockAnother = mock(DeviceContext.class);

        contextPool = new ContextPoolImpl(emuStudioId);
        contextPool.setComputer(connectedComputer(true));
    }

    @Test
    public void otherPluginsNeedAConnectionToAccessCompilerOutput() throws Exception {
        CompilerContext<?> compilerOutput = mock(CompilerContext.class);
        when(compilerOutput.getName()).thenReturn("Compiler program");
        VirtualComputer computer = mock(VirtualComputer.class);
        when(computer.isConnected(41L, 9L)).thenReturn(true);
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.setComputer(computer);
        contexts.register(9L, compilerOutput, CompilerContext.class);

        CompilerContext<?> connectedResult = contexts.get(41L, CompilerContext.class);

        assertSame(compilerOutput, connectedResult);
        assertThrows(ContextNotFoundException.class, () -> contexts.get(42L, CompilerContext.class));
    }

    @Test
    public void getResolvesTheRequestersRegistrationWithoutASelfConnection() throws Exception {
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        CompilerContext<?> anotherOutput = mock(CompilerContext.class);
        CompilerContext<?> ownedOutput = mock(CompilerContext.class);
        contexts.register(9L, anotherOutput, CompilerContext.class);
        contexts.register(21L, ownedOutput, CompilerContext.class);

        CompilerContext<?> result = contexts.get(21L, CompilerContext.class);

        assertSame(ownedOutput, result);
    }

    @Test
    public void selectsAnAccessibleCompilerContextByPayloadType() throws Exception {
        long compilerId = 9L;
        long consumerId = 41L;
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.setComputer((requester, provider) -> requester == consumerId && provider == compilerId);
        CompilerContext<String> textOutput = compilerOutput(String.class);
        CompilerContext<Integer> integerOutput = compilerOutput(Integer.class);
        contexts.register(10L, compilerOutput(Integer.class), CompilerContext.class);
        contexts.register(compilerId, textOutput, CompilerContext.class);
        contexts.register(compilerId, integerOutput, CompilerContext.class);

        CompilerContext<Integer> connected = contexts.getCompiler(consumerId, Integer.class);
        CompilerContext<Integer> owned = contexts.getCompiler(compilerId, Integer.class);

        assertSame(integerOutput, connected);
        assertSame(integerOutput, owned);
        assertThrows(ContextNotFoundException.class, () -> contexts.getCompiler(consumerId, Double.class));
        assertThrows(ContextNotFoundException.class, () -> contexts.getCompiler(42L, Integer.class));
    }

    @Test
    public void rejectsDuplicatePayloadRegistrationByTheSameCompiler() {
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.register(9L, compilerOutput(String.class), CompilerContext.class);

        assertThrows(IllegalStateException.class,
                () -> contexts.register(9L, compilerOutput(String.class), CompilerContext.class));
    }

    @Test
    public void namedLookupSelectsTheConnectedInstancePortAndExactInterface() throws Exception {
        long requester = 41L;
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        VirtualComputer computer = mock(VirtualComputer.class);
        when(computer.findConnectedPorts(requester, "input"))
                .thenReturn(List.of(new PluginConnections.Port(9L, "source")));
        contexts.setComputer(computer);
        contexts.register(10L, "source", cpuContextMockAnother, CPUContext.class);
        contexts.register(9L, "source", compilerContextMock, OtherContext.class);
        contexts.register(9L, "output", mock(CPUContext.class), CPUContext.class);
        contexts.register(9L, "source", cpuContextMock, CPUContext.class);

        CPUContext connected = contexts.get(requester, CPUContext.class, "input");

        assertSame(cpuContextMock, connected);
        assertThrows(ContextNotFoundException.class, () -> contexts.get(requester, CPUContext.class));
        assertThrows(ContextNotFoundException.class, () -> contexts.get(requester, CPUContext.class, "output"));

        assertTrue(contexts.unregister(9L, CPUContext.class));
        assertThrows(ContextNotFoundException.class, () -> contexts.get(requester, CPUContext.class, "input"));
        assertSame(compilerContextMock, contexts.get(requester, OtherContext.class, "input"));
    }

    @Test
    public void explicitDefaultReportsAnAmbiguousLegacyRegistration() throws Exception {
        long provider = 9L;
        long requester = 41L;
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        VirtualComputer computer = mock(VirtualComputer.class);
        when(computer.isConnected(requester, provider)).thenReturn(true);
        when(computer.findConnectedPorts(requester, "default"))
                .thenReturn(List.of(new PluginConnections.Port(provider, "default")));
        contexts.setComputer(computer);
        contexts.register(provider, cpuContextMock, CPUContext.class);
        contexts.register(provider, cpuContextMockAnother, CPUContext.class);

        var ambiguous = assertThrows(AmbiguousContextException.class, () -> contexts.get(requester, CPUContext.class, "default"));

        assertTrue(ambiguous.getMessage().contains("Plugin 41"));
        assertTrue(ambiguous.getMessage().contains(CPUContext.class.getName() + " on port default"));
        assertTrue(ambiguous.getMessage().contains("9:default"));
        assertSame(cpuContextMock, contexts.get(requester, CPUContext.class));
        assertSame(cpuContextMockAnother, contexts.get(requester, CPUContext.class, 1));
    }

    @Test
    public void oneContextCanBeRegisteredOnTwoExplicitPorts() throws Exception {
        long provider = 9L;
        long requester = 41L;
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        VirtualComputer computer = mock(VirtualComputer.class);
        when(computer.findConnectedPorts(requester, "input"))
                .thenReturn(List.of(new PluginConnections.Port(provider, "left")));
        when(computer.findConnectedPorts(requester, "output"))
                .thenReturn(List.of(new PluginConnections.Port(provider, "right")));
        contexts.setComputer(computer);
        contexts.register(provider, "left", cpuContextMock, CPUContext.class);
        contexts.register(provider, "right", cpuContextMock, CPUContext.class);

        CPUContext input = contexts.get(requester, CPUContext.class, "input");
        CPUContext output = contexts.get(requester, CPUContext.class, "output");

        assertSame(cpuContextMock, input);
        assertSame(cpuContextMock, output);
        assertThrows(IllegalStateException.class, () -> contexts.register(provider, cpuContextMock, CPUContext.class));
    }

    @Test
    public void explicitRegistrationRejectsDuplicateAndInvalidPortIds() {
        long provider = 9L;
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.register(provider, "input", cpuContextMock, CPUContext.class);
        contexts.register(provider, compilerContextMock, OtherContext.class);

        assertThrows(IllegalStateException.class, () -> contexts.register(provider, "input", cpuContextMockAnother, CPUContext.class));
        assertThrows(IllegalStateException.class, () -> contexts.register(provider, "default", compilerContextMockAnother, OtherContext.class));
        assertThrows(IllegalArgumentException.class, () -> contexts.register(provider, "Input tape", cpuContextMockAnother, CPUContext.class));
        assertThrows(IllegalArgumentException.class, () -> contexts.get(provider, CPUContext.class, ""));
    }

    private static <C> CompilerContext<C> compilerOutput(Class<C> payloadClass) {
        return new AbstractCompilerContext<>(payloadClass) {
            @Override
            public String getName() {
                return payloadClass.getSimpleName() + " program";
            }
        };
    }

    @Test
    public void getPrefersConnectedMemoryToTheRequestersRegistration() throws Exception {
        long backingMemoryId = 21L;
        long busId = 9L;
        VirtualComputer computer = mock(VirtualComputer.class);
        when(computer.isConnected(backingMemoryId, busId)).thenReturn(true);
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.setComputer(computer);
        contexts.register(backingMemoryId, shortMemoryContextMock, MemoryContext.class);
        contexts.register(busId, shortMemoryContextMockAnother, MemoryContext.class);

        MemoryContext<?> destination = contexts.get(backingMemoryId, MemoryContext.class);

        assertSame(shortMemoryContextMockAnother, destination);
    }

    @Test
    public void testRegisterGetUnregisterCPU() throws Exception {
        contextPool.register(0, cpuContextMock, CPUContext.class);
        assertEquals(cpuContextMock, contextPool.get(1, CPUContext.class));
        assertTrue(contextPool.unregister(0, CPUContext.class));
        assertThrows(ContextNotFoundException.class, () -> contextPool.get(1, CPUContext.class));
    }

    @Test
    public void startupReportIncludesOnlyResolvedPluginLookups() throws Exception {
        when(cpuContextMock.getName()).thenReturn("CPU endpoint");
        when(shortMemoryContextMock.getName()).thenReturn("Memory endpoint");
        when(shortMemoryContextMock.getCellTypeClass()).thenReturn(Short.class);
        contextPool.register(0, cpuContextMock, CPUContext.class);
        contextPool.register(2, shortMemoryContextMock, MemoryContext.class);
        var report = contextPool.recordStartupConnections(id -> "plugin " + id);
        try (report) {
            contextPool.get(1, CPUContext.class);
            contextPool.get(1, CPUContext.class);
            contextPool.get(emuStudioId, MemoryContext.class);
            assertThrows(ContextNotFoundException.class, () -> contextPool.getMemory(1, Byte.class));
            assertEquals("plugin 1 -> plugin 0 (CPUContext: CPU endpoint)", report.describe());
            contextPool.getMemory(1, Short.class);
        }
        contextPool.get(2, CPUContext.class);
        assertEquals("plugin 1 -> plugin 0 (CPUContext: CPU endpoint)" + System.lineSeparator() + "  plugin 1 -> plugin 2 (MemoryContext: Memory endpoint)",
                report.describe());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void byteDeviceLookupRespectsConnectionPermissions() throws Exception {
        DeviceContext<Byte, Byte> byteDevice = mock(DeviceContext.class);
        doReturn(Byte.class).when(byteDevice).getReadType();
        doReturn(Byte.class).when(byteDevice).getWriteType();
        contextPool.register(0, byteDevice, DeviceContext.class);

        assertSame(byteDevice, contextPool.getDevice(1, Byte.class, Byte.class));
        contextPool.setComputer(connectedComputer(false));
        assertThrows(ContextNotFoundException.class, () -> contextPool.getDevice(1, Byte.class, Byte.class));
    }

    @Test
    public void typedDeviceLookupChecksBothTypesAndKeepsRegistrationOrder() throws Exception {
        doReturn(Short.class).when(shortDeviceContextMock).getReadType();
        doReturn(Short.class).when(shortDeviceContextMock).getWriteType();
        doReturn(Short.class).when(shortDeviceContextMockAnother).getReadType();
        doReturn(Short.class).when(shortDeviceContextMockAnother).getWriteType();
        contextPool.register(0, shortDeviceContextMock, DeviceContext.class);
        contextPool.register(0, shortDeviceContextMockAnother, DeviceContext.class);

        assertSame(shortDeviceContextMockAnother, contextPool.getDevice(1, Short.class, Short.class, 1));
        assertThrows(ContextNotFoundException.class, () -> contextPool.getDevice(1, Integer.class, Short.class));
        assertThrows(ContextNotFoundException.class, () -> contextPool.getDevice(1, Short.class, Integer.class));

        assertTrue(contextPool.unregister(0, DeviceContext.class));
        assertThrows(ContextNotFoundException.class, () -> contextPool.getDevice(1, Short.class, Short.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void typedDeviceLookupUsesVoidForUnsupportedDirection() throws Exception {
        DeviceContext<Void, Short> writeOnlyDevice = mock(DeviceContext.class);
        doReturn(Void.class).when(writeOnlyDevice).getReadType();
        doReturn(Short.class).when(writeOnlyDevice).getWriteType();
        contextPool.register(0, writeOnlyDevice, DeviceContext.class);

        assertSame(writeOnlyDevice, contextPool.getDevice(1, Void.class, Short.class));
        assertThrows(ContextNotFoundException.class, () -> contextPool.getDevice(1, Short.class, Short.class));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testRegisterGetUnregisterMemory() throws Exception {
        contextPool.register(0, shortMemoryContextMock, MemoryContext.class);
        assertEquals(shortMemoryContextMock, contextPool.get(1, MemoryContext.class));
        assertTrue(contextPool.unregister(0, MemoryContext.class));
        assertThrows(ContextNotFoundException.class, () -> contextPool.get(1, MemoryContext.class));
    }

    @Test
    public void testRegisterGetUnregisterCompiler() throws Exception {
        contextPool.register(0, compilerContextMock, OtherContext.class);
        assertEquals(compilerContextMock, contextPool.get(1, OtherContext.class));
        assertTrue(contextPool.unregister(0, OtherContext.class));
        assertThrows(ContextNotFoundException.class, () -> contextPool.get(1, OtherContext.class));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testRegisterGetUnregisterDevice() throws Exception {
        contextPool.register(0, shortDeviceContextMock, DeviceContext.class);
        assertEquals(shortDeviceContextMock, contextPool.get(1, DeviceContext.class));
        assertTrue(contextPool.unregister(0, DeviceContext.class));
        assertThrows(ContextNotFoundException.class, () -> contextPool.get(1, DeviceContext.class));
    }


    //

    @Test
    public void testRegisterTwiceDifferentCPU() throws Exception {
        contextPool.register(0, cpuContextMock, CPUContext.class);
        contextPool.register(0, cpuContextMockAnother, CPUContext.class);

        assertEquals(cpuContextMock, contextPool.get(1, CPUContext.class, 0));
        assertEquals(cpuContextMockAnother, contextPool.get(1, CPUContext.class, 1));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testRegisterTwiceDifferentMemory() throws Exception {
        contextPool.register(0, shortMemoryContextMock, MemoryContext.class);
        contextPool.register(0, shortMemoryContextMockAnother, MemoryContext.class);

        assertEquals(shortMemoryContextMock, contextPool.get(1, MemoryContext.class, 0));
        assertEquals(shortMemoryContextMockAnother, contextPool.get(1, MemoryContext.class, 1));
    }

    @Test
    public void testRegisterTwiceDifferentCompiler() throws Exception {
        contextPool.register(0, compilerContextMock, OtherContext.class);
        contextPool.register(0, compilerContextMockAnother, OtherContext.class);

        assertEquals(compilerContextMock, contextPool.get(1, OtherContext.class, 0));
        assertEquals(compilerContextMockAnother, contextPool.get(1, OtherContext.class, 1));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testRegisterTwiceDifferentDevice() throws Exception {
        contextPool.register(0, shortDeviceContextMock, DeviceContext.class);
        contextPool.register(0, shortDeviceContextMockAnother, DeviceContext.class);

        assertEquals(shortDeviceContextMock, contextPool.get(1, DeviceContext.class, 0));
        assertEquals(shortDeviceContextMockAnother, contextPool.get(1, DeviceContext.class, 1));
    }

    //

    @Test(expected = IllegalStateException.class)
    public void testRegisterTwiceSameOwnerCPU() throws Exception {
        contextPool.register(0, cpuContextMock, CPUContext.class);
        contextPool.register(0, cpuContextMock, CPUContext.class);
    }

    @Test(expected = IllegalStateException.class)
    public void testRegisterTwiceDifferentOwnerCPU() throws Exception {
        contextPool.register(0, cpuContextMock, CPUContext.class);
        contextPool.register(1, cpuContextMock, CPUContext.class);
    }

    @Test(expected = IllegalStateException.class)
    public void testRegisterTwiceSameOwnerMemory() throws Exception {
        contextPool.register(0, shortMemoryContextMock, MemoryContext.class);
        contextPool.register(0, shortMemoryContextMock, MemoryContext.class);
    }

    @Test(expected = IllegalStateException.class)
    public void testRegisterTwiceDifferentOwnerMemory() throws Exception {
        contextPool.register(0, shortMemoryContextMock, MemoryContext.class);
        contextPool.register(1, shortMemoryContextMock, MemoryContext.class);
    }

    @Test(expected = IllegalStateException.class)
    public void testRegisterTwiceSameOwnerCompiler() throws Exception {
        contextPool.register(0, compilerContextMock, OtherContext.class);
        contextPool.register(0, compilerContextMock, OtherContext.class);
    }

    @Test(expected = IllegalStateException.class)
    public void testRegisterTwiceDifferentOwnerCompiler() throws Exception {
        contextPool.register(0, compilerContextMock, OtherContext.class);
        contextPool.register(1, compilerContextMock, OtherContext.class);
    }

    @Test(expected = IllegalStateException.class)
    public void testRegisterTwiceSameOwnerDevice() throws Exception {
        contextPool.register(0, shortDeviceContextMock, DeviceContext.class);
        contextPool.register(0, shortDeviceContextMock, DeviceContext.class);
    }

    @Test(expected = IllegalStateException.class)
    public void testRegisterTwiceDifferentOwnerDevice() throws Exception {
        contextPool.register(0, shortDeviceContextMock, DeviceContext.class);
        contextPool.register(1, shortDeviceContextMock, DeviceContext.class);
    }

    //

    @Test
    public void testUnregisterNotOwnerCPU() throws Exception {
        contextPool.register(0, cpuContextMock, CPUContext.class);
        assertFalse(contextPool.unregister(1, CPUContext.class));
    }

    @Test
    public void testUnregisterNotOwnerMemory() throws Exception {
        contextPool.register(0, shortMemoryContextMock, MemoryContext.class);
        assertFalse(contextPool.unregister(1, MemoryContext.class));
    }

    @Test
    public void testUnregisterNotOwnerCompiler() throws Exception {
        contextPool.register(0, compilerContextMock, OtherContext.class);
        assertFalse(contextPool.unregister(1, OtherContext.class));
    }

    @Test
    public void testUnregisterNotOwnerDevice() throws Exception {
        contextPool.register(0, shortDeviceContextMock, DeviceContext.class);
        assertFalse(contextPool.unregister(1, DeviceContext.class));
    }

    //

    @Test
    public void rejectsCompilerLookupFromAnUnconnectedPlugin() {
        contextPool.setComputer(connectedComputer(false));
        contextPool.register(1, compilerContextMock, OtherContext.class);

        assertThrows(ContextNotFoundException.class, () -> contextPool.get(2, OtherContext.class));
    }

    @Test
    public void rejectsCpuLookupFromAnUnconnectedPlugin() {
        contextPool.setComputer(connectedComputer(false));
        contextPool.register(1, cpuContextMock, CPUContext.class);

        assertThrows(ContextNotFoundException.class, () -> contextPool.get(2, CPUContext.class));
    }

    @Test
    public void rejectsMemoryLookupFromAnUnconnectedPlugin() {
        contextPool.setComputer(connectedComputer(false));
        contextPool.register(1, shortMemoryContextMock, MemoryContext.class);

        assertThrows(ContextNotFoundException.class, () -> contextPool.get(2, MemoryContext.class));
    }

    @Test
    public void rejectsDeviceLookupFromAnUnconnectedPlugin() {
        contextPool.setComputer(connectedComputer(false));
        contextPool.register(1, shortDeviceContextMock, DeviceContext.class);

        assertThrows(ContextNotFoundException.class, () -> contextPool.get(2, DeviceContext.class));
    }

    //

    @Test(expected = ContextNotFoundException.class)
    public void testCannotGetUnregisteredCPU() throws ContextNotFoundException {
        contextPool.get(0, CPUContext.class);
    }

    @Test(expected = ContextNotFoundException.class)
    public void testCannotGetUnregisteredCompiler() throws ContextNotFoundException {
        contextPool.get(0, OtherContext.class);
    }

    @SuppressWarnings("unchecked")
    @Test(expected = ContextNotFoundException.class)
    public void testCannotGetUnregisteredMemory() throws ContextNotFoundException {
        contextPool.get(0, MemoryContext.class);
    }

    @SuppressWarnings("unchecked")
    @Test(expected = ContextNotFoundException.class)
    public void testCannotGetUnregisteredDevice() throws ContextNotFoundException {
        contextPool.get(0, DeviceContext.class);
    }

    //

    @Test(expected = ContextNotFoundException.class)
    public void testGetWrongIndexCPU() throws Exception {
        contextPool.register(1, cpuContextMock, CPUContext.class);
        contextPool.get(0, CPUContext.class, 1);
    }

    @Test(expected = ContextNotFoundException.class)
    public void testGetWrongIndexCompiler() throws Exception {
        contextPool.register(1, compilerContextMock, OtherContext.class);
        contextPool.get(0, OtherContext.class, 1);
    }

    @SuppressWarnings("unchecked")
    @Test(expected = ContextNotFoundException.class)
    public void testGetWrongIndexMemory() throws Exception {
        contextPool.register(1, shortMemoryContextMock, MemoryContext.class);
        contextPool.get(0, MemoryContext.class, 1);
    }

    @SuppressWarnings("unchecked")
    @Test(expected = ContextNotFoundException.class)
    public void testGetWrongIndexDevice() throws Exception {
        contextPool.register(1, shortDeviceContextMock, DeviceContext.class);
        contextPool.get(0, DeviceContext.class, 1);
    }

    //

    @Test
    public void testRejectsUnregisteredSubinterface() throws Exception {
        TestOtherContext compilerContextMock = niceMock(TestOtherContext.class);

        contextPool.register(0, compilerContextMock, TestOtherContext.class);

        assertEquals(compilerContextMock, contextPool.get(1, TestOtherContext.class));
        assertThrows(ContextNotFoundException.class,
                () -> contextPool.get(1, DifferentTestOtherContext.class));
    }

    @Test
    public void sameShapeInterfacesHaveIndependentRegistrationAndRemoval() throws Exception {
        FirstContext first = mock(FirstContext.class);
        SecondContext second = mock(SecondContext.class);
        when(first.value()).thenReturn(1);
        when(second.value()).thenReturn(2);
        contextPool.register(0, first, FirstContext.class);
        assertThrows(ContextNotFoundException.class,
                () -> contextPool.get(emuStudioId, SecondContext.class, -1));
        contextPool.register(0, second, SecondContext.class);
        assertEquals(1, contextPool.get(emuStudioId, FirstContext.class, -1).value());
        assertEquals(2, contextPool.get(emuStudioId, SecondContext.class, -1).value());
        assertTrue(contextPool.unregister(0, FirstContext.class));
        assertEquals(2, contextPool.get(emuStudioId, SecondContext.class, -1).value());
    }

    interface FirstContext extends Context { int value(); }

    interface SecondContext extends Context { int value(); }

    @Test(expected = ContextNotFoundException.class)
    public void testCannotGetGeneralInterfaceWhenNotRegisteredCPU() throws Exception {
        TestCPUContext cpuContextMock = niceMock(TestCPUContext.class);
        contextPool.register(0, cpuContextMock, TestCPUContext.class);
        contextPool.get(1, CPUContext.class);
    }

    @Test(expected = ContextNotFoundException.class)
    public void testCannotGetGeneralInterfaceWhenNotRegisteredCompiler() throws Exception {
        TestOtherContext compilerContextMock = niceMock(TestOtherContext.class);
        contextPool.register(0, compilerContextMock, TestOtherContext.class);
        contextPool.get(1, OtherContext.class);
    }

    @SuppressWarnings("unchecked")
    @Test(expected = ContextNotFoundException.class)
    public void testCannotGetGeneralInterfaceWhenNotRegisteredMemory() throws Exception {
        TestMemoryContext shortMemoryContextMock = niceMock(TestMemoryContext.class);
        contextPool.register(0, shortMemoryContextMock, TestMemoryContext.class);
        contextPool.get(1, MemoryContext.class);
    }

    @SuppressWarnings("unchecked")
    @Test(expected = ContextNotFoundException.class)
    public void testCannotGetGeneralInterfaceWhenNotRegisteredDevice() throws Exception {
        TestDeviceContext shortDeviceContextMock = niceMock(TestDeviceContext.class);
        contextPool.register(0, shortDeviceContextMock, TestDeviceContext.class);
        contextPool.get(1, DeviceContext.class);
    }

    //

    @Test
    public void testRejectsUnregisteredMemorySpecialization() throws Exception {
        contextPool.register(0, shortMemoryContextMock, MemoryContext.class);
        assertThrows(ContextNotFoundException.class,
                () -> contextPool.get(1, GenericByteMemoryContext.class));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testRegisterWrongInterfaceCPU() throws Exception {
        contextPool.register(1, cpuContextMock, MemoryContext.class);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testRegisterWrongInterfaceMemory() throws Exception {
        contextPool.register(1, shortMemoryContextMock, CPUContext.class);
    }

    //

    @Test(expected = IllegalArgumentException.class)
    public void testRegisterWrongInterfaceCompiler() throws Exception {
        contextPool.register(1, compilerContextMock, CPUContext.class);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testRegisterWrongInterfaceDevice() throws Exception {
        contextPool.register(1, shortDeviceContextMock, CPUContext.class);
    }

    @Test
    public void testUnannotatedContextInterface() throws Exception {
        UnannotatedContext unannotatedContext = niceMock(UnannotatedContext.class);
        contextPool.register(0, unannotatedContext, UnannotatedContext.class);
        assertSame(unannotatedContext, contextPool.get(1, UnannotatedContext.class));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testRegisterNonInterface() {
        contextPool.register(0, new ContextClass(), ContextClass.class);
    }

    @Test(expected = NullPointerException.class)
    public void testGetNullCPU() throws Exception {
        contextPool.get(0, null);
    }

    //

    @Test(expected = NullPointerException.class)
    public void testGetNullCompiler() throws Exception {
        contextPool.get(1, null);
    }

    //

    @Test(expected = NullPointerException.class)
    public void testGetNullMemory() throws Exception {
        contextPool.get(2, null);
    }

    @Test(expected = NullPointerException.class)
    public void testGetNullDevice() throws Exception {
        contextPool.get(3, null);
    }

    @Test
    public void testUnregisterDifferentContextCPU() throws Exception {
        contextPool.register(0, cpuContextMock, CPUContext.class);
        assertFalse(contextPool.unregister(0, MemoryContext.class));
    }

    @Test
    public void testUnregisterDifferentContextMemory() throws Exception {
        contextPool.register(0, shortMemoryContextMock, MemoryContext.class);
        assertFalse(contextPool.unregister(0, CPUContext.class));
    }

    //

    @Test
    public void testUnregisterDifferentContextCompiler() throws Exception {
        contextPool.register(0, compilerContextMock, OtherContext.class);
        assertFalse(contextPool.unregister(0, CPUContext.class));
    }

    @Test
    public void testUnregisterDifferentContextDevice() throws Exception {
        contextPool.register(0, shortDeviceContextMock, DeviceContext.class);
        assertFalse(contextPool.unregister(0, CPUContext.class));
    }

    @Test
    public void testGetByEmuStudio() throws Exception {
        contextPool.setComputer(connectedComputer(false));
        contextPool.register(0, cpuContextMock, CPUContext.class);
        assertEquals(cpuContextMock, contextPool.get(emuStudioId, CPUContext.class));
    }


    private static <T> T niceMock(Class<T> type) {
        return mock(type);
    }

    private static PluginConnections connectedComputer(boolean connected) {
        return (pluginID, toPluginID) -> pluginID != toPluginID && connected;
    }

    interface TestOtherContext extends OtherContext {
        void testCompilerMethod();
    }

    interface DifferentTestOtherContext extends TestOtherContext {
    }

    interface TestCPUContext extends CPUContext {
        void testMethod();
    }

    interface TestMemoryContext extends MemoryContext<Short> {
        void testMemoryMethod();
    }

    interface TestDeviceContext extends DeviceContext<Short, Short> {
        void testDeviceMethod();
    }

    interface GenericByteMemoryContext extends MemoryContext<Byte> {
    }

    interface OtherContext extends Context {
    }

    interface UnannotatedContext extends Context {
    }

    static class ContextClass implements Context {
        @Override public String getName() { return "Test context"; }
    }
}
