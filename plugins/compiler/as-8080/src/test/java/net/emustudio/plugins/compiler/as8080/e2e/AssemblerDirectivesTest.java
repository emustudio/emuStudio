/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.e2e;

import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.Token;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

public class AssemblerDirectivesTest extends AbstractCompilerTest {
    private final List<CompilerMessage> errors = new ArrayList<>();

    @Before
    public void captureErrors() {
        compiler.addCompilerListener(message -> {
            if (message.getType() == CompilerMessage.Type.ERROR) {
                errors.add(message);
            }
        });
    }

    @Test
    public void resolvedAssertionsAcceptAnyNonzeroValueAndEmitNothing() throws IOException {
        String source = lines("assert -7", "assert later = 1", "db 0FFh", "later: nop", "end");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(255, 0), unsignedBytes(code));
        assertEquals(3, annotations.at(0).get(0).source.line);
    }

    @Test
    public void failedAssertionUsesItsMessageAndPosition() throws IOException {
        Path input = folder.newFile("assertions.asm").toPath();
        String source = lines("db 1", "  assert $ = 0, \"Unexpected address\"");

        CompilerMessage error = failAssembly(input, source);

        assertEquals("Unexpected address", error.getMessage());
        assertEquals(input.toString(), error.getPosition().orElseThrow().fileName);
        assertEquals(2, error.getPosition().orElseThrow().line);
        assertEquals(2, error.getPosition().orElseThrow().column);
    }

    @Test
    public void failedAssertionHasADefaultMessage() throws IOException {
        CompilerMessage error = failAssembly(folder.newFile().toPath(), lines("assert 0"));

        assertEquals("Assertion failed", error.getMessage());
    }

    @Test
    public void unresolvedAssertionReportsTheExpression() throws IOException {
        CompilerMessage error = failAssembly(folder.newFile().toPath(), lines("  assert missing"));

        assertTrue(error.getMessage(), error.getMessage().contains("Ambiguous expression"));
        assertEquals(9, error.getPosition().orElseThrow().column);
    }

    @Test
    public void alignmentAndStorageFillTheirExactRanges() throws IOException {
        String source = lines("org 23", "align 10, 0xAA", "align 10, 0xBB",
                "ds 3, -1", "ds 2", "align 8", "ds 1, 'X'", "db 0x17");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(Integer.valueOf(23), code.firstKey());
        assertEquals(List.of(170, 170, 170, 170, 170, 170, 170, 255, 255, 255,
                0, 0, 0, 0, 0, 0, 0, 88, 23), unsignedBytes(code));
        assertEquals(2, annotations.at(29).get(0).source.line);
        assertEquals(4, annotations.at(30).get(0).source.line);
        assertEquals(6, annotations.at(39).get(0).source.line);
    }

    @Test
    public void invalidBoundarySizeAndFillAreSourceErrors() throws IOException {
        Map<String, String> invalidStatements = Map.of(
                "align 0", "positive", "align -3", "positive", "ds -1", "nonnegative",
                "ds 1, -129", "out of bounds", "align 3, 256", "out of bounds",
                "ds 1, 'Ā'", "out of bounds", "align 3, 'AB'", "single byte", "ds 1, ''", "single byte");

        for (Map.Entry<String, String> statement : invalidStatements.entrySet()) {
            CompilerMessage error = failAssembly(folder.newFile().toPath(), lines("org 1", statement.getKey()));

            assertTrue(statement.getKey() + " produced " + error, error.getMessage().contains(statement.getValue()));
            assertEquals(2, error.getPosition().orElseThrow().line);
        }
    }

    @Test
    public void incbinUsesTheContainingSourceFileAndPreservesRawBytes() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Path first = Files.createDirectory(input.resolveSibling("one")).resolve("part.inc");
        Path second = Files.createDirectory(first.resolveSibling("two")).resolve("data.inc");
        Files.writeString(first, lines("include \"two/data.inc\""));
        Files.writeString(second, lines("incbin \"bytes.bin\""));
        Files.write(second.resolveSibling("bytes.bin"), new byte[]{(byte) 255, 0, 10, (byte) 128});
        Files.write(input.resolveSibling("bytes.bin"), new byte[]{99});

        NavigableMap<Integer, Byte> code = assemble(input, lines("org 5", "include \"one/part.inc\"", "db 42"));

        assertEquals(Integer.valueOf(5), code.firstKey());
        assertEquals(List.of(255, 0, 10, 128, 42), unsignedBytes(code));
        assertEquals(second.toString(), annotations.at(8).get(0).source.fileName);
        assertEquals(1, annotations.at(8).get(0).source.line);
    }

    @Test
    public void missingActiveBinaryReportsTheDirectiveSourceFile() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Path include = input.resolveSibling("part.inc");
        Files.writeString(include, lines("", "  incbin \"missing.bin\""));

        CompilerMessage error = failAssembly(input, lines("include \"part.inc\""));

        assertTrue(error.getMessage(), error.getMessage().contains("Could not read file"));
        SourceCodePosition position = error.getPosition().orElseThrow();
        assertEquals(include.toString(), position.fileName);
        assertEquals(2, position.line);
        assertEquals(2, position.column);
    }

    @Test
    public void inactiveBlocksAndUnusedMacrosSkipAssertionsAndBinaryReads() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Files.writeString(input.resolveSibling("inactive.inc"), lines("assert 0", "incbin \"missing.bin\""));
        String source = lines("unused macro", "assert 0", "incbin \"missing.bin\"", "endm",
                "if 0", "assert 0", "incbin \"missing.bin\"", "endif",
                "repeat 0", "include \"inactive.inc\"", "assert missing", "endrep", "db 7");

        NavigableMap<Integer, Byte> code = assemble(input, source);

        assertEquals(List.of(7), unsignedBytes(code));
    }

    @Test
    public void textIncludeStillParsesInsideAZeroCountRepeat() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Path include = input.resolveSibling("part.inc");
        Files.writeString(include, lines("align ,"));

        CompilerMessage error = failAssembly(input, lines("repeat 0", "include \"part.inc\"", "endrep"));

        assertEquals(include.toString(), error.getPosition().orElseThrow().fileName);
        assertEquals(1, error.getPosition().orElseThrow().line);
    }

    @Test
    public void forwardLayoutOperandsCanUseAnIndependentOrigin() throws IOException {
        String source = lines("org 23", "align boundary, marker", "ds amount, 0xAA",
                "rept times", "db {#}", "endrep", "assert target = 64", "org 64", "target: db 0x76",
                "boundary equ 10", "marker equ 0x55", "amount equ target / 32", "times equ 2");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(85, 85, 85, 85, 85, 85, 85, 170, 170, 0, 1, 118), unsignedBytes(code));
        assertEquals(Integer.valueOf(23), code.firstKey());
        assertEquals(Integer.valueOf(64), code.lastKey());
        assertEquals(2, annotations.at(29).get(0).source.line);
        assertEquals(5, annotations.at(33).get(0).source.line);
    }

    @Test
    public void compoundLayoutOperandUsesTheFirstForwardMutableAssignment() throws IOException {
        String source = lines("ds count + 0, 7", "count var 1", "count var 2", "db 9");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(7, 9), unsignedBytes(code));
    }

    @Test
    public void deferredRepeatUsesTheFirstOnlyForForwardMutableReferences() throws IOException {
        String source = lines("rept times", "db value", "endrep",
                "value var initial", "value var 2", "db value", "times equ 1", "initial equ 1");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(1, 2), unsignedBytes(code));
    }

    @Test
    public void circularLayoutIsRejectedEvenWhenNumericalIterationWouldConverge() throws IOException {
        for (String size : List.of("finish", "(finish / 2) + 1")) {
            String source = lines("ds " + size, "finish: nop");

            failAssembly(folder.newFile().toPath(), source);

            assertTrue(errors.toString(), errors.stream().anyMatch(error ->
                    error.getMessage().contains("Ambiguous expression")
                            && error.getPosition().orElseThrow().line == 1));
        }
    }

    @Test
    public void repeatUsesTheRealAddressAndTheInnermostIndex() throws IOException {
        String source = lines("emitbyte macro value", "db value", "endm",
                "emitseries macro count", "rept count", "emitbyte {#}", "endrep", "endm",
                "org 10", "repeat 3", "emitbyte {#}", "rept {#}", "db $", "endrep",
                "if ($ = 13) & ({#} = 1)", "db 0xEE", "endif", "endrep", "emitseries 3");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(Integer.valueOf(10), code.firstKey());
        assertEquals(List.of(0, 1, 12, 238, 2, 15, 16, 0, 1, 2), unsignedBytes(code));
        assertEquals(2, annotations.at(14).get(0).source.line);
        assertEquals(13, annotations.at(16).get(0).source.line);
    }

    @Test
    public void repeatedOperandsCanReferenceALabelAfterTheirFixedSizeOutput() throws IOException {
        String source = lines("rept 2", "assert finish = 2", "db finish", "endrep", "finish: nop");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(2, 2, 0), unsignedBytes(code));
        assertEquals(3, annotations.at(1).get(0).source.line);
    }

    @Test
    public void indexOnlyBelongsToTheLexicalRepeatBody() throws IOException {
        String source = lines("emitbyte macro", "db {#}", "endm", "repeat 1", "emitbyte", "endrep");

        CompilerMessage error = failAssembly(folder.newFile().toPath(), source);

        assertTrue(error.getMessage(), error.getMessage().contains("inside a repeat body"));
        assertEquals(2, error.getPosition().orElseThrow().line);
    }

    @Test
    public void repeatRejectsDeclarationsAndOriginChanges() throws IOException {
        for (String statement : List.of("label: nop", "value equ 1", "value var 1", "value set 1",
                "subroutine macro\nendm", "org 1")) {
            CompilerMessage error = failAssembly(folder.newFile().toPath(), lines("repeat 1", statement, "endrep"));

            assertTrue(statement + " produced " + error, error.getMessage().contains("inside a repeat"));
            assertEquals(2, error.getPosition().orElseThrow().line);
        }
    }

    @Test
    public void repeatRejectsAnOriginInAnIncludedFileEvenWhenInactive() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Path include = input.resolveSibling("part.inc");
        Files.writeString(include, lines("org 1"));

        CompilerMessage error = failAssembly(input, lines("repeat 0", "include \"part.inc\"", "endrep"));

        assertTrue(error.getMessage(), error.getMessage().contains("ORG cannot appear inside a repeat"));
        assertEquals(include.toString(), error.getPosition().orElseThrow().fileName);
    }

    @Test
    public void repeatRejectsANestedMacroDeclarationThroughATransitiveCall() throws IOException {
        String source = lines("leaf macro", "nested macro", "endm", "endm", "wrapper macro", "leaf", "endm",
                "repeat 1", "wrapper", "endrep");

        CompilerMessage error = failAssembly(folder.newFile().toPath(), source);

        assertTrue(error.getMessage(), error.getMessage().contains("Macro definitions cannot appear inside a repeat"));
        assertEquals(2, error.getPosition().orElseThrow().line);
    }

    @Test
    public void negativeRepeatCountAndEndInsideRepeatAreRejected() throws IOException {
        CompilerMessage negative = failAssembly(folder.newFile().toPath(), lines("repeat -1", "db 0", "endrep"));
        CompilerMessage nestedEnd = failAssembly(folder.newFile().toPath(), lines("repeat 1", "end", "endrep"));

        assertTrue(negative.getMessage(), negative.getMessage().contains("nonnegative"));
        assertEquals(1, negative.getPosition().orElseThrow().line);
        assertEquals(2, nestedEnd.getPosition().orElseThrow().line);
    }

    @Test
    public void storageCanFillTheWholeAddressSpaceAndOriginCanOverwriteTheLastByte() throws IOException {
        memoryStub.setMemory(new short[65536]);
        String source = lines("ds 65536, 0x81", "assert $ = 0x10000", "org 0xFFFF", "db 0x42");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(65536, code.size());
        assertEquals(Integer.valueOf(0), code.firstKey());
        assertEquals(Integer.valueOf(0xFFFF), code.lastKey());
        assertEquals(Byte.valueOf((byte) 0x81), code.get(0xFFFE));
        assertEquals(Byte.valueOf((byte) 0x42), code.lastEntry().getValue());
    }

    @Test
    public void mutableAssignmentAfterTheLastByteDoesNotEmitData() throws IOException {
        memoryStub.setMemory(new short[65536]);
        String source = lines("org 0xFFFE", "db 1", "align 65536", "value var 1024", "assert value = 1024");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(Integer.valueOf(0xFFFE), code.firstKey());
        assertEquals(Integer.valueOf(0xFFFF), code.lastKey());
        assertEquals(List.of(1, 0), unsignedBytes(code));
        assertEquals(3, annotations.at(0xFFFF).get(0).source.line);
    }

    @Test
    public void emittedSpansCannotWrapPastTheLastAddress() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Files.write(input.resolveSibling("bytes.bin"), new byte[]{1, 2});

        for (String statement : List.of("ds 2", "align 10", "db 1, 2", "dw 1",
                "jmp 0", "incbin \"bytes.bin\"", "repeat 2\n  db 1\nendrep")) {
            CompilerMessage error = failAssembly(input, lines("org 0xFFFF", statement));

            assertTrue(statement + " produced " + error, error.getMessage().contains("address 0xFFFF"));
            assertTrue(error.getPosition().orElseThrow().line >= 2);
        }
    }

    @Test
    public void repeatedEmptyDirectivesHaveNoSourceSpansAlongsideEmittedBytes() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Files.createFile(input.resolveSibling("empty.bin"));
        String source = lines("emitbyte macro", "ds 0", "align 1", "incbin \"empty.bin\"",
                "db 0x55", "endm", "repeat 3", "emitbyte", "endrep");

        NavigableMap<Integer, Byte> code = assemble(input, source);

        assertEquals(List.of(85, 85, 85), unsignedBytes(code));
        assertEquals(List.of(5, 5, 5), annotations.all().stream()
                .map(entry -> entry.source.line).collect(Collectors.toList()));
    }

    @Test
    public void zeroByteRepeatedStorageStillChecksItsFill() throws IOException {
        String source = lines("repeat 1", "ds 0, missing", "db 0x55", "endrep");

        CompilerMessage error = failAssembly(folder.newFile().toPath(), source);

        assertTrue(error.getMessage(), error.getMessage().contains("Ambiguous expression"));
        assertEquals(2, error.getPosition().orElseThrow().line);
    }

    @Test
    public void zeroByteIterationsUseAFreshBudgetOnEveryLayoutPass() throws IOException {
        String source = lines("repeat 99999", "assert 1", "endrep",
                "repeat remaining", "repeat 0", "assert 0", "endrep", "endrep", "remaining equ 1", "db 7");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(7), unsignedBytes(code));
    }

    @Test
    public void nestedZeroByteIterationsShareTheSameBudget() throws IOException {
        String source = lines("repeat 2", "rept 50000", "assert 1", "endrep", "endrep");

        CompilerMessage error = failAssembly(folder.newFile().toPath(), source);

        assertTrue(error.getMessage(), error.getMessage().contains("Repeat iteration limit exceeded"));
        assertEquals(2, error.getPosition().orElseThrow().line);
    }

    @Test
    public void editorClassifiesTheDirectivesAndRepeatIndex() {
        String source = lines("REPEAT 2", "ASSERT {#}", "ALIGN 10", "DS 1, 0", "INCBIN \"payload.bin\"", "ENDREP");
        Map<String, Integer> expected = Map.of("REPEAT", Token.BLOCK_START, "ASSERT", Token.PREPROCESSOR,
                "ALIGN", Token.PREPROCESSOR, "DS", Token.PREPROCESSOR, "INCBIN", Token.PREPROCESSOR,
                "{#}", Token.LITERAL, "ENDREP", Token.BLOCK_END);

        List<Token> tokens = compiler.createLexer().analyze(source);

        for (Map.Entry<String, Integer> token : expected.entrySet()) {
            assertTrue(token.getKey(), tokens.stream().anyMatch(actual ->
                    token.getKey().equals(actual.getText()) && token.getValue() == actual.getType()));
        }
        assertFalse(tokens.stream().anyMatch(token -> token.getType() == Token.INCLUDE_PATH));
    }

    private NavigableMap<Integer, Byte> assemble(String source) throws IOException {
        return assemble(folder.newFile().toPath(), source);
    }

    private NavigableMap<Integer, Byte> assemble(Path input, String source) throws IOException {
        Path output = compileAt(input, source);
        assertTrue(errors.toString(), errors.isEmpty());
        return IntelHEX.parse(output).getCode();
    }

    private CompilerMessage failAssembly(Path input, String source) throws IOException {
        Path output = compileAt(input, source);
        assertFalse("Unexpected Intel HEX output", Files.exists(output));
        return errors.stream().findFirst().orElseThrow(() -> new AssertionError("Expected a compiler error"));
    }

    private Path compileAt(Path input, String source) throws IOException {
        errors.clear();
        Files.writeString(input, source);
        Path output = input.resolveSibling(input.getFileName() + ".hex");
        compiler.compile(input, Optional.of(output));
        return output;
    }

    private static String lines(String... source) {
        return String.join("\n", source) + "\n";
    }

    private static List<Integer> unsignedBytes(NavigableMap<Integer, Byte> code) {
        return code.values().stream().map(Byte::toUnsignedInt).collect(Collectors.toList());
    }
}
