/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.e2e;

import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SplitOriginsTest extends AbstractCompilerTest {
    @Test
    public void orgAtStartChangesLogicalAddressOnly() throws Exception {
        String source = "org 200h\ndw $";

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0, (byte) 0, 1, (byte) 0x02), output.getCode());
        assertEquals((byte) 0x02, memoryStub.read(1).byteValue());
        assertEquals(Integer.valueOf(0), programLocation);
    }

    @Test
    public void orgAfterEmissionKeepsPayloadContiguousWithTheLoadedPrefix() throws Exception {
        String source = "db 1\norg 0f000h\npayload: dw payload";

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0, (byte) 1, 1, (byte) 0, 2, (byte) 0xF0), output.getCode());
        assertEquals((byte) 1, memoryStub.read(0).byteValue());
        assertEquals((byte) 0, memoryStub.read(1).byteValue());
        assertEquals((byte) 0xF0, memoryStub.read(2).byteValue());
        assertEquals(Set.of("payload"), labelsAt(1));
        assertEquals(Integer.valueOf(0), programLocation);
    }

    @Test
    public void lorgAtStartChangesPhysicalAddressOnly() throws Exception {
        String source = "lorg '0'\ndw $";
        memoryStub.write(0x30, (byte) 0xAA);
        memoryStub.write(0x31, (byte) 0xAA);

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x30, (byte) 0, 0x31, (byte) 0), output.getCode());
        assertEquals((byte) 0, memoryStub.read(0x30).byteValue());
        assertEquals((byte) 0, memoryStub.read(0x31).byteValue());
        assertEquals(Integer.valueOf(0x30), programLocation);
    }

    @Test
    public void physicalOriginCanReferenceAForwardLogicalLabel() throws Exception {
        String source = "lorg target + 40h\ndb $\ntarget: dw target";

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x41, (byte) 0, 0x42, (byte) 1, 0x43, (byte) 0), output.getCode());
        assertEquals((byte) 1, memoryStub.read(0x42).byteValue());
        assertEquals(Set.of("target"), labelsAt(0x42));
        assertEquals(Integer.valueOf(0x41), programLocation);
    }

    @Test
    public void sparseWritesKeepGapsAndPublishLatestSourceAtEveryOverlappedByte() throws Exception {
        String source = String.join("\n",
                "lorg 30h",
                "org 200h",
                "original: db 11h,22h,33h,44h",
                "lorg 40h",
                "ds 2",
                "tail: dw $",
                "lorg 31h",
                "patch_bytes: db 55h,66h",
                "lorg 30h",
                "replacement: db 77h",
                "lorg 10h",
                "db 88h",
                "lorg 0");
        Map<Integer, Byte> expected = Map.of(0x10, (byte) 0x88, 0x30, (byte) 0x77, 0x31, (byte) 0x55,
                0x32, (byte) 0x66, 0x33, (byte) 0x44, 0x40, (byte) 0, 0x41, (byte) 0,
                0x42, (byte) 6, 0x43, (byte) 2);
        memoryStub.write(0, (byte) 0xAA);
        memoryStub.write(0x34, (byte) 0xBB);
        memoryStub.write(0x40, (byte) 0xCC);
        memoryStub.write(0x41, (byte) 0xDD);

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(expected, output.getCode());
        expected.forEach((address, value) -> assertEquals("RAM at " + address, value, memoryStub.read(address)));
        assertEquals((byte) 0xAA, memoryStub.read(0).byteValue());
        assertEquals((byte) 0xBB, memoryStub.read(0x34).byteValue());
        assertEquals(Integer.valueOf(0x10), programLocation);

        assertEquals(List.of(10), sourceLinesAt(0x30));
        assertEquals(List.of(8), sourceLinesAt(0x31));
        assertEquals(List.of(8), sourceLinesAt(0x32));
        assertEquals(List.of(3), sourceLinesAt(0x33));
        assertEquals(List.of(), sourceLinesAt(0x34));
        assertEquals(List.of(5), sourceLinesAt(0x41));
        assertEquals(Set.of("original", "replacement"), labelsAt(0x30));
        assertEquals(Set.of("patch_bytes"), labelsAt(0x31));
        assertEquals(Set.of("tail"), labelsAt(0x42));
        assertEquals(Set.of(), labelsAt(0x200));
    }

    @Test
    public void takenConditionalKeepsItsOriginAndBytesInSourceOrder() throws Exception {
        String source = String.join("\n",
                "if 1",
                "lorg 20h",
                "db 1",
                "endif",
                "lorg 20h",
                "db 2");

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 2), output.getCode());
        assertEquals((byte) 2, memoryStub.read(0x20).byteValue());
        assertEquals(List.of(6), sourceLinesAt(0x20));
    }

    @Test
    public void macroExpansionPreservesTheLoadOriginDirective() throws Exception {
        String source = String.join("\n",
                "load_at macro destination",
                "lorg destination",
                "endm",
                "org 200h",
                "load_at 20h",
                "dw $");

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 0, 0x21, (byte) 2), output.getCode());
        assertEquals(Integer.valueOf(0x20), programLocation);
    }

    @Test
    public void ffffCanBeEmittedAndAOnePastEndLabelCanMeasureLength() throws Exception {
        String source = String.join("\n",
                "org 0ffffh",
                "lorg 0ffffh",
                "last_byte: db 0a5h",
                "past_end:",
                "org 0",
                "lorg 20h",
                "dw past_end - last_byte");
        memoryStub.setMemory(new byte[0x10000]);

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 1, 0x21, (byte) 0, 0xFFFF, (byte) 0xA5), output.getCode());
        assertEquals((byte) 0xA5, memoryStub.read(0xFFFF).byteValue());
        assertEquals(Integer.valueOf(0x20), programLocation);
        assertEquals(List.of(3), sourceLinesAt(0xFFFF));
        assertEquals(Set.of("last_byte"), labelsAt(0xFFFF));
        assertEquals(Set.of(), labelsAt(0x10000));
    }

    @Test
    public void logicalOriginMustBeAnUnsigned16BitAddress() throws IOException {
        assertRejected("org -1\ndb 1", "Value is out of bounds");
        assertRejected("org 10000h\ndb 1", "Value is out of bounds");
    }

    @Test
    public void physicalOriginMustBeAnUnsigned16BitAddress() throws IOException {
        assertRejected("lorg -1\ndb 1", "Value is out of bounds");
        assertRejected("lorg 10000h\ndb 1", "Value is out of bounds");
    }

    @Test
    public void emittingPastTheLogicalAddressSpaceRejectsTheProgram() throws IOException {
        assertRejected("org 0ffffh\ndb 1,2", "logical address space");
    }

    @Test
    public void reservingPastThePhysicalAddressSpaceRejectsTheProgram() throws IOException {
        assertRejected("lorg 0ffffh\nds 2", "physical address space");
    }

    @Test
    public void relativeDisplacementUsesLogicalAddressesAcrossPhysicalGap() throws Exception {
        String source = "org 200h\nlorg 20h\njr target\nlorg 100h\ntarget: halt";

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 0x18, 0x21, (byte) 0, 0x100, (byte) 0x76), output.getCode());
        assertEquals((byte) 0, memoryStub.read(0x21).byteValue());
        assertEquals((byte) 0x76, memoryStub.read(0x100).byteValue());
        assertEquals(Set.of("target"), labelsAt(0x100));
    }

    private List<Integer> sourceLinesAt(int address) {
        return annotations.at(address).stream().filter(entry -> entry.kind.equals("source"))
                .map(entry -> entry.source.line).collect(Collectors.toList());
    }

    private Set<String> labelsAt(int address) {
        return annotations.at(address).stream().filter(entry -> entry.kind.equals("label"))
                .map(entry -> entry.text).collect(Collectors.toSet());
    }

    private void assertRejected(String input, String diagnostic) throws IOException {
        Path source = folder.newFile().toPath();
        Files.writeString(source, input);
        Path output = folder.newFolder().toPath().resolve("output.hex");
        List<String> errors = new ArrayList<>();
        compiler.addCompilerListener(message -> {
            if (message.getType() == CompilerMessage.Type.ERROR) {
                errors.add(message.getFormattedMessage());
            }
        });

        compiler.compile(source, Optional.of(output));

        assertTrue(errors.toString(), errors.stream().anyMatch(error -> error.contains(diagnostic)));
        assertFalse(Files.exists(output));
        assertNull(programLocation);
        assertTrue(annotations.all().isEmpty());
    }
}
