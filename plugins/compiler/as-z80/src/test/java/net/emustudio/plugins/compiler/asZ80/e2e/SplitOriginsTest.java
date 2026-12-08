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
    public void orgUsesTheSameAddressForExpressionsAndLoading() throws Exception {
        String source = "org 0100h\ndw $";

        Path hexFile = compile(source);

        assertEquals(List.of(":020100000001FC", ":00000001FF"), Files.readAllLines(hexFile));
        assertEquals((byte) 0x01, memoryStub.read(0x101).byteValue());
        assertEquals(Integer.valueOf(0x100), programLocation);
    }

    @Test
    public void displacedPayloadLoadsBetweenThePrefixAndResumedAssembly() throws Exception {
        String source = String.join("\n",
                "org 20h",
                "db 1",
                "disp 0f000h",
                "payload: dw payload",
                "ent",
                "resume: dw $");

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
    public void dispResolvesAForwardLabelWithoutReorderingDataOperands() throws Exception {
        String source = String.join("\n",
                "org 20h",
                "disp resume",
                "db 'A', $, 'B'",
                "ent",
                "resume: dw $");

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 'A', 0x21, (byte) 0x24, 0x22, (byte) 'B',
                0x23, (byte) 0x23, 0x24, (byte) 0), output.getCode());
        assertEquals(Set.of("resume"), labelsAt(0x23));
    }

    @Test
    public void orgLeavesRamUntouchedInGapsButDsWritesZeros() throws Exception {
        String source = String.join("\n",
                "org 33h",
                "db 44h",
                "org 40h",
                "disp 204h",
                "ds 2",
                "tail: dw $",
                "ent");
        // Seed the gap and the reserved bytes so a skipped write differs from a zero write.
        memoryStub.write(0x34, (byte) 0xBB);
        memoryStub.write(0x40, (byte) 0xCC);
        memoryStub.write(0x41, (byte) 0xDD);

        IntelHEX output = IntelHEX.parse(compile(source));

        Map<Integer, Byte> expectedBytes = Map.of(0x33, (byte) 0x44,
                0x40, (byte) 0, 0x41, (byte) 0, 0x42, (byte) 6, 0x43, (byte) 2);
        assertEquals(expectedBytes, output.getCode());
        assertBytesInRam(expectedBytes);
        assertEquals((byte) 0xBB, memoryStub.read(0x34).byteValue());
        assertEquals(List.of(), sourceStatementsAt(source, 0x34));
        assertEquals(List.of("ds 2"), sourceStatementsAt(source, 0x41));
        assertEquals(Set.of("tail"), labelsAt(0x42));
        assertEquals(Set.of(), labelsAt(0x206));
    }

    @Test
    public void overlapsReplaceBytesAndSourceMappingsButKeepLabels() throws Exception {
        // Patch the middle and then the start of one statement, leaving its last byte intact.
        String source = String.join("\n",
                "org 30h",
                "original: db 11h, 22h, 33h, 44h",
                "org 31h",
                "patch_bytes: db 55h, 66h",
                "org 30h",
                "replacement: db 77h");

        IntelHEX output = IntelHEX.parse(compile(source));

        Map<Integer, Byte> expectedBytes = Map.of(
                0x30, (byte) 0x77, 0x31, (byte) 0x55, 0x32, (byte) 0x66, 0x33, (byte) 0x44);
        assertEquals(expectedBytes, output.getCode());
        assertBytesInRam(expectedBytes);
        assertEquals("Source at 0030h", List.of("replacement: db 77h"), sourceStatementsAt(source, 0x30));
        assertEquals("Source at 0031h", List.of("patch_bytes: db 55h, 66h"), sourceStatementsAt(source, 0x31));
        assertEquals("Source at 0032h", List.of("patch_bytes: db 55h, 66h"), sourceStatementsAt(source, 0x32));
        assertEquals("Source at 0033h", List.of("original: db 11h, 22h, 33h, 44h"), sourceStatementsAt(source, 0x33));
        assertEquals(Set.of("original", "replacement"), labelsAt(0x30));
        assertEquals(Set.of("patch_bytes"), labelsAt(0x31));
    }

    @Test
    public void executionStartsAtTheLowestAddressWithEmittedBytes() throws Exception {
        // The last ORG seeks below both sections without emitting a byte there.
        String source = String.join("\n", "org 30h", "db 44h", "org 10h", "db 88h", "org 0");
        memoryStub.write(0, (byte) 0xAA);

        IntelHEX output = IntelHEX.parse(compile(source));

        Map<Integer, Byte> expectedBytes = Map.of(0x10, (byte) 0x88, 0x30, (byte) 0x44);
        assertEquals(expectedBytes, output.getCode());
        assertBytesInRam(expectedBytes);
        assertEquals((byte) 0xAA, memoryStub.read(0).byteValue());
        assertEquals(Integer.valueOf(0x10), programLocation);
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
        assertEquals(List.of("db 2"), sourceStatementsAt(source, 0x20));
    }

    @Test
    public void forwardConditionMakesTheLaterDispNested() throws Exception {
        // Resolve the first IF before interpreting the DISP that refers to an undefined symbol.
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
    public void dispInAMacroUsesTheAddressPassedByTheCaller() throws Exception {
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
    public void orgInsideDispChangesOnlyTheLogicalAddressAndWarns() throws Exception {
        String source = String.join("\n",
                "org 20h",
                "disp 200h",
                "org $ + 100h",
                "dw $",
                "ent",
                "dw $");
        List<String> warnings = recordWarnings();

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 0, 0x21, (byte) 3, 0x22, (byte) 0x22, 0x23, (byte) 0), output.getCode());
        assertEquals(warnings.toString(), 1, warnings.size());
        assertTrue(warnings.toString(), warnings.get(0).endsWith("ORG inside DISP changes only the logical address"));
    }

    @Test
    public void nestedDispWarnsWithoutEvaluatingItsOperands() throws Exception {
        // These operands would fail if an inner DISP were evaluated.
        String source = String.join("\n",
                "org 20h",
                "disp 200h",
                "disp missing",
                "disp 1 / 0",
                "disp -1",
                "dw $",
                "ent",
                "dw $");
        List<String> warnings = recordWarnings();

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 0, 0x21, (byte) 2, 0x22, (byte) 0x22, 0x23, (byte) 0), output.getCode());
        assertEquals(warnings.toString(), 3, warnings.size());
        warnings.forEach(warning -> assertTrue(warning, warning.endsWith("Nested DISP ignored")));
    }

    @Test
    public void entRequiresActiveDisplacement() throws IOException {
        assertRejected("disp 200h\nent\nent\ndb 1", "ENT without an active DISP");
    }

    @Test
    public void acceptsEndOfSourceWhileDisplaced() throws Exception {
        String source = "disp '0'\ndw $";

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0, (byte) 0x30, 1, (byte) 0), output.getCode());
    }

    @Test
    public void acceptsEndDirectiveWhileDisplaced() throws Exception {
        String source = "org 20h\ndisp 200h\ndw $\nend";

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 0, 0x21, (byte) 2), output.getCode());
    }

    @Test
    public void labelPastLastAddressCanMeasureLengthAfterEmittingAtFFFF() throws Exception {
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
        assertEquals(List.of("last_byte: db 0a5h"), sourceStatementsAt(source, 0xFFFF));
        assertEquals(Set.of("last_byte"), labelsAt(0xFFFF));
        assertEquals(Set.of(), labelsAt(0x10000));
    }

    @Test
    public void orgRejectsNegativeOrigin() throws IOException {
        assertRejected("org -1\ndb 1", "Value is out of bounds");
    }

    @Test
    public void orgRejectsOriginAboveFFFF() throws IOException {
        assertRejected("org 10000h\ndb 1", "Value is out of bounds");
    }

    @Test
    public void dispRejectsNegativeOrigin() throws IOException {
        assertRejected("disp -1\ndb 1", "Value is out of bounds");
    }

    @Test
    public void dispRejectsOriginAboveFFFF() throws IOException {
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
    public void hexDataRecordUsesTheLoadAddressForDisplacedCode() throws Exception {
        String source = "org 8000h\ndisp 0f000h\njp 0f000h\nent\nnop";
        memoryStub.setMemory(new byte[0x10000]);

        Path hexFile = compile(source);

        assertEquals(List.of(":04800000C300F000C9", ":00000001FF"), Files.readAllLines(hexFile));
    }

    @Test
    public void relativeBranchUsesLogicalDistanceWithinDisplacement() throws Exception {
        // Move the target logically while loading it immediately after JR.
        String source = String.join("\n",
                "org 20h",
                "disp 200h",
                "jr target",
                "org 208h",
                "target: halt",
                "ent");

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 0x18, 0x21, (byte) 6, 0x22, (byte) 0x76), output.getCode());
        assertEquals(Set.of("target"), labelsAt(0x22));
    }

    private List<String> sourceStatementsAt(String source, int address) {
        List<String> lines = source.lines().collect(Collectors.toList());
        return annotations.at(address).stream()
                .filter(entry -> entry.kind.equals("source"))
                .map(entry -> lines.get(entry.source.line - 1))
                .collect(Collectors.toList());
    }

    private void assertBytesInRam(Map<Integer, Byte> expectedBytes) {
        expectedBytes.forEach((address, value) ->
                assertEquals(String.format("RAM at %04Xh", address), value, memoryStub.read(address)));
    }

    private List<String> recordWarnings() {
        List<String> warnings = new ArrayList<>();
        compiler.addCompilerListener(message -> {
            if (message.getType() == CompilerMessage.Type.WARNING) {
                warnings.add(message.getMessage());
            }
        });
        return warnings;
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

        assertTrue("Expected diagnostic '" + diagnostic + "' in " + errors,
                errors.stream().anyMatch(error -> error.contains(diagnostic)));
        assertFalse("Rejected code must not produce HEX", Files.exists(output));
        assertNull("Rejected code must not publish a start address", programLocation);
        assertTrue("Rejected code must not publish debugger mappings", annotations.all().isEmpty());
    }
}
