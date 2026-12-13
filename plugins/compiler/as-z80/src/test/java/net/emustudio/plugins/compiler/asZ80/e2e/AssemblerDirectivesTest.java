/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.e2e;

import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.plugin.compiler.CompileException;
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
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

public class AssemblerDirectivesTest extends AbstractCompilerTest {
    private final List<CompilerMessage> errors = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();

    @Before
    public void captureCompilation() {
        compiler.addCompilerListener(message -> {
            if (message.getType() == CompilerMessage.Type.ERROR) {
                errors.add(message);
            } else if (message.getType() == CompilerMessage.Type.WARNING) {
                warnings.add(message.getMessage());
            }
        });
    }

    @Test
    public void matchesTheReferenceDirectivesFixture() throws IOException {
        Path input = folder.newFile("directives.asm").toPath();
        Files.write(input.resolveSibling("payload.bin"), new byte[]{9, 0x4F, 0x4B, 8});
        String source = lines("org 23", ".align", ".block 5, \"AB\", -1", ".rept 3, item",
                "db item", ".endr", "db item", ".incbin \"payload.bin\",1,-1",
                ".assert 1 == 1, any punctuation: assert -7,");

        NavigableMap<Integer, Byte> code = assemble(input, source);

        assertEquals(Integer.valueOf(23), code.firstKey());
        assertEquals(List.of(0, 65, 66, 255, 255, 255, 0, 1, 2, 2, 79, 75), unsignedBytes(code));
        assertEquals(2, mappingsAt(23).get(0).source.line);
        assertEquals(3, mappingsAt(28).get(0).source.line);
        assertEquals(8, mappingsAt(34).get(0).source.line);
    }

    @Test
    public void assertionKeepsUnrestrictedTextAndItsSourceCoordinates() throws IOException {
        Path input = folder.newFile("assertions.asm").toPath();
        String source = lines("db 1", "  assert $ == 0, your \"error: detail\" here && why? ; comment");

        CompilerMessage error = failAssembly(input, source);

        assertEquals("Assertion failed: your \"error: detail\" here && why?", error.getMessage());
        SourceCodePosition position = error.getPosition().orElseThrow();
        assertEquals(input.toString(), position.fileName);
        assertEquals(2, position.line);
        assertEquals(2, position.column);
    }

    @Test
    public void assertionsUseForwardValuesAndStopTheirTextAtStatementSeparators() throws IOException {
        String source = lines("assert later == 1,: db 0xff", "later: nop", "assert -1, # free text: db 0x42");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(255, 0, 66), unsignedBytes(code));
    }

    @Test
    public void undefinedAssertionReportsTheExpression() throws IOException {
        CompilerMessage error = failAssembly(folder.newFile().toPath(), lines("  assert missing"));

        assertTrue(error.getMessage(), error.getMessage().contains("Ambiguous expression"));
        assertEquals(9, error.getPosition().orElseThrow().column);
    }

    @Test
    public void alignmentRejectsInvalidBoundariesAndSignedFill() throws IOException {
        for (String statement : List.of("align 0", "align -3", "align 10", "align 65536", "align 4,-1", "align 4,256")) {
            CompilerMessage error = failAssembly(folder.newFile().toPath(), lines("org 1", statement));

            assertTrue(statement + " produced " + error, error.getMessage().contains("ALIGN"));
            assertEquals(2, error.getPosition().orElseThrow().line);
        }
    }

    @Test
    public void storageUsesItsEntryAddressAndRepeatsTheLastByte() throws IOException {
        String source = lines("org 5", ".defs 4, $, $", "ds 5, \"AB\"", "block 2, -256", "db 7");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(5, 5, 5, 5, 65, 66, 66, 66, 66, 0, 0, 7), unsignedBytes(code));
        assertTrue(warnings.toString(), warnings.isEmpty());
    }

    @Test
    public void storageStringsSupportEscapesTerminatorsAndConcatenation() throws IOException {
        String source = lines("ds 4,\"\\n\"", "ds 4,'a''b'", "ds 5,\"AB\"c", "ds 5,\"A\" .. \"B\"z");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(10, 10, 10, 10, 97, 39, 98, 98, 65, 194, 194, 194, 194, 65, 66, 0, 0, 0),
                unsignedBytes(code));
    }

    @Test
    public void storageRejectsMoreThan256InitializerBytes() throws IOException {
        String source = lines("ds 257,\"" + "A".repeat(257) + "\"");

        CompilerMessage error = failAssembly(folder.newFile().toPath(), source);

        assertTrue(error.getMessage(), error.getMessage().contains("Over 256 initializer bytes"));
    }

    @Test
    public void storageTruncatesWithWarningsAndPermitsBackwardMovement() throws IOException {
        String source = lines("org 5", "ds 2, 256, -257, 12", "ds -1", "db 0x44");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(0, 68), unsignedBytes(code));
        assertTrue(warnings.stream().anyMatch(warning -> warning.contains("truncated to 8 bits")));
        assertTrue(warnings.stream().anyMatch(warning -> warning.contains("Initializer bytes exceed BLOCK size")));
        assertTrue(warnings.stream().anyMatch(warning -> warning.contains("Negative BLOCK moves PC backwards")));
        assertEquals(4, mappingsAt(6).get(0).source.line);
    }

    @Test
    public void binaryAliasesUseSlicingAndResolveRelativeToTheNestedSource() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Path first = Files.createDirectory(input.resolveSibling("one")).resolve("part.inc");
        Path second = Files.createDirectory(first.resolveSibling("two")).resolve("data.inc");
        Files.writeString(first, lines("include \"two/data.inc\""));
        Files.writeString(second, lines("binary \"bytes.bin\",1,-1", "insert bytes.bin ,-1,1", "incbin 'bytes' .. '.bin',,1"));
        Files.write(second.resolveSibling("bytes.bin"), new byte[]{(byte) 255, 0, 10, (byte) 128});
        Files.write(input.resolveSibling("bytes.bin"), new byte[]{99});

        NavigableMap<Integer, Byte> code = assemble(input, lines("org 5", "include \"one/part.inc\"", "db 42"));

        assertEquals(Integer.valueOf(5), code.firstKey());
        assertEquals(List.of(0, 10, 128, 255, 42), unsignedBytes(code));
        assertEquals(Set.of(input, first, second), compiledProgram().getSourceTexts().keySet());
        assertEquals(second.toString(), mappingsAt(6).get(0).source.fileName);
    }

    @Test
    public void includeBinaryReadsOnlyTheRequestedSliceOfALargeFile() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        byte[] binary = new byte[100_000];
        binary[99_998] = 12;
        binary[99_999] = 34;
        Files.write(input.resolveSibling("large.bin"), binary);

        NavigableMap<Integer, Byte> code = assemble(input,
                lines("incbin <large.bin>,-2,amount", "incbin \"large.bin\",100000,0", "amount equ 2"));

        assertEquals(List.of(12, 34), unsignedBytes(code));
        assertTrue(warnings.stream().anyMatch(warning -> warning.contains("length=0")));
    }

    @Test
    public void binaryInsideAMacroUsesTheCallSiteForItsRelativePath() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Path macroFile = Files.createDirectory(input.resolveSibling("definitions")).resolve("macro.inc");
        Path invocation = Files.createDirectory(input.resolveSibling("calls")).resolve("call.inc");
        Files.writeString(macroFile, lines("insert_payload macro", "incbin \"bytes.bin\"", "endm"));
        Files.writeString(invocation, lines("insert_payload"));
        Files.write(macroFile.resolveSibling("bytes.bin"), new byte[]{5});
        Files.write(invocation.resolveSibling("bytes.bin"), new byte[]{9});

        NavigableMap<Integer, Byte> code = assemble(input, lines("include \"definitions/macro.inc\"", "include \"calls/call.inc\""));

        assertEquals(List.of(9), unsignedBytes(code));
        assertEquals(macroFile.toString(), mappingsAt(0).get(0).source.fileName);
        assertEquals(2, mappingsAt(0).get(0).source.line);
    }

    @Test
    public void invalidBinarySliceReportsTheDirectiveSourceFile() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Path include = input.resolveSibling("part.inc");
        Files.write(input.resolveSibling("bytes.bin"), new byte[]{7, 9});
        Files.writeString(include, lines("", "  incbin \"bytes.bin\",-3"));

        CompilerMessage error = failAssembly(input, lines("include \"part.inc\""));

        assertTrue(error.getMessage(), error.getMessage().contains("Invalid binary slice"));
        SourceCodePosition position = error.getPosition().orElseThrow();
        assertEquals(include.toString(), position.fileName);
        assertEquals(2, position.line);
        assertEquals(2, position.column);
    }

    @Test
    public void activeTextIncludeCycleIsDiagnosedAtTheClosingInclude() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Path include = input.resolveSibling("part.inc");
        Files.writeString(include, "include \"main.asm\"");

        CompilerMessage error = failAssembly(input, lines("dup 1", "include \"part.inc\"", "edup"));

        assertTrue(error.getMessage(), error.getMessage().contains("Infinite include loop"));
        assertEquals(include.toString(), error.getPosition().orElseThrow().fileName);
    }

    @Test
    public void inactiveBlocksAndUnusedMacrosSkipInvalidSyntaxAndFileReads() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        String source = lines("unused macro", "include \"missing1.inc\"", "nonsense \"oops", "endm",
                "if 0", "assert 0", "incbin \"missing2.bin\"", "this ??? isn't valid", "endif",
                "dup 0", "include \"missing3.inc\"", "rept nonsense !!!!", "db ???", "endr", "edup", "db 7");

        NavigableMap<Integer, Byte> code = assemble(input, source);

        assertEquals(List.of(7), unsignedBytes(code));
        assertEquals(Set.of(input), compiledProgram().getSourceTexts().keySet());
    }

    @Test
    public void legacyMultilineDataStringsDoNotHideInactiveBlockClosers() throws IOException {
        String source = lines("db \"A", "B\"", "if 0", "db \"unfinished", "endif", "db \"G\"");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(65, 10, 66, 71), unsignedBytes(code));
        assertEquals(6, mappingsAt(3).get(0).source.line);
    }

    @Test
    public void blockDelimitersInsideMultilineStringsAreData() throws IOException {
        String source = lines("if 1", "rept 1", "db \"A", "endr", "endif", "B\"", "endr", "endif", "db 7");

        assertEquals(List.of(65, 10, 101, 110, 100, 114, 10, 101, 110, 100, 105, 102, 10, 66, 7),
                unsignedBytes(assemble(source)));
        assertEquals(9, mappingsAt(14).get(0).source.line);
    }

    @Test
    public void activeInvalidNestedSourceReportsItsPhysicalLocation() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Path included = input.resolveSibling("body.inc");
        Files.writeString(included, lines("align ,"));

        CompilerMessage error = failAssembly(input, lines("dup 1", "include \"body.inc\"", "edup"));

        assertEquals(included.toString(), error.getPosition().orElseThrow().fileName);
        assertEquals(1, error.getPosition().orElseThrow().line);
    }

    @Test
    public void zeroAndNestedRepeatsUsePersistentMutableNamedCounters() throws IOException {
        String source = lines("item defl 9", "dup 0, item", "db 6", "edup", "db item",
                "dup 2, item", "db item", "rept 3, item", "db item", "endr", "db item", "edup", "db item");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(9, 0, 0, 1, 2, 2, 1, 0, 1, 2, 2, 2), unsignedBytes(code));
    }

    @Test
    public void counterCanUseTheNameOfARegisterInAnExpression() throws IOException {
        String source = lines("dup 3, i", "db i", "edup", "db i");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(0, 1, 2, 2), unsignedBytes(code));
    }

    @Test
    public void forwardReferencesToRepeatCountersSeeTheirFinalValue() throws IOException {
        String source = lines("db idx", "dup 2,idx", "db idx", "edup");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(1, 0, 1), unsignedBytes(code));
    }

    @Test
    public void counterIsVisibleInMacrosAndMutationsSurviveTheFinalIteration() throws IOException {
        String source = lines("emitbyte macro", "db item", "endm", "rept 2, item",
                "emitbyte", "item = item + 10", "endr", "db item");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(0, 1, 11), unsignedBytes(code));
    }

    @Test
    public void forwardMacroCallsAndNestedArgumentsPreserveCallerScope() throws IOException {
        String source = lines("outer 4", "outer macro value", "inner value + 1", "db value", "endm",
                "inner macro value", "db value", "endm", "outer 7");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(5, 4, 8, 7), unsignedBytes(code));
    }

    @Test
    public void recursiveMacroCallReportsTheActiveCall() throws IOException {
        String source = lines("outer macro", "inner", "endm", "inner macro", "outer", "endm", "outer");

        CompilerMessage error = failAssembly(folder.newFile().toPath(), source);

        assertTrue(error.getMessage(), error.getMessage().contains("Recursive macro call"));
        assertEquals(5, error.getPosition().orElseThrow().line);
    }

    @Test
    public void macroParameterCannotBeRedeclaredAsAGlobalSymbol() throws IOException {
        String source = lines("emitbyte macro value", "db value", "endm", "value equ 1");

        CompilerMessage error = failAssembly(folder.newFile().toPath(), source);

        assertTrue(error.getMessage(), error.getMessage().contains("Already declared"));
        assertEquals(4, error.getPosition().orElseThrow().line);
    }

    @Test
    public void repeatRetainsTheFinalOriginAndEmitsSparseOutput() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Path body = input.resolveSibling("write.inc");
        Files.writeString(body, lines("org 0x10 + item * 2", "db item"));

        NavigableMap<Integer, Byte> code = assemble(input,
                lines("org 0x10", "dup 2,item", "include \"write.inc\"", "edup", "db item"));

        assertEquals(Map.of(0x10, (byte) 0, 0x12, (byte) 1, 0x13, (byte) 1), code);
        assertEquals(body.toString(), mappingsAt(0x12).get(0).source.fileName);
        assertEquals(2, mappingsAt(0x12).get(0).source.line);
    }

    @Test
    public void labelsAndEquatesAreAvailableAfterOneIteration() throws IOException {
        String source = lines("dup 1", "here: nop", "size equ 2", "edup", "dw here", "db size");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(0, 0, 0, 2), unsignedBytes(code));
        assertTrue(mappingsAt(0).stream().anyMatch(entry -> "here".equals(entry.text)));
    }

    @Test
    public void repeatingAnImmutableDeclarationReportsItsSourceLine() throws IOException {
        for (String declaration : List.of("here: nop", "value equ 1", "counter equ 3")) {
            CompilerMessage error = failAssembly(folder.newFile().toPath(), lines("dup 2", declaration, "edup"));

            assertTrue(error.getMessage(), error.getMessage().contains("Already declared"));
            assertEquals(2, error.getPosition().orElseThrow().line);
        }
    }

    @Test
    public void repeatRejectsMacroDefinitionsAndForwardUndeclaredCounts() throws IOException {
        CompilerMessage definition = failAssembly(folder.newFile().toPath(),
                lines("dup 1", "nested macro", "endm", "edup"));
        CompilerMessage forward = failAssembly(folder.newFile().toPath(),
                lines("dup amount", "db 1", "edup", "amount equ 1"));

        assertTrue(definition.getMessage(), definition.getMessage().contains("Macro definitions"));
        assertTrue(forward.getMessage(), forward.getMessage().contains("Forward reference"));
        assertEquals(1, forward.getPosition().orElseThrow().line);
    }

    @Test
    public void repeatCanWaitForAValueOfAnAlreadyDeclaredCount() throws IOException {
        String source = lines("amount equ later", "dup amount, item", "db item", "edup", "later equ 2");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(0, 1), unsignedBytes(code));
    }

    @Test
    public void repeatValidatesForwardCountAfterReplay() throws IOException {
        String source = lines("amount equ later", "rept amount", "db 7", "endr",
                "if cond", "later = 2", "endif", "later = -1", "cond equ 1");

        assertEquals(List.of(7, 7), unsignedBytes(assemble(source)));
    }

    @Test
    public void repeatRejectsAStableNegativeCount() throws IOException {
        String source = lines("amount equ later", "rept amount", "db 7", "endr", "later equ -1");

        CompilerMessage error = failAssembly(folder.newFile().toPath(), source);

        assertEquals("Repeat count must be nonnegative", error.getMessage());
        assertEquals(2, error.getPosition().orElseThrow().line);
    }

    @Test
    public void repeatAddressMayResolveAfterAForwardStorageOperand() throws IOException {
        String source = lines("ds amount", "dup $,item", "db item", "edup", "amount equ 2");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(0, 0, 0, 1), unsignedBytes(code));
    }

    @Test
    public void forwardJumpUsesAddressSemanticsWhenTheSymbolTypeChanges() throws IOException {
        String source = lines("jr destination", "if select", "destination var target", "endif",
                "destination var 8", "org 8", "target: nop", "select equ 1");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(Map.of(0, (byte) 0x18, 1, (byte) 0x06, 8, (byte) 0), code);
    }

    @Test
    public void stagedSizeErrorsDoNotRejectAForwardOperandBeforeItsAssignmentStabilizes() throws IOException {
        String source = lines("db value", "if cond", "value = 1", "endif", "value = 256", "cond equ 1");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(1), unsignedBytes(code));
    }

    @Test
    public void forwardLayoutCanUseALabelAfterAnIndependentOrigin() throws IOException {
        String source = lines("org 23", "align boundary, marker", "ds amount, 0xAA", "assert target == 64",
                "org 64", "target: db 0x76", "boundary equ 8", "marker equ 0x55", "amount equ target / 32");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(Map.of(23, (byte) 85, 24, (byte) 170, 25, (byte) 170, 64, (byte) 118), code);
    }

    @Test
    public void alignmentValidatesForwardBoundaryAndFillAfterReplay() throws IOException {
        String source = lines("org 23", "align boundary, fill", "db 7", "if cond",
                "boundary = 8", "fill = 0x55", "endif", "boundary = 3", "fill = 256", "cond equ 1");

        assertEquals(Map.of(23, (byte) 0x55, 24, (byte) 7), assemble(source));
    }

    @Test
    public void repeatDirectivesUseLogicalAddressesAndEmitAtTheLoadAddress() throws IOException {
        Path input = folder.newFile("displaced.asm").toPath();
        Files.write(input.resolveSibling("payload.bin"), new byte[]{1, 2, 3, 4});
        String source = lines("org 0x21", "disp 0x101", "rept 2, item", "align 2, 0x55",
                "incbin payload.bin,1,1", "ds 1, item", "endr", "ent", "db $");

        assertEquals(Map.of(0x21, (byte) 0x55, 0x22, (byte) 2, 0x23, (byte) 0,
                0x24, (byte) 2, 0x25, (byte) 1, 0x26, (byte) 0x26), assemble(input, source));
        assertEquals(5, mappingsAt(0x22).get(0).source.line);
    }

    @Test
    public void binarySliceAdvancesTheLoadAddressBeforeTheLogicalOriginResolves() throws IOException {
        Path input = folder.newFile("displaced.asm").toPath();
        Files.write(input.resolveSibling("payload.bin"), new byte[]{1, 2, 3, 4});
        String source = lines("org 0x20", "disp target", "incbin payload.bin,1,2",
                "db $", "ent", "target: db $");

        assertEquals(Map.of(0x20, (byte) 2, 0x21, (byte) 3, 0x22, (byte) 0x25, 0x23, (byte) 0x23),
                assemble(input, source));
    }

    @Test
    public void circularLayoutIsRejectedEvenWhenNumericalIterationWouldConverge() throws IOException {
        for (String size : List.of("finish", "(finish / 2) + 1")) {
            CompilerMessage error = failAssembly(folder.newFile().toPath(), lines("ds " + size, "finish: nop"));

            assertTrue(error.getMessage(), error.getMessage().contains("circular layout"));
            assertEquals(1, error.getPosition().orElseThrow().line);
        }
    }

    @Test(timeout = 3000)
    public void changingValuesAcrossPassesCannotKeepAssemblyRunning() throws IOException {
        String source = lines("if gate", "xval var yval+1", "yval var xval+1", "endif",
                "xval var 1", "yval var 1", "gate equ 1", "db xval");

        CompilerMessage error = failAssembly(folder.newFile().toPath(), source);

        assertTrue(error.getPosition().isPresent());
        assertTrue(error.getMessage(), error.getMessage().contains("circular layout"));
    }

    @Test
    public void equalityCannotBeUsedAsMutableAssignment() throws IOException {
        CompilerMessage error = failAssembly(folder.newFile().toPath(), lines("value == 1"));

        assertEquals(1, error.getPosition().orElseThrow().line);
    }

    @Test
    public void activeEndStopsTheLoopAndSuppressesFollowingReads() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        String source = lines("dup 3, item", "db item", "end", "edup", "include \"missing.inc\"", "db 99");

        NavigableMap<Integer, Byte> code = assemble(input, source);

        assertEquals(List.of(0), unsignedBytes(code));
        assertEquals(Set.of(input), compiledProgram().getSourceTexts().keySet());
    }

    @Test
    public void storageCanFillTheWholeAddressSpaceAndOriginCanOverwriteTheLastByte() throws IOException {
        String source = lines("ds 65536, 0x81", "assert $ == 0x10000", "org 0xFFFF", "db 0x42");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(65536, code.size());
        assertEquals(Integer.valueOf(0xFFFF), code.lastKey());
        assertEquals(Byte.valueOf((byte) 0x81), code.get(0xFFFE));
        assertEquals(Byte.valueOf((byte) 0x42), code.lastEntry().getValue());
    }

    @Test
    public void invalidEmissionKeepsTheArtifactAndClearsThePublishedBuild() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        assemble(input, lines("db 17"));
        Path output = input.resolveSibling(input.getFileName() + ".hex");
        byte[] priorOutput = Files.readAllBytes(output);
        var previousBuild = compiledProgram();

        assertThrows(CompileException.class, () -> compileAt(input, lines("org 0xFFFF", "dup 2", "db 1", "edup")));

        assertTrue(errors.toString(), errors.get(0).getMessage().contains("0xFFFF"));
        assertArrayEquals(priorOutput, Files.readAllBytes(output));
        assertTrue(compilerContext.getCompiledProgram().isEmpty());
        assertEquals(1, previousBuild.getSourceMappings().get(0).source.line);
    }

    @Test
    public void zeroByteIterationsUseAFreshBudgetOnEveryLayoutPass() throws IOException {
        String source = lines("amount equ after", "dup 99999", "assert 1", "edup",
                "dup amount", "dup 0", "assert 0", "edup", "edup", "after equ 1", "db 7");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(7), unsignedBytes(code));
    }

    @Test
    public void nestedZeroByteIterationsShareTheSameBudget() throws IOException {
        String source = lines("dup 2", "rept 50000", "assert 1", "endr", "edup");

        CompilerMessage error = failAssembly(folder.newFile().toPath(), source);

        assertTrue(error.getMessage(), error.getMessage().contains("Repeat iteration limit exceeded"));
        assertEquals(2, error.getPosition().orElseThrow().line);
    }

    @Test
    public void removedRepeatSyntaxIsRejectedAndEditorHighlightsTheNewTokens() throws IOException {
        String source = lines(".DUP 2,item", "ASSERT item", "ALIGN 8", "BLOCK 1, 0", "BINARY <payload.bin>", "EDUP");
        Map<String, Integer> expected = Map.of(".DUP", Token.BLOCK_START, "ASSERT", Token.PREPROCESSOR,
                "ALIGN", Token.PREPROCESSOR, "BLOCK", Token.PREPROCESSOR, "BINARY", Token.PREPROCESSOR,
                "EDUP", Token.BLOCK_END, "<payload.bin>", Token.LITERAL);

        List<Token> tokens = compiler.createLexer().analyze(source);

        for (Map.Entry<String, Integer> token : expected.entrySet()) {
            assertTrue(token.getKey(), tokens.stream().anyMatch(actual ->
                    token.getKey().equals(actual.getText()) && token.getValue() == actual.getType()));
        }
        assertTrue(compiler.findIncludes(folder.getRoot().toPath().resolve("program.asm"), source).isEmpty());
        failAssembly(folder.newFile().toPath(), lines("repeat 1", "db {#}", "endrep"));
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
        Path output = prepareAssembly(input, source);

        assertThrows(CompileException.class, () -> compiler.compile(input, Optional.of(output)));

        assertFalse("Unexpected Intel HEX output", Files.exists(output));
        return errors.stream().findFirst().orElseThrow(() -> new AssertionError("Expected a compiler error"));
    }

    private Path compileAt(Path input, String source) throws IOException {
        Path output = prepareAssembly(input, source);
        compiler.compile(input, Optional.of(output));
        return output;
    }

    private Path prepareAssembly(Path input, String source) throws IOException {
        errors.clear();
        warnings.clear();
        Files.writeString(input, source);
        return input.resolveSibling(input.getFileName() + ".hex");
    }

    private static String lines(String... source) {
        return String.join("\n", source) + "\n";
    }

    private static List<Integer> unsignedBytes(NavigableMap<Integer, Byte> code) {
        return code.values().stream().map(Byte::toUnsignedInt).collect(Collectors.toList());
    }
}
