/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.compiler.TokenType;
import org.easymock.Capture;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class Assembler8086Test {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private static SourceCodePosition assertError(TestCompilation compilation, String problem, int line) {
        CompilerMessage error = compilation.errors.get(0);
        assertTrue(error.toString(), error.getText().contains(problem));
        SourceCodePosition position = error.getPosition().orElseThrow();
        assertEquals(line, position.getLine());
        assertFalse(Files.exists(compilation.output));
        assertFalse(compilation.success);
        assertTrue(compilation.program.isEmpty());
        return position;
    }

    private static void assertSourceAt(TestCompilation compilation, int address, SourceCodePosition expected) {
        List<SourceCodePosition> sources = compilation.annotations.stream()
                .filter(annotation -> annotation.getStart() <= address && address < annotation.getEnd())
                .filter(annotation -> annotation.getKind() == Annotations.Kind.SOURCE)
                .map(annotation -> annotation.getSource().orElseThrow()).collect(Collectors.toList());
        assertEquals(Integer.toHexString(address), List.of(expected), sources);
    }

    private static void assertBytes(NavigableMap<Integer, Byte> code, int address, int... expected) {
        for (int i = 0; i < expected.length; i++) {
            assertEquals(Integer.toHexString(address + i), Byte.valueOf((byte) expected[i]), code.get(address + i));
        }
    }

    @Test
    public void assemblesBootSectorWithForwardBranchAndPadding() throws IOException {
        String source = ".8086\r\n.model tiny\r\n.code\r\norg 7c00h\r\n"
                + "boot: jmp short Start ; forward, case-insensitive\r\n"
                + "Signature EQU 0AA55h\r\n"
                + "msg DB 'XT', 0\r\n"
                + "start: cli\r\n"
                + "mov si, OFFSET msg\r\n"
                + "hlt\r\n"
                + "db 510 - ($ - boot) DUP (?)\r\n"
                + "dw Signature\r\n"
                + ".ERRNZ ($ - boot) - 512\r\n"
                + "END boot";

        TestCompilation compilation = compile(source);

        NavigableMap<Integer, Byte> code = compilation.code();
        assertEquals(512, code.size());
        assertBytes(code, 0x7c00, 0xeb, 3, 'X', 'T', 0, 0xfa, 0xbe, 2, 0x7c, 0xf4);
        assertBytes(code, 0x7dfe, 0x55, 0xaa);
        assertEquals(0x7c00, compilation.program.orElseThrow().getEntryPoint().orElseThrow());
    }

    @Test
    public void includesNestedFilesInOrderAndMapsTheirEmittedAddresses() throws IOException {
        Path directory = temp.newFolder().toPath();
        Path sections = Files.createDirectory(directory.resolve("Sections"));
        Path outer = Files.writeString(sections.resolve("Outer.inc"),
                ".data\neven\ndb 22h\ninclude \"Nested File.inc\"\neven\ndb 33h\n");
        Path nested = Files.writeString(sections.resolve("Nested File.inc"), "even\n.code\nnested_label: nop");
        Path tail = Files.writeString(sections.resolve("Tail.inc"), "db 55h");
        Path input = Files.writeString(directory.resolve("program.asm"),
                "org 100h\ndb 11h\nbefore_include: INCLUDE Sections\\Outer.inc ; bare filename\n"
                        + "mov ax, OFFSET nested_label\ninclude Sections/Tail.inc\ninclude \"Sections/Tail.inc\"\n"
                        + "dw before_include\nhlt\n");

        TestCompilation compilation = compile(input);

        NavigableMap<Integer, Byte> code = compilation.code();
        assertBytes(code, 0x100, 0x11, 0, 0x22, 0, 0x90, 0x90, 0x33, 0xb8, 0x04, 0x01,
                0x55, 0x55, 0x01, 0x01, 0xf4);
        assertSourceAt(compilation, 0x101, new SourceCodePosition(outer, 2, 0));
        assertSourceAt(compilation, 0x103, new SourceCodePosition(nested, 1, 0));
        assertSourceAt(compilation, 0x104, new SourceCodePosition(nested, 3, 14));
        assertSourceAt(compilation, 0x105, new SourceCodePosition(outer, 5, 0));
        assertSourceAt(compilation, 0x107, new SourceCodePosition(input, 4, 0));
        assertSourceAt(compilation, 0x10a, new SourceCodePosition(tail, 1, 0));
        assertSourceAt(compilation, 0x10b, new SourceCodePosition(tail, 1, 0));
    }

    @Test
    public void searchesIncludedFilesBesideTheDirectiveThenInSearchFolders() throws IOException {
        Path project = temp.newFolder("project").toPath();
        Path library = temp.newFolder("stdlib").toPath();
        Files.createDirectories(project.resolve("src"));
        Files.createDirectories(project.resolve("lib"));
        Files.createDirectories(library.resolve("lib"));
        Files.writeString(project.resolve("lib/io.inc"), "include constants.inc\n");
        Path constants = Files.writeString(project.resolve("lib/constants.inc"), "db 1\n");
        Files.writeString(library.resolve("constants.inc"), "db 99\n");
        Files.writeString(library.resolve("lib/io.inc"), "db 98\n");
        Path other = Files.writeString(library.resolve("lib/other.inc"), "db 2\n");
        Path input = Files.writeString(project.resolve("src/main.asm"),
                "org 100h\ninclude lib/io.inc\ninclude lib/other.inc\nhlt\n");

        TestCompilation compilation = compile(input, List.of(project, library));

        assertTrue(compilation.errors.toString(), compilation.success);
        assertBytes(compilation.code(), 0x100, 1, 2, 0xf4);
        assertSourceAt(compilation, 0x100, new SourceCodePosition(constants, 1, 0));
        assertSourceAt(compilation, 0x101, new SourceCodePosition(other, 1, 0));
        assertFalse(compile(input).success);
    }

    @Test
    public void mapsAnExpandedMacroToItsCallInAnIncludedFile() throws IOException {
        Path directory = temp.newFolder().toPath();
        Path caller = Files.writeString(directory.resolve("Caller.inc"), "; use the main source macro\nemit_byte 12h\n");
        Path input = Files.writeString(directory.resolve("program.asm"),
                "include Caller.inc\nemit_byte macro value\n  db value\nendm\nhlt\n");

        TestCompilation compilation = compile(input);

        assertBytes(compilation.code(), 0, 0x12, 0xf4);
        assertSourceAt(compilation, 0, new SourceCodePosition(caller, 2, 0));
    }

    @Test
    public void reportsMissingNestedIncludeAtTheDirective() throws IOException {
        Path directory = temp.newFolder().toPath();
        Path outer = Files.writeString(directory.resolve("Outer.inc"), "; nested reference\n  include Missing.inc");
        Path input = Files.writeString(directory.resolve("program.asm"), "include Outer.inc");

        TestCompilation compilation = compile(input);

        assertEquals(new SourceCodePosition(outer, 2, 2),
                assertError(compilation, "Could not read include file Missing.inc", 2));
    }

    @Test
    public void reportsIncludeCycleAtTheClosingDirective() throws IOException {
        Path directory = temp.newFolder().toPath();
        Path sections = Files.createDirectory(directory.resolve("Sections"));
        Path outer = Files.writeString(sections.resolve("Outer.inc"), "db 1\ninclude ../program.asm");
        Path input = Files.writeString(directory.resolve("program.asm"), "include Sections/Outer.inc");

        TestCompilation compilation = compile(input);

        assertEquals(new SourceCodePosition(outer, 2, 0),
                assertError(compilation, "Include cycle involving ../program.asm", 2));
    }

    @Test
    public void reportsSyntaxErrorsOnTheIncludedSourceLine() throws IOException {
        Path directory = temp.newFolder().toPath();
        Path included = Files.writeString(directory.resolve("Broken.inc"), "nop\nmov ax,\n");
        Path input = Files.writeString(directory.resolve("program.asm"), "include Broken.inc");

        TestCompilation compilation = compile(input);

        SourceCodePosition error = assertError(compilation, "", 2);
        assertEquals(included, error.getFile());
    }

    @Test
    public void stopsAtEndInAnIncludedFile() throws IOException {
        Path directory = temp.newFolder().toPath();
        Files.writeString(directory.resolve("Stop.inc"), "db 7\nend\n");
        Path input = Files.writeString(directory.resolve("program.asm"), "include Stop.inc\ninclude Missing.inc\n");

        TestCompilation compilation = compile(input);

        NavigableMap<Integer, Byte> code = compilation.code();
        assertEquals(1, code.size());
        assertBytes(code, 0, 7);
    }

    @Test
    public void padsOnlyOddAddressesWithTheActiveSectionByte() throws IOException {
        String source = "org 101h\neven\neven\ndb 11h\n.data\neven\n.code\ndb 22h\neven\n.data\n";

        TestCompilation compilation = compile(source);

        NavigableMap<Integer, Byte> code = compilation.code();
        assertEquals(5, code.size());
        assertBytes(code, 0x101, 0x90, 0x11, 0, 0x22, 0x90);
    }

    @Test
    public void padsTheFinalAddressAndLeavesTheFollowingEvenLocationUnchanged() throws IOException {
        String source = "org 0ffffh\neven\neven\n.errnz $ - 10000h\n";

        TestCompilation compilation = compile(source);

        NavigableMap<Integer, Byte> code = compilation.code();
        assertEquals(1, code.size());
        assertBytes(code, 0xffff, 0x90);
    }

    @Test
    public void evaluatesForwardLabelsAfterAlignmentWithoutEmittingAssertionBytes() throws IOException {
        String source = "org 100h\n.errnz aligned - $ - 2\ndb 11h\neven\naligned: hlt";

        TestCompilation compilation = compile(source);

        NavigableMap<Integer, Byte> code = compilation.code();
        assertEquals(3, code.size());
        assertBytes(code, 0x100, 0x11, 0x90, 0xf4);
    }

    @Test
    public void reportsTheNonzeroAssertionAtTheDirectiveInAnIncludedFile() throws IOException {
        Path directory = temp.newFolder().toPath();
        Path included = Files.writeString(directory.resolve("Size.inc"), "db 0\n   .ERRNZ ($ - boot) - 512");
        Path input = Files.writeString(directory.resolve("program.asm"), "org 7c00h\nboot:\ninclude Size.inc");

        TestCompilation compilation = compile(input);

        assertEquals(new SourceCodePosition(included, 2, 3),
                assertError(compilation, ".ERRNZ expression evaluated to -511", 2));
    }

    @Test
    public void encodesMemoryModesAndInfersTheSizeOfNamedData() throws IOException {
        TestCompilation compilation = compile(
                "ORG 100h\n"
                        + "mov ax, [bp]\n"
                        + "mov dx, [di+bx-3]\n"
                        + "mov al, es:[1234h]\n"
                        + "mov [bx+si+200], dh\n"
                        + "mov byte PTR [di], 20h\n"
                        + "mov ds, bx\n"
                        + "inc dataByte\n"
                        + "mov bx, dataWord[si]\n"
                        + "hlt\n"
                        + "dataByte db ?\n"
                        + "dataWord dw 20h\n");
        assertBytes(compilation.code(), 0x100,
                0x8b, 0x46, 0, 0x8b, 0x51, 0xfd, 0x26, 0xa0, 0x34, 0x12,
                0x88, 0xb0, 0xc8, 0, 0xc6, 0x05, 0x20, 0x8e, 0xdb,
                0xfe, 0x06, 0x1c, 0x01, 0x8b, 0x9c, 0x1d, 0x01, 0xf4, 0, 0x20, 0);
    }

    @Test
    public void encodesControlFlowPortsPrefixesAndGroupInstructions() throws IOException {
        TestCompilation compilation = compile(
                "ORG 200h\n"
                        + "again: call near ptr subroutine\n"
                        + "jnz again\n"
                        + "jmp far ptr 0F000h:0FFF0h\n"
                        + "call far ptr [bx]\n"
                        + "subroutine: push ds\n"
                        + "in al, 60h\n"
                        + "out dx, ax\n"
                        + "rep movsw\n"
                        + "lock xor word ptr [bx], ax\n"
                        + "rol byte ptr [si], cl\n"
                        + "ret 2\n"
                        + "end subroutine\n");
        assertBytes(compilation.code(), 0x200,
                0xe8, 0x09, 0, 0x75, 0xfb, 0xea, 0xf0, 0xff, 0x00, 0xf0, 0xff, 0x1f,
                0x1e, 0xe4, 0x60, 0xef, 0xf3, 0xa5, 0xf0, 0x31, 0x07, 0xd2, 0x04, 0xc2, 2, 0);
        assertEquals(0x20c, compilation.program.orElseThrow().getEntryPoint().orElseThrow());
    }

    @Test
    public void encodesUndocumentedInstructions() throws IOException {
        TestCompilation compilation = compile(
                "pop cs\nmov cs, ax\nmov cs, [bx]\nsalc\n"
                        + "setmo al, 1\nsetmo word ptr [bx], cl\nsetmoc al, cl\n"
                        + "aam\naam 16\naad\naad 7\n");
        assertBytes(compilation.code(), 0,
                0x0f, 0x8e, 0xc8, 0x8e, 0x0f, 0xd6,
                0xd0, 0xf0, 0xd3, 0x37, 0xd2, 0xf0,
                0xd4, 10, 0xd4, 16, 0xd5, 10, 0xd5, 7);
        assertEquals(List.of(), compilation.warnings);
    }

    @Test
    public void warnsAboutUndefinedForms() throws IOException {
        TestCompilation compilation = compile(
                "lea ax, bx\nles cx, dx\nlds si, di\ncall far ax\njmp far bx\n"
                        + "push al\npush byte ptr [bx]\ncall byte ptr [bx]\ncall far byte ptr [bx]\njmp cl\njmp far cl\n");
        assertBytes(compilation.code(), 0,
                0x8d, 0xc3, 0xc4, 0xca, 0xc5, 0xf7, 0xff, 0xd8, 0xff, 0xeb,
                0xfe, 0xf0, 0xfe, 0x37, 0xfe, 0x17, 0xfe, 0x1f, 0xfe, 0xe1, 0xfe, 0xe9);
        assertEquals(11, compilation.warnings.size());
        assertEquals("Undefined form of LEA, the emulated CPU stops on it", compilation.warnings.get(0).getText());
        assertEquals(11, compilation.warnings.get(10).getPosition().orElseThrow().getLine());
    }

    @Test
    public void acceptsAnyPrefixesOnAnyInstruction() throws IOException {
        TestCompilation compilation = compile(
                "start: es: movsb\nrep cs: lodsw\ncs: lock repne mov ax, ss:[bx]\nrepne movsb\n"
                        + "rep imul bx\nlock nop\nds: xlat\n");
        assertBytes(compilation.code(), 0,
                0x26, 0xa4, 0xf3, 0x2e, 0xad, 0x2e, 0xf0, 0xf2, 0x36, 0x8b, 0x07, 0xf2, 0xa4,
                0xf3, 0xf7, 0xeb, 0xf0, 0x90, 0x3e, 0xd7);
    }

    @Test
    public void shortensLiteralWordImmediatesWhichSignExtendFromByte() throws IOException {
        TestCompilation compilation = compile(
                "add bx, 7fh\nadd bx, 80h\ncmp word ptr [bx], -128\nand cx, 0ff80h\nsub bx, small\n"
                        + "add ax, 1\nadd bl, 1\nsmall equ 1\n");
        assertBytes(compilation.code(), 0,
                0x83, 0xc3, 0x7f, 0x81, 0xc3, 0x80, 0, 0x83, 0x3f, 0x80, 0x83, 0xe1, 0x80, 0x81, 0xeb, 1, 0,
                0x05, 1, 0, 0x80, 0xc3, 1);
    }

    @Test
    public void wrapsRelativeBranchesAroundTheSegment() throws IOException {
        TestCompilation compilation = compile("jmp short $-1\ncall $-10h\norg 0fff0h\njmp $+20h\n");
        assertBytes(compilation.code(), 0, 0xeb, 0xfd, 0xe8, 0xed, 0xff);
        assertBytes(compilation.code(), 0xfff0, 0xe9, 0x1d, 0);
    }

    @Test
    public void evaluatesExpressionsAndKeepsOriginGaps() throws IOException {
        TestCompilation compilation = compile(
                "ORG Base\n"
                        + "db 2 DUP (1, 2 DUP ('A')), 'it''s', 101b, 17q\n"
                        + "dw (3 + 2 * 4) SHL 2, Finish - $\n"
                        + "dd 0FFFFFFFFh\n"
                        + "Base EQU 10h\n"
                        + "ORG 40h\n"
                        + "Finish: db HIGH 1234h, LOW 1234h, 1 OR 3 XOR 1, (NOT 1 + 1) AND 0ffh\n");
        NavigableMap<Integer, Byte> code = compilation.code();
        assertBytes(code, 0x10, 1, 'A', 'A', 1, 'A', 'A', 'i', 't', '\'', 's', 5, 15,
                44, 0, 0x22, 0, 0xff, 0xff, 0xff, 0xff);
        assertEquals(Integer.valueOf(0x40), code.higherKey(0x23));
        assertBytes(code, 0x40, 0x12, 0x34, 2, 0xfd);
    }

    @Test
    public void rejectsInvalidProgramsWithSourcePositionsAndNoOutput() throws IOException {
        assertError("include \nnop", "Expected include filename", 1);
        assertError("org 100h\nmov [bx], 1", "Specify BYTE PTR", 2);
        assertError("org 100h\nmov al, 256", "Value out of range", 2);
        assertError("org 100h\nmov ax, [sp]", "Invalid 8086 address registers", 2);
        assertError("org 100h\nmov ax, [bx+bp]", "Invalid 8086 address registers", 2);
        assertError("org 100h\nmov al, word ptr [bx]", "Operand sizes", 2);
        assertError("org 100h\nmov ax, [bx+]", "", 2);
        assertError("org 100h\nshl ax, 2", "Invalid operands", 2);
        assertError("org 100h\npush 1", "Invalid operands", 2);
        assertError("org 100h\npop al", "Invalid operands", 2);
        assertError("org 100h\nsetmoc al, 1", "Invalid operands", 2);
        assertError("org 100h\nlea ax, bl", "Invalid operands", 2);
        assertError("org 100h\njmp 10000h", "Branch target outside", 2);
        assertError("org 100h\njz remote\norg 200h\nremote: hlt", "Short branch out of range", 2);
        assertError("org 100h\ncall Missing", "Undefined symbol Missing", 2);
        assertError("org 100h\nlabel: db 0\nLABEL: hlt", "Duplicate symbol LABEL", 3);
        assertError("org 100h\nvalue equ value+1", "Circular EQU", 2);
        assertError("org 100h\n dw 0\norg 101h\n db 0", "Output overlaps", 4);
        assertError("org 0ffffh\n dw 0", "Output exceeds", 2);
    }

    @Test
    public void expandsForwardAndNestedMacroCallsWith8086Operands() throws IOException {
        TestCompilation compilation = compile(
                "org 100h\n"
                        + "start: STORE_WORD es:[bx+si+4], (2 + 3) * 4\n"
                        + "zero_dx\n"
                        + "load_address si, message\n"
                        + "message db 'X'\n"
                        + "store_word macro destination, value\n"
                        + "  store_inner destination, VALUE\n"
                        + "endm\n"
                        + "store_inner macro destination, value\n"
                        + "  mov word ptr destination, value\n"
                        + "endm\n"
                        + "zero_dx macro\n"
                        + "  xor dx, dx\n"
                        + "endm\n"
                        + "load_address macro destination, target\n"
                        + "  mov destination, OFFSET target\n"
                        + "endm\n"
                        + "unused macro\n"
                        + "  db 99\n"
                        + "endm\n"
                        + "end start");
        NavigableMap<Integer, Byte> code = compilation.code();
        assertBytes(code, 0x100, 0x26, 0xc7, 0x40, 4, 20, 0, 0x31, 0xd2, 0xbe, 0x0b, 1, 'X');
        assertEquals(Integer.valueOf(0x10b), code.lastKey());
        assertEquals(0x100, compilation.program.orElseThrow().getEntryPoint().orElseThrow());
    }

    @Test
    public void allocatesDistinctLocalLabelsOnEveryMacroCall() throws IOException {
        TestCompilation compilation = compile(
                "org 100h\n"
                        + "??0: nop\n"
                        + "step_over macro destination\n"
                        + "  local skip_data\n"
                        + "  jmp short skip_data\n"
                        + "  db 0ffh\n"
                        + "skip_data: inc destination\n"
                        + "endm\n"
                        + "step_over ax\n"
                        + "step_over bx\n"
                        + "jmp short ??0\n");
        assertBytes(compilation.code(), 0x100, 0x90, 0xeb, 1, 0xff, 0x40, 0xeb, 1, 0xff, 0x43, 0xeb, 0xf5);
    }

    @Test
    public void expandsAngleBracketArgumentsWithoutReplacingQuotedText() throws IOException {
        TestCompilation compilation = compile(
                "org 100h\n"
                        + "packet macro payload, suffix\n"
                        + "  db payload, suffix, 'suffix'\n"
                        + "endm\n"
                        + "packet <1, 2 DUP (3, 4), 'a,b'>, '!'\n");
        assertBytes(compilation.code(), 0x100, 1, 3, 4, 3, 4, 'a', ',', 'b', '!', 's', 'u', 'f', 'f', 'i', 'x');
    }

    @Test
    public void expandsTheLocationCounterAndPreservesLabelsOnEmptyCalls() throws IOException {
        TestCompilation compilation = compile(
                "org 100h\n"
                        + "empty macro\nendm\n"
                        + "emit_offset macro base\n  db $ - base\nendm\n"
                        + "start: empty\n"
                        + "emit_offset start\n"
                        + "emit_offset start\n"
                        + "end start\n");
        assertBytes(compilation.code(), 0x100, 0, 1);
        assertEquals(0x100, compilation.program.orElseThrow().getEntryPoint().orElseThrow());
    }

    @Test
    public void rejectsInvalidMacroDefinitionsAndCallsAtTheirSourceLocations() throws IOException {
        assertError("missing_macro ax\n", "Undefined macro missing_macro", 1);
        assertError("put_byte macro value\n  db value\nendm\nput_byte\n", "expects 1 argument(s), got 0", 4);
        assertError("put_byte macro value\n  db value\nendm\nput_byte 1, 2\n", "expects 1 argument(s), got 2", 4);
        assertError("repeat_it macro\n  repeat_it\nendm\nrepeat_it\n", "Recursive macro call repeat_it", 4);
        assertError("outer macro\n  inner\nendm\ninner macro\n  outer\nendm\nouter\n", "Recursive macro call outer", 7);
        assertError("duplicate macro\nendm\nDUPLICATE macro\nendm", "Duplicate macro DUPLICATE", 3);
        assertError("duplicate macro value, VALUE\nendm", "Duplicate macro parameter or local name", 1);
        assertError("reserved_name macro\nendm\nreserved_name: nop", "Duplicate symbol reserved_name", 3);
        assertError("bad macro source\n  mov ax, source\nendm\nbad < >", "", 4);
        assertError("bad macro source\n  pop source\nendm\nbad al", "Invalid operands", 4);
        assertError("incomplete macro\n  nop", "", 2);
        assertError("endm\n", "", 1);
    }

    @Test
    public void reportsAllSyntaxErrorsOfAFile() throws IOException {
        TestCompilation compilation = compile("mov ax,\nnop\nmov bx,\n");

        assertEquals(List.of(1, 3), compilation.errors.stream()
                .map(error -> error.getPosition().orElseThrow().getLine()).collect(Collectors.toList()));
    }

    @Test
    public void annotatesLabelsSourceLinesAndComments() throws IOException {
        TestCompilation compilation = compile("org 100h\n"
                + "; \uD83D\uDCBE alone\n"
                + "limit equ 5\n"
                + "start: mov ax, limit ;; \uD83D\uDCBE load\n"
                + "text db ';', 1 ; data\n"
                + "clear macro\n  xor ax, ax\n  cwd\nendm\n"
                + "clear\n");

        assertEquals(List.of(
                "100-101 LABEL start", "103-104 LABEL text",
                "100-103 SOURCE start: mov ax, limit", "100-101 COMMENT \uD83D\uDCBE load",
                "103-105 SOURCE text db ';', 1", "103-104 COMMENT data",
                "105-108 SOURCE clear"
        ).stream().sorted().collect(Collectors.toList()), compilation.annotations.stream()
                .map(a -> String.format("%x-%x %s %s", a.getStart(), a.getEnd(), a.getKind(), a.getText()))
                .sorted().collect(Collectors.toList()));
    }

    @Test
    public void editorRecognizesLabelsOnlyAtTheBeginningOfALine() {
        String source = "; \uD83D\uDCBE\nfirst: second : jmp segment:start\nitem db 1\n es:\n";
        List<Token> labels = lex(source).stream().filter(token -> token.getType() == TokenType.LABEL)
                .collect(Collectors.toList());

        assertEquals(List.of("first", "second"), labels.stream().map(Token::getText).collect(Collectors.toList()));
        assertEquals(List.of(source.indexOf("first"), source.indexOf("second")),
                labels.stream().map(Token::getOffset).collect(Collectors.toList()));
    }

    @Test
    public void editorRecognizesBareAndQuotedIncludePaths() {
        String source = "start: INCLUDE ..\\Parts\\Boot.inc ; bare path\r\n"
                + "include \"Parts/Double Space.inc\"\r\n"
                + "include 'Parts/It''s Here.inc'\r\n"
                + "db 'plain literal'\r\n";

        List<Token> tokens = lex(source);

        assertEquals(List.of("..\\Parts\\Boot.inc", "\"Parts/Double Space.inc\"", "'Parts/It''s Here.inc'"),
                texts(tokens, TokenType.INCLUDE_PATH));
        assertEquals(List.of("'plain literal'"), texts(tokens, TokenType.LITERAL));
        assertEquals(List.of("; bare path"), texts(tokens, TokenType.COMMENT));
        assertEquals(source, tokens.stream().map(Token::getText).collect(Collectors.joining()));
    }

    private static List<String> texts(List<Token> tokens, TokenType type) {
        return tokens.stream().filter(token -> token.getType() == type).map(Token::getText)
                .collect(Collectors.toList());
    }

    private static List<Token> lex(String source) {
        LexicalAnalyzer lexer = new EditorLexer();
        lexer.reset(source);
        List<Token> tokens = new ArrayList<>();
        for (Token token = lexer.next(); token.getType() != TokenType.EOF; token = lexer.next()) {
            tokens.add(token);
        }
        return tokens;
    }

    private void assertError(String source, String problem, int line) throws IOException {
        assertError(compile(source), problem, line);
    }

    private TestCompilation compile(String source) throws IOException {
        Path directory = temp.newFolder().toPath();
        Path input = Files.writeString(directory.resolve("program.asm"), source);
        return compile(input);
    }

    private TestCompilation compile(Path input) {
        return compile(input, List.of());
    }

    private TestCompilation compile(Path input, List<Path> searchFolders) {
        Capture<CompilerContext<ByteCode>> registered = newCapture();
        ContextPool contexts = createMock(ContextPool.class);
        contexts.register(eq(CompilerContext.class), capture(registered));
        List<Annotation> added = new ArrayList<>();
        Annotations annotations = createNiceMock(Annotations.class);
        expect(annotations.add(anyInt(), anyInt(), anyObject(), anyString(), anyObject())).andAnswer(() -> {
            Object[] arguments = getCurrentArguments();
            Annotation annotation = Annotation.ofPlugin(0, (int) arguments[0], (int) arguments[1],
                    (Annotations.Kind) arguments[2], (String) arguments[3], (SourceCodePosition) arguments[4]);
            added.add(annotation);
            return annotation;
        }).anyTimes();
        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(contexts).anyTimes();
        expect(api.getAnnotations()).andReturn(annotations).anyTimes();
        replay(contexts, annotations, api);

        Assembler8086 compiler = new Assembler8086(1, api, CommandLineApplication.NO_SETTINGS);
        List<CompilerMessage> errors = new ArrayList<>();
        List<CompilerMessage> warnings = new ArrayList<>();
        compiler.addCompilerListener(new CompilerListener() {
            @Override
            public void onMessage(CompilerMessage message) {
                if (message.getType() == CompilerMessage.Type.ERROR) {
                    errors.add(message);
                } else if (message.getType() == CompilerMessage.Type.WARNING) {
                    warnings.add(message);
                }
            }
        });

        Path output = input.resolveSibling("program.hex");
        boolean success = compiler.compile(input, output, searchFolders);
        return new TestCompilation(success, registered.getValue().getCompiledProgram(), output, errors, warnings, added);
    }

    private static final class TestCompilation {
        final boolean success;
        final Optional<CompiledProgram<ByteCode>> program;
        final Path output;
        final List<CompilerMessage> errors;
        final List<CompilerMessage> warnings;
        final List<Annotation> annotations;

        TestCompilation(boolean success, Optional<CompiledProgram<ByteCode>> program, Path output,
                        List<CompilerMessage> errors, List<CompilerMessage> warnings,
                        List<Annotation> annotations) {
            this.success = success;
            this.program = program;
            this.output = output;
            this.errors = errors;
            this.warnings = warnings;
            this.annotations = annotations;
        }

        NavigableMap<Integer, Byte> code() throws IOException {
            assertTrue(errors.toString(), success);
            return IntelHEX.parse(output).getCode();
        }
    }
}
