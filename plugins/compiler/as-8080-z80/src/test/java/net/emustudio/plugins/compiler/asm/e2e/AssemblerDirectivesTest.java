/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.e2e;

import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.compiler.TokenType;
import net.emustudio.plugins.compiler.asm.Dialect;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

public class AssemblerDirectivesTest extends AbstractCommonTest {
    public AssemblerDirectivesTest(Dialect dialect) {
        super(dialect);
    }

    private final List<CompilerMessage> errors = new ArrayList<>();

    private final List<String> warnings = new ArrayList<>();

    private static String lines(String... source) {
        return String.join("\n", source) + "\n";
    }

    private static List<Integer> unsignedBytes(NavigableMap<Integer, Byte> code) {
        return code.values().stream().map(Byte::toUnsignedInt).collect(Collectors.toList());
    }

    @Before
    public void captureCompilation() {
        onMessage(CompilerMessage.Type.ERROR, message -> errors.add(message));
        onMessage(CompilerMessage.Type.WARNING, message -> warnings.add(message.getText()));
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
        assertEquals(2, sourceAt(23).getLine());
        assertEquals(3, sourceAt(28).getLine());
        assertEquals(8, sourceAt(34).getLine());
    }

    @Test
    public void assertionKeepsUnrestrictedTextAndItsSourceCoordinates() throws IOException {
        Path input = folder.newFile("assertions.asm").toPath();
        String source = lines("db 1", "  assert $ == 0, your \"error: detail\" here && why? ; comment");

        CompilerMessage error = failAssembly(input, source);

        assertEquals("Assertion failed: your \"error: detail\" here && why?", error.getText());
        SourceCodePosition position = error.getPosition().orElseThrow();
        assertEquals(input, position.getFile());
        assertEquals(2, position.getLine());
        assertEquals(2, position.getColumn());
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

        assertTrue(error.getText(), error.getText().contains("Not defined: missing"));
        assertEquals(9, error.getPosition().orElseThrow().getColumn());
    }

    @Test
    public void alignmentRejectsInvalidBoundariesAndSignedFill() throws IOException {
        for (String statement : List.of("align 0", "align -3", "align 10", "align 65536", "align 4,-1", "align 4,256")) {
            CompilerMessage error = failAssembly(folder.newFile().toPath(), lines("org 1", statement));

            assertTrue(statement + " produced " + error, error.getText().contains("ALIGN"));
            assertEquals(2, error.getPosition().orElseThrow().getLine());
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

        assertTrue(error.getText(), error.getText().contains("Over 256 initializer bytes"));
    }

    @Test
    public void storageTruncatesWithWarningsAndPermitsBackwardMovement() throws IOException {
        String source = lines("org 5", "ds 2, 256, -257, 12", "ds -1", "db 0x44");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(0, 68), unsignedBytes(code));
        assertTrue(warnings.stream().anyMatch(warning -> warning.contains("truncated to 8 bits")));
        assertTrue(warnings.stream().anyMatch(warning -> warning.contains("Initializer bytes exceed BLOCK size")));
        assertTrue(warnings.stream().anyMatch(warning -> warning.contains("Negative BLOCK moves PC backwards")));
        assertEquals(4, sourceAt(6).getLine());
    }

    @Test
    public void includedFilesAreSearchedBesideTheDirectiveThenInSearchFoldersInTheirOrder() throws IOException {
        Path project = folder.newFolder("project").toPath();
        Path library = folder.newFolder("stdlib").toPath();
        Path input = Files.createDirectories(project.resolve("src")).resolve("main.asm");
        Files.createDirectories(project.resolve("lib"));
        Files.createDirectories(project.resolve("altair"));
        Files.createDirectories(library.resolve("altair"));
        Files.writeString(project.resolve("lib/io.inc"), lines("include \"constants.inc\""));
        Files.writeString(project.resolve("lib/constants.inc"), lines("db 1"));
        Files.writeString(library.resolve("constants.inc"), lines("db 99"));
        Files.writeString(project.resolve("altair/put.inc"), lines("db 2"));
        Files.writeString(library.resolve("altair/put.inc"), lines("db 98"));
        Files.writeString(library.resolve("altair/other.inc"), lines("db 4"));
        Files.write(library.resolve("data.bin"), new byte[]{3});
        Path output = prepareAssembly(input, lines("include \"lib/io.inc\"", "include \"altair/put.inc\"",
                "include \"altair/other.inc\"", "incbin \"data.bin\""));

        assertTrue(errors.toString(), compiler.compile(input, output, List.of(project, library)));
        assertEquals(List.of(1, 2, 4, 3), unsignedBytes(IntelHEX.parse(output).getCode()));
        assertEquals(project.resolve("lib/constants.inc"), sourceAt(0).getFile());
        assertEquals(library.resolve("altair/other.inc"), sourceAt(2).getFile());
        assertFalse(compiler.compile(input, output, List.of()));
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
        assertEquals(second, sourceAt(6).getFile());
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
        assertEquals(macroFile, sourceAt(0).getFile());
        assertEquals(2, sourceAt(0).getLine());
    }

    @Test
    public void invalidBinarySliceReportsTheDirectiveSourceFile() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Path include = input.resolveSibling("part.inc");
        Files.write(input.resolveSibling("bytes.bin"), new byte[]{7, 9});
        Files.writeString(include, lines("", "  incbin \"bytes.bin\",-3"));

        CompilerMessage error = failAssembly(input, lines("include \"part.inc\""));

        assertTrue(error.getText(), error.getText().contains("Invalid binary slice"));
        SourceCodePosition position = error.getPosition().orElseThrow();
        assertEquals(include, position.getFile());
        assertEquals(2, position.getLine());
        assertEquals(2, position.getColumn());
    }

    @Test
    public void activeTextIncludeCycleIsDiagnosedAtTheClosingInclude() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Path include = input.resolveSibling("part.inc");
        Files.writeString(include, "include \"main.asm\"");

        CompilerMessage error = failAssembly(input, lines("dup 1", "include \"part.inc\"", "edup"));

        assertTrue(error.getText(), error.getText().contains("Infinite include loop"));
        assertEquals(include, error.getPosition().orElseThrow().getFile());
    }

    @Test
    public void inactiveBlocksAndUnusedMacrosSkipInvalidSyntaxAndFileReads() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        String source = lines("unused macro", "include \"missing1.inc\"", "nonsense \"oops", "endm",
                "if 0", "assert 0", "incbin \"missing2.bin\"", "this ??? isn't valid", "endif",
                "dup 0", "include \"missing3.inc\"", "rept nonsense !!!!", "db ???", "endr", "edup", "db 7");

        NavigableMap<Integer, Byte> code = assemble(input, source);

        assertEquals(List.of(7), unsignedBytes(code));
    }

    @Test
    public void legacyMultilineDataStringsDoNotHideInactiveBlockClosers() throws IOException {
        String source = lines("db \"A", "B\"", "if 0", "db \"unfinished", "endif", "db \"G\"");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(65, 10, 66, 71), unsignedBytes(code));
        assertEquals(6, sourceAt(3).getLine());
    }

    @Test
    public void blockDelimitersInsideMultilineStringsAreData() throws IOException {
        String source = lines("if 1", "rept 1", "db \"A", "endr", "endif", "B\"", "endr", "endif", "db 7");

        assertEquals(List.of(65, 10, 101, 110, 100, 114, 10, 101, 110, 100, 105, 102, 10, 66, 7),
                unsignedBytes(assemble(source)));
        assertEquals(9, sourceAt(14).getLine());
    }

    @Test
    public void activeInvalidNestedSourceReportsItsPhysicalLocation() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Path included = input.resolveSibling("body.inc");
        Files.writeString(included, lines("align ,"));

        CompilerMessage error = failAssembly(input, lines("dup 1", "include \"body.inc\"", "edup"));

        assertEquals(included, error.getPosition().orElseThrow().getFile());
        assertEquals(1, error.getPosition().orElseThrow().getLine());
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

        assertTrue(error.getText(), error.getText().contains("Recursive macro call"));
        assertEquals(5, error.getPosition().orElseThrow().getLine());
    }

    @Test
    public void macroParameterCannotBeRedeclaredAsAGlobalSymbol() throws IOException {
        String source = lines("emitbyte macro value", "db value", "endm", "value equ 1");

        CompilerMessage error = failAssembly(folder.newFile().toPath(), source);

        assertTrue(error.getText(), error.getText().contains("Already declared"));
        assertEquals(4, error.getPosition().orElseThrow().getLine());
    }

    @Test
    public void repeatRetainsTheFinalOriginAndEmitsSparseOutput() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        Path body = input.resolveSibling("write.inc");
        Files.writeString(body, lines("org 0x10 + item * 2", "db item"));

        NavigableMap<Integer, Byte> code = assemble(input,
                lines("org 0x10", "dup 2,item", "include \"write.inc\"", "edup", "db item"));

        assertEquals(Map.of(0x10, (byte) 0, 0x12, (byte) 1, 0x13, (byte) 1), code);
        assertEquals(body, sourceAt(0x12).getFile());
        assertEquals(2, sourceAt(0x12).getLine());
    }

    @Test
    public void labelsAndEquatesAreAvailableAfterOneIteration() throws IOException {
        String source = lines("dup 1", "here: nop", "size equ 2", "edup", "dw here", "db size");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(0, 0, 0, 2), unsignedBytes(code));
        assertTrue(annotationsAt(0).stream().anyMatch(entry -> "here".equals(entry.text)));
    }

    @Test
    public void repeatingAnImmutableDeclarationReportsItsSourceLine() throws IOException {
        for (String declaration : List.of("here: nop", "value equ 1", "counter equ 3")) {
            CompilerMessage error = failAssembly(folder.newFile().toPath(), lines("dup 2", declaration, "edup"));

            assertTrue(error.getText(), error.getText().contains("Already declared"));
            assertEquals(2, error.getPosition().orElseThrow().getLine());
        }
    }

    @Test
    public void repeatRejectsMacroDefinitionsAndForwardUndeclaredCounts() throws IOException {
        CompilerMessage definition = failAssembly(folder.newFile().toPath(),
                lines("dup 1", "nested macro", "endm", "edup"));
        CompilerMessage forward = failAssembly(folder.newFile().toPath(),
                lines("dup amount", "db 1", "edup", "amount equ 1"));

        assertTrue(definition.getText(), definition.getText().contains("Macro definitions"));
        assertTrue(forward.getText(), forward.getText().contains("Forward reference"));
        assertEquals(1, forward.getPosition().orElseThrow().getLine());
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

        assertEquals("Repeat count must be nonnegative", error.getText());
        assertEquals(2, error.getPosition().orElseThrow().getLine());
    }

    @Test
    public void repeatAddressMayResolveAfterAForwardStorageOperand() throws IOException {
        String source = lines("ds amount", "dup $,item", "db item", "edup", "amount equ 2");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(List.of(0, 0, 0, 1), unsignedBytes(code));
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
        assertEquals(5, sourceAt(0x22).getLine());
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

            assertTrue(error.getText(), error.getText().contains("circular layout"));
            assertEquals(1, error.getPosition().orElseThrow().getLine());
        }
    }

    @Test(timeout = 3000)
    public void changingValuesAcrossPassesCannotKeepAssemblyRunning() throws IOException {
        String source = lines("if gate", "xval var yval+1", "yval var xval+1", "endif",
                "xval var 1", "yval var 1", "gate equ 1", "db xval");

        CompilerMessage error = failAssembly(folder.newFile().toPath(), source);

        assertTrue(error.getPosition().isPresent());
        assertTrue(error.getText(), error.getText().contains("circular layout"));
    }

    @Test
    public void equalityCannotBeUsedAsMutableAssignment() throws IOException {
        CompilerMessage error = failAssembly(folder.newFile().toPath(), lines("value == 1"));

        assertEquals(1, error.getPosition().orElseThrow().getLine());
    }

    @Test
    public void activeEndStopsTheLoopAndSuppressesFollowingReads() throws IOException {
        Path input = folder.newFile("main.asm").toPath();
        String source = lines("dup 3, item", "db item", "end", "edup", "include \"missing.inc\"", "db 99");

        NavigableMap<Integer, Byte> code = assemble(input, source);

        assertEquals(List.of(0), unsignedBytes(code));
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

        assertThrows(RuntimeException.class, () -> compileAt(input, lines("org 0xFFFF", "dup 2", "db 1", "edup")));

        assertTrue(errors.toString(), errors.get(0).getText().contains("0xFFFF"));
        assertArrayEquals(priorOutput, Files.readAllBytes(output));
        assertTrue(context.getCompiledProgram().isEmpty());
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

        assertTrue(error.getText(), error.getText().contains("Repeat iteration limit exceeded"));
        assertEquals(2, error.getPosition().orElseThrow().getLine());
    }

    @Test
    public void removedRepeatSyntaxIsRejectedAndEditorHighlightsTheNewTokens() throws IOException {
        String source = lines(".DUP 2,item", "ASSERT item", "ALIGN 8", "BLOCK 1, 0", "BINARY <payload.bin>", "EDUP");
        Map<String, TokenType> expected = Map.of(".DUP", TokenType.PREPROCESSOR, "ASSERT", TokenType.PREPROCESSOR,
                "ALIGN", TokenType.PREPROCESSOR, "BLOCK", TokenType.PREPROCESSOR, "BINARY", TokenType.PREPROCESSOR,
                "EDUP", TokenType.PREPROCESSOR, "<payload.bin>", TokenType.LITERAL);

        List<Token> tokens = tokens(source);

        for (Map.Entry<String, TokenType> token : expected.entrySet()) {
            assertTrue(token.getKey(), tokens.stream().anyMatch(actual ->
                    token.getKey().equals(actual.getText()) && token.getValue() == actual.getType()));
        }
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

        assertThrows(RuntimeException.class, () -> compile(input, output));

        assertFalse("Unexpected Intel HEX output", Files.exists(output));
        return errors.stream().findFirst().orElseThrow(() -> new AssertionError("Expected a compiler error"));
    }

    private Path compileAt(Path input, String source) throws IOException {
        Path output = prepareAssembly(input, source);
        compile(input, output);
        return output;
    }

    private Path prepareAssembly(Path input, String source) throws IOException {
        errors.clear();
        warnings.clear();
        Files.writeString(input, source);
        return input.resolveSibling(input.getFileName() + ".hex");
    }

    private List<Token> tokens(String source) {
        LexicalAnalyzer lexer = compiler.createLexer();
        lexer.reset(source);
        List<Token> tokens = new ArrayList<>();
        for (Token token = lexer.next(); token.getType() != TokenType.EOF; token = lexer.next()) {
            tokens.add(token);
        }
        return tokens;
    }
}
