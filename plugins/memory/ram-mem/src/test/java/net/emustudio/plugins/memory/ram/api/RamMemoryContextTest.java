/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ram.api;

import net.emustudio.plugins.memory.ram.MemoryContextImpl;
import net.emustudio.plugins.memory.ram.TestRamMemoryContextFactory;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InvalidClassException;
import java.io.ObjectOutputStream;
import java.util.*;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class RamMemoryContextTest {

    @Rule
    public TemporaryFolder tmpFolder = new TemporaryFolder();

    @Test
    public void testGetCellTypeClass() {
        MemoryContextImpl context = TestRamMemoryContextFactory.create();
        assertEquals(RamInstruction.class, context.getCellTypeClass());
    }

    @Test
    public void configuredInputsAreIsolatedAndReturnedAsAnImmutableList() {
        MemoryContextImpl context = TestRamMemoryContextFactory.create();
        RamValue value = createValue(42, "42");
        List<RamValue> configured = new ArrayList<>(List.of(value));
        context.setInputs(configured);
        configured.clear();
        List<RamValue> inputs = context.getInputs();
        assertEquals(List.of(value), inputs);
        assertThrows(UnsupportedOperationException.class, () -> inputs.add(value));
        context.setInputs(List.of());
        assertTrue(context.getInputs().isEmpty());
        assertEquals(List.of(value), inputs);
    }

    @Test
    public void testSerializeAndDeserialize() throws Exception {
        RamLabel label = createLabel(0, "start");
        File file = tmpFolder.newFile("test.bram");
        RamMemoryContext.serialize(file.toPath(), List.of(label), Map.of(), List.of());

        MemoryContextImpl context2 = TestRamMemoryContextFactory.create();
        context2.deserialize(file.getAbsolutePath());

        assertEquals(0, context2.getSize());
        assertEquals("start", context2.getLabel(0).get().getLabel());
        assertTrue(context2.getInputs().isEmpty());
    }

    @Test
    public void rejectsUnexpectedImageClassWithoutChangingMemory() throws Exception {
        MemoryContextImpl context = TestRamMemoryContextFactory.create();
        RamInstruction instruction = createNiceMock(RamInstruction.class);
        replay(instruction);
        context.write(7, instruction);
        context.setLabels(List.of(createLabel(7, "existing")));
        RamValue input = createValue(42, "42");
        context.setInputs(List.of(input));

        File file = tmpFolder.newFile("invalid.bram");
        try (ObjectOutputStream output = new ObjectOutputStream(new FileOutputStream(file))) {
            output.writeObject(Map.of(0, "incoming"));
            output.writeObject(List.of());
            output.writeObject(Map.of(0, new Date(0)));
        }

        assertThrows(InvalidClassException.class, () -> context.deserialize(file.getAbsolutePath()));
        assertSame(instruction, context.read(7));
        assertEquals("existing", context.getLabel(7).get().getLabel());
        assertEquals(List.of(input), context.getInputs());
    }

    @Test(expected = IOException.class)
    public void testSerializeToInvalidPathThrows() throws IOException {
        RamMemoryContext.serialize(java.nio.file.Path.of("/nonexistent/dir/file.bram"), List.of(), Map.of(), List.of());
    }

    private RamLabel createLabel(int address, String name) {
        RamLabel label = createNiceMock(RamLabel.class);
        expect(label.getAddress()).andReturn(address).anyTimes();
        expect(label.getLabel()).andReturn(name).anyTimes();
        replay(label);
        return label;
    }

    private RamValue createValue(int number, String repr) {
        RamValue value = createNiceMock(RamValue.class);
        expect(value.getNumberValue()).andReturn(number).anyTimes();
        expect(value.getStringRepresentation()).andReturn(repr).anyTimes();
        expect(value.getType()).andReturn(RamValue.Type.NUMBER).anyTimes();
        replay(value);
        return value;
    }

}
