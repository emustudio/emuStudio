/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.rasp;

import net.emustudio.plugins.memory.rasp.api.RaspLabel;
import net.emustudio.programs.RaspProgram;
import org.junit.*;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.InvalidClassException;
import java.io.ObjectOutputStream;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.easymock.EasyMock.createNiceMock;
import static org.easymock.EasyMock.replay;
import static org.junit.Assert.*;

public class MemoryContextImplTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    private MemoryContextImpl context;

    @Before
    public void setUp() {
        context = new MemoryContextImpl();
    }

    @After
    public void tearDown() {
        context.destroy();
    }

    @Test
    public void metadataAndDefaults() {
        assertEquals(Integer.class, context.getCellTypeClass());
        assertEquals(0, context.getSize());
        assertEquals(Integer.valueOf(0), context.read(0));
        assertEquals(Integer.valueOf(0), context.read(100));
        assertFalse(context.getLabel(99).isPresent());
    }

    @Test
    public void sizeReflectsLoadedExtentAcrossSparseLoadAndClear() {
        assertEquals(0, context.getSize());
        context.write(Integer.MAX_VALUE - 1, 42);
        assertEquals(Integer.MAX_VALUE - 1, context.getSize());
        assertEquals(Integer.valueOf(42), context.read(Integer.MAX_VALUE - 1));
        context.clear();
        assertEquals(0, context.getSize());
    }

    @Test
    public void readWriteAndBulkAccess() {
        context.write(0, 100);
        context.write(1, 200);
        context.write(2, 300);
        context.write(5, 10);
        context.write(5, 20);
        context.write(10, 42);
        assertArrayEquals(new Integer[]{100, 200, 300}, context.read(0, 3));
        assertEquals(Integer.valueOf(20), context.read(5));
        assertEquals(Integer.valueOf(42), context.read(10));
        assertEquals(10, context.getSize());
        context.write(0, new Integer[]{10, 20, 30}, 2);
        assertArrayEquals(new Integer[]{10, 20, 300}, context.read(0, 3));
        context.write(5, new Integer[]{7, 8}, 2);
        assertArrayEquals(new Integer[]{7, 8, 0}, context.read(5, 3));
    }

    @Test
    public void clearResetsMemoryLabelsAndInputs() {
        context.write(0, 100);
        context.write(10, 200);
        context.setLabels(List.of(label(0, "START")));
        context.setInputs(List.of(1, 2, 3));
        context.clear();
        assertEquals(0, context.getSize());
        assertEquals(Integer.valueOf(0), context.read(0));
        assertEquals(Integer.valueOf(0), context.read(10));
        assertFalse(context.getLabel(0).isPresent());
        assertTrue(context.getInputs().isEmpty());
    }

    @Test
    public void labelsAreReplacedAndConfiguredInputsAreIsolated() {
        context.write(0, 100);
        context.setLabels(List.of(label(0, "FIRST")));
        context.setInputs(List.of(1, 2));
        List<Integer> inputs = context.getInputs();
        context.write(0, 999);
        context.setLabels(List.of(label(1, "SECOND")));
        context.setInputs(List.of(3, 4, 5));
        assertEquals(Integer.valueOf(999), context.read(0));
        assertEquals(List.of(1, 2), inputs);
        assertThrows(UnsupportedOperationException.class, () -> inputs.add(9));
        assertFalse(context.getLabel(0).isPresent());
        assertEquals("SECOND", context.getLabel(1).get().getLabel());
        assertEquals(List.of(3, 4, 5), context.getInputs());
    }

    @Test
    public void serializeRoundTripReplacesPreviousState() throws Exception {
        context.write(100, 888);
        context.setLabels(List.of(label(100, "OLD")));
        context.setInputs(List.of(9));
        File file = tmp.newFile("memory.rasp");
        new RaspProgram(Map.of(0, 1, 1, 15, 2, 100), Map.of(0, "START", 2, "DATA"),
                List.of(42, 43), 99).write(file.toPath());
        AtomicInteger programLocation = new AtomicInteger(-1);

        context.deserialize(file.getAbsolutePath(), programLocation::set);

        assertEquals(99, programLocation.get());
        assertArrayEquals(new Integer[]{1, 15, 100}, context.read(0, 3));
        assertEquals("START", context.getLabel(0).get().getLabel());
        assertEquals("DATA", context.getLabel(2).get().getLabel());
        assertFalse(context.getLabel(100).isPresent());
        assertEquals(Integer.valueOf(0), context.read(100));
        assertEquals(List.of(42, 43), context.getInputs());
    }

    @Test
    public void loadsSparseWordsLabelsAndInputsFromProgram() {
        context.write(4, 17);
        context.setLabels(List.of(label(4, "OLD")));
        context.setInputs(List.of(23));
        var program = new RaspProgram(Map.of(20, 1, 21, 100), Map.of(20, "START"),
                List.of(42, 43), 20);

        context.replaceProgram(program);

        assertEquals(Integer.valueOf(0), context.read(4));
        assertTrue(context.getLabel(4).isEmpty());
        assertArrayEquals(new Integer[]{1, 100}, context.read(20, 2));
        assertEquals("START", context.getLabel(20).orElseThrow().getLabel());
        assertEquals(List.of(42, 43), context.getInputs());
    }

    @Test
    public void rejectsUnexpectedImageClassWithoutChangingMemoryOrProgramLocation() throws Exception {
        context.write(7, 42);
        context.setLabels(List.of(label(7, "EXISTING")));
        context.setInputs(List.of(9));
        File file = tmp.newFile("invalid.rasp");
        try (ObjectOutputStream output = new ObjectOutputStream(new FileOutputStream(file))) {
            output.writeObject(99);
            output.writeObject(Map.of(0, "INCOMING"));
            output.writeObject(List.of(1));
            output.writeObject(Map.of(0, new Date(0)));
        }

        AtomicInteger programLocation = new AtomicInteger(7);
        assertThrows(InvalidClassException.class,
                () -> context.deserialize(file.getAbsolutePath(), programLocation::set));
        assertEquals(Integer.valueOf(42), context.read(7));
        assertEquals("EXISTING", context.getLabel(7).get().getLabel());
        assertEquals(List.of(9), context.getInputs());
        assertEquals(7, programLocation.get());
    }

    @Test(expected = FileNotFoundException.class)
    public void deserializeMissingFileFails() throws Exception {
        context.deserialize("/nonexistent/file.rasp", i -> {
        });
    }

    @Test
    public void instructionMetadataMatchesDisassembler() {
        assertTrue(context.isInstruction(1));
        assertTrue(context.isInstruction(15));
        assertTrue(context.isInstruction(18));
        assertFalse(context.isInstruction(0));
        assertFalse(context.isInstruction(19));
        assertFalse(context.isInstruction(-1));
        assertEquals(Optional.of("READ"), context.disassembleMnemo(1));
        assertEquals(Optional.of("JMP"), context.disassembleMnemo(15));
        assertEquals(Optional.of("HALT"), context.disassembleMnemo(18));
        assertEquals(Optional.empty(), context.disassembleMnemo(0));
        assertEquals(Optional.empty(), context.disassembleMnemo(100));
    }

    private static RaspLabel label(int address, String name) {
        return new RaspLabel() {
            @Override
            public int getAddress() {
                return address;
            }

            @Override
            public String getLabel() {
                return name;
            }
        };
    }
}
