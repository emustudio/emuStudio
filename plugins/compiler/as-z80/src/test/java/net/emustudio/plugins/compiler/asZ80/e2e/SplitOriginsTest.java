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
    public void orgSetsBothAddresses() throws Exception {
        String source = "org 0100h\ndw $";

        Path hex = compile(source);

        assertEquals(":020100000001FC", Files.readAllLines(hex).get(0));
        assertEquals((byte) 0x01, memoryStub.read(0x101).byteValue());
        assertEquals(Integer.valueOf(0x100), programLocation);
    }

    @Test
    public void dispKeepsPayloadContiguousAndEntRestoresTheAddress() throws Exception {
        String source = "org 20h\ndb 1\ndisp 0f000h\npayload: dw payload\nent\nresume: dw $";

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 1, 0x21, (byte) 0, 0x22, (byte) 0xF0,
                0x23, (byte) 0x23, 0x24, (byte) 0), output.getCode());
        assertEquals((byte) 0xF0, memoryStub.read(0x22).byteValue());
        assertEquals(Set.of("payload"), labelsAt(0x21));
        assertEquals(Set.of("resume"), labelsAt(0x23));
        assertEquals(Integer.valueOf(0x20), programLocation);
    }

    @Test
    public void ordinaryOrgCanUseAForwardConstant() throws Exception {
        String source = "org base + 2\ndw $\nbase equ 20h";

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x22, (byte) 0x22, 0x23, (byte) 0), output.getCode());
        assertEquals(Integer.valueOf(0x22), programLocation);
    }

    @Test
    public void dispCanUseTheAddressOfALabelAfterEnt() throws Exception {
        String source = "org 20h\ndisp resume\ndb 'A',$,'B'\nent\nresume: dw $";

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 'A', 0x21, (byte) 0x24, 0x22, (byte) 'B',
                0x23, (byte) 0x23, 0x24, (byte) 0), output.getCode());
        assertEquals(Set.of("resume"), labelsAt(0x23));
    }

    @Test
    public void sparseWritesKeepGapsAndPublishLatestSourceAtEveryOverlappedByte() throws Exception {
        String source = String.join("\n",
                "org 30h",
                "original: db 11h,22h,33h,44h",
                "org 40h",
                "disp 204h",
                "ds 2",
                "tail: dw $",
                "ent",
                "org 31h",
                "patch_bytes: db 55h,66h",
                "org 30h",
                "replacement: db 77h",
                "org 10h",
                "db 88h",
                "org 0");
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

        assertEquals(List.of(11), sourceLinesAt(0x30));
        assertEquals(List.of(9), sourceLinesAt(0x31));
        assertEquals(List.of(9), sourceLinesAt(0x32));
        assertEquals(List.of(2), sourceLinesAt(0x33));
        assertEquals(List.of(), sourceLinesAt(0x34));
        assertEquals(List.of(5), sourceLinesAt(0x41));
        assertEquals(Set.of("original", "replacement"), labelsAt(0x30));
        assertEquals(Set.of("patch_bytes"), labelsAt(0x31));
        assertEquals(Set.of("tail"), labelsAt(0x42));
        assertEquals(Set.of(), labelsAt(0x206));
    }

    @Test
    public void takenConditionalKeepsItsOriginAndBytesInSourceOrder() throws Exception {
        String source = String.join("\n",
                "if 1",
                "org 20h",
                "db 1",
                "endif",
                "org 20h",
                "db 2");

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 2), output.getCode());
        assertEquals((byte) 2, memoryStub.read(0x20).byteValue());
        assertEquals(List.of(6), sourceLinesAt(0x20));
    }

    @Test
    public void forwardConditionDeterminesWhetherLaterDispIsNested() throws Exception {
        String source = String.join("\n",
                "org 20h",
                "if enabled",
                "disp 100h",
                "endif",
                "if 0",
                "ent",
                "endif",
                "disp missing",
                "dw $",
                "ent",
                "enabled equ 1");

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 0, 0x21, (byte) 1), output.getCode());
    }

    @Test
    public void macroExpansionPreservesDisp() throws Exception {
        String source = String.join("\n",
                "relocate macro destination",
                "disp destination",
                "endm",
                "org 20h",
                "relocate 200h",
                "dw $",
                "ent",
                "dw $");

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 0, 0x21, (byte) 2, 0x22, (byte) 0x22, 0x23, (byte) 0), output.getCode());
        assertEquals(Integer.valueOf(0x20), programLocation);
    }

    @Test
    public void orgInsideDispWarnsAndNestedDispExpressionsAreIgnored() throws Exception {
        String source = String.join("\n",
                "org 20h",
                "disp 200h",
                "org $ + 100h",
                "disp missing",
                "disp 1 / 0",
                "disp -1",
                "dw $",
                "ent",
                "dw $");
        List<String> warnings = new ArrayList<>();
        compiler.addCompilerListener(message -> {
            if (message.getType() == CompilerMessage.Type.WARNING) {
                warnings.add(message.getMessage());
            }
        });

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 0, 0x21, (byte) 3, 0x22, (byte) 0x22, 0x23, (byte) 0), output.getCode());
        assertEquals(4, warnings.size());
        assertTrue(warnings.toString(), warnings.get(0).endsWith("ORG inside DISP changes only the logical address"));
        assertTrue(warnings.toString(), warnings.subList(1, 4).stream().allMatch(w -> w.endsWith("Nested DISP ignored")));
    }

    @Test
    public void entRequiresActiveDisplacement() throws IOException {
        assertRejected("disp 200h\nent\nent\ndb 1", "ENT without an active DISP");
    }

    @Test
    public void endOfSourceImplicitlyClosesDisplacement() throws Exception {
        String source = "disp '0'\ndw $";

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0, (byte) 0x30, 1, (byte) 0), output.getCode());
    }

    @Test
    public void endDirectiveImplicitlyClosesDisplacement() throws Exception {
        String source = "org 20h\ndisp 200h\ndw $\nend";

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 0, 0x21, (byte) 2), output.getCode());
    }

    @Test
    public void ffffCanBeEmittedAndAOnePastEndLabelCanMeasureLength() throws Exception {
        String source = String.join("\n",
                "org 0ffffh",
                "last_byte: db 0a5h",
                "past_end:",
                "org 20h",
                "dw past_end - last_byte");
        memoryStub.setMemory(new byte[0x10000]);

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 1, 0x21, (byte) 0, 0xFFFF, (byte) 0xA5), output.getCode());
        assertEquals((byte) 0xA5, memoryStub.read(0xFFFF).byteValue());
        assertEquals(Integer.valueOf(0x20), programLocation);
        assertEquals(List.of(2), sourceLinesAt(0xFFFF));
        assertEquals(Set.of("last_byte"), labelsAt(0xFFFF));
        assertEquals(Set.of(), labelsAt(0x10000));
    }

    @Test
    public void orgMustSetAnUnsigned16BitAddress() throws IOException {
        assertRejected("org -1\ndb 1", "Value is out of bounds");
        assertRejected("org 10000h\ndb 1", "Value is out of bounds");
    }

    @Test
    public void dispMustSetAnUnsigned16BitAddress() throws IOException {
        assertRejected("disp -1\ndb 1", "Value is out of bounds");
        assertRejected("disp 10000h\ndb 1", "Value is out of bounds");
    }

    @Test
    public void emittingPastTheLogicalAddressSpaceRejectsTheProgram() throws IOException {
        assertRejected("disp 0ffffh\ndb 1,2", "logical address space");
    }

    @Test
    public void reservingPastThePhysicalAddressSpaceRejectsTheProgram() throws IOException {
        assertRejected("org 0ffffh\ndisp 20h\nds 2", "physical address space");
    }

    @Test
    public void hexPlacesPayloadAtItsPhysicalAddress() throws Exception {
        String source = "org 8000h\ndisp 0f000h\njp 0f000h\nent\nnop";
        memoryStub.setMemory(new byte[0x10000]);

        Path hex = compile(source);

        assertEquals(":04800000C300F000C9", Files.readAllLines(hex).get(0));
    }

    @Test
    public void relativeBranchUsesLogicalDistanceWithinDisplacement() throws Exception {
        String source = "org 20h\ndisp 200h\njr target\norg 208h\ntarget: halt\nent";

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 0x18, 0x21, (byte) 6, 0x22, (byte) 0x76), output.getCode());
        assertEquals(Set.of("target"), labelsAt(0x22));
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
