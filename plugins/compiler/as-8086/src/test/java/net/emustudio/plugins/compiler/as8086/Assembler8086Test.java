/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler.IncludeReference;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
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
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class Assembler8086Test {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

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
        assertSourceAt(compilation.program.orElseThrow(), 0x101, new SourceCodePosition(2, 0, outer.toString()));
        assertSourceAt(compilation.program.orElseThrow(), 0x103, new SourceCodePosition(1, 0, nested.toString()));
        assertSourceAt(compilation.program.orElseThrow(), 0x104, new SourceCodePosition(3, 14, nested.toString()));
        assertSourceAt(compilation.program.orElseThrow(), 0x105, new SourceCodePosition(5, 0, outer.toString()));
        assertSourceAt(compilation.program.orElseThrow(), 0x107, new SourceCodePosition(4, 0, input.toString()));
        assertSourceAt(compilation.program.orElseThrow(), 0x10a, new SourceCodePosition(1, 0, tail.toString()));
        assertSourceAt(compilation.program.orElseThrow(), 0x10b, new SourceCodePosition(1, 0, tail.toString()));
    }

    @Test
    public void mapsAnExpandedMacroToItsCallInAnIncludedFile() throws IOException {
        Path directory = temp.newFolder().toPath();
        Path caller = Files.writeString(directory.resolve("Caller.inc"), "; use the main source macro\nemit_byte 12h\n");
        Path input = Files.writeString(directory.resolve("program.asm"),
                "include Caller.inc\nemit_byte macro value\n  db value\nendm\nhlt\n");

        TestCompilation compilation = compile(input);

        assertBytes(compilation.code(), 0, 0x12, 0xf4);
        assertSourceAt(compilation.program.orElseThrow(), 0, new SourceCodePosition(2, 0, caller.toString()));
    }

    @Test
    public void reportsMissingNestedIncludeAtTheDirective() throws IOException {
        Path directory = temp.newFolder().toPath();
        Path outer = Files.writeString(directory.resolve("Outer.inc"), "; nested reference\n  include Missing.inc");
        Path input = Files.writeString(directory.resolve("program.asm"), "include Outer.inc");

        TestCompilation compilation = compile(input);

        assertEquals(new SourceCodePosition(2, 2, outer.toString()),
                assertError(compilation, "Could not read include file Missing.inc", 2));
    }

    @Test
    public void reportsIncludeCycleAtTheClosingDirective() throws IOException {
        Path directory = temp.newFolder().toPath();
        Path sections = Files.createDirectory(directory.resolve("Sections"));
        Path outer = Files.writeString(sections.resolve("Outer.inc"), "db 1\ninclude ../program.asm");
        Path input = Files.writeString(directory.resolve("program.asm"), "include Sections/Outer.inc");

        TestCompilation compilation = compile(input);

        assertEquals(new SourceCodePosition(2, 0, outer.toString()),
                assertError(compilation, "Include cycle involving ../program.asm", 2));
    }

    @Test
    public void reportsSyntaxErrorsOnTheIncludedSourceLine() throws IOException {
        Path directory = temp.newFolder().toPath();
        Path included = Files.writeString(directory.resolve("Broken.inc"), "nop\nmov ax,\n");
        Path input = Files.writeString(directory.resolve("program.asm"), "include Broken.inc");

        TestCompilation compilation = compile(input);

        SourceCodePosition error = assertError(compilation, "", 2);
        assertEquals(included.toString(), error.fileName);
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

        assertEquals(new SourceCodePosition(2, 3, included.toString()),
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
        assertError("org 100h\nmov cs, ax", "Invalid operands", 2);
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
        assertError("bad macro source\n  push source\nendm\nbad al", "Invalid operands", 4);
        assertError("incomplete macro\n  nop", "", 2);
        assertError("endm\n", "", 1);
    }

    @Test
    public void editorTokensIdentifyDeclarationsAtUtf16Offsets() {
        String source = "; \uD83D\uDCBE\nstart: cli\nitem db 1\nconstant equ 2\n";
        Assembler8086 compiler = new Assembler8086(1, ApplicationApi.UNAVAILABLE, PluginSettings.UNAVAILABLE);
        List<Token> tokens = compiler.createLexer().analyze(source);
        List<Token> declarations = tokens.stream().filter(token -> token.getType() == Token.SYMBOL_DEFINITION)
                .collect(Collectors.toList());
        assertEquals(List.of("start", "item", "constant"),
                declarations.stream().map(Token::getSymbolName).collect(Collectors.toList()));
        assertEquals("start:", declarations.get(0).getText());
        assertEquals(source.indexOf("start"), declarations.get(0).getOffset());
        assertTrue(tokens.stream().anyMatch(token -> token.getType() == Token.COMMENT));
    }

    @Test
    public void editorLinksBareAndQuotedIncludesAtUtf16Offsets() throws IOException {
        Path directory = temp.newFolder().toPath();
        Path sourceFile = directory.resolve("code/program.asm");
        String source = "; \uD83D\uDCBE\r\n"
                + "start: INCLUDE ..\\Parts\\Boot.inc ; bare path\r\n"
                + "include \"Parts/Double Space.inc\"\r\n"
                + "include 'Parts/It''s Here.inc'\r\n"
                + "db 'plain literal'\r\n";
        Assembler8086 compiler = new Assembler8086(1, ApplicationApi.UNAVAILABLE, PluginSettings.UNAVAILABLE);

        List<IncludeReference> links = compiler.findIncludes(sourceFile, source);
        assertEquals(List.of(directory.resolve("Parts/Boot.inc"),
                        sourceFile.resolveSibling("Parts/Double Space.inc"),
                        sourceFile.resolveSibling("Parts/It's Here.inc")),
                links.stream().map(link -> link.target).collect(Collectors.toList()));
        assertEquals(List.of("..\\Parts\\Boot.inc", "Parts/Double Space.inc", "Parts/It''s Here.inc"),
                links.stream().map(link -> source.substring(link.startOffset, link.endOffset))
                        .collect(Collectors.toList()));

        List<Token> tokens = compiler.createLexer().analyze(source);
        assertEquals(List.of("..\\Parts\\Boot.inc", "Parts/Double Space.inc", "Parts/It's Here.inc"),
                tokens.stream().filter(token -> token.getType() == Token.INCLUDE_PATH)
                        .map(Token::getReferencedFile).collect(Collectors.toList()));
        assertTrue(tokens.stream().anyMatch(token -> token.getType() == Token.LITERAL
                && token.getText().equals("'plain literal'")));
    }

    @Test
    public void editorSkipsInvalidIncludeLinks() throws IOException {
        Path sourceFile = temp.newFolder().toPath().resolve("program.asm");
        String source = "include \ninclude ''\ninclude bad\0path\ninclude Working.inc\n";
        Assembler8086 compiler = new Assembler8086(1, ApplicationApi.UNAVAILABLE, PluginSettings.UNAVAILABLE);

        List<IncludeReference> links = compiler.findIncludes(sourceFile, source);

        assertEquals(1, links.size());
        assertEquals(sourceFile.resolveSibling("Working.inc"), links.get(0).target);
    }

    @Test
    public void editorHighlightsMacroBlocksAndIdentifiesDeclarations() {
        String source = "; \uD83D\uDCBE\nload_value macro destination, value\n  mov destination, value\nendm\nload_value ax, 1\n";
        Assembler8086 compiler = new Assembler8086(1, ApplicationApi.UNAVAILABLE, PluginSettings.UNAVAILABLE);
        List<Token> tokens = compiler.createLexer().analyze(source);
        List<Token> declarations = tokens.stream().filter(token -> token.getType() == Token.SYMBOL_DEFINITION)
                .collect(Collectors.toList());
        assertEquals(List.of("load_value", "destination", "value"),
                declarations.stream().map(Token::getSymbolName).collect(Collectors.toList()));
        assertEquals(source.indexOf("load_value"), declarations.get(0).getOffset());
        assertTrue(tokens.stream().anyMatch(token -> token.getType() == Token.BLOCK_START && token.getText().equals("macro")));
        assertTrue(tokens.stream().anyMatch(token -> token.getType() == Token.BLOCK_END && token.getText().equals("endm")));
    }

    private void assertError(String source, String problem, int line) throws IOException {
        assertError(compile(source), problem, line);
    }

    private static SourceCodePosition assertError(TestCompilation compilation, String problem, int line) {
        CompilerMessage error = compilation.errors.get(0);
        assertTrue(error.getFormattedMessage(), error.getFormattedMessage().contains(problem));
        SourceCodePosition position = error.getPosition().orElseThrow();
        assertEquals(line, position.line);
        assertFalse(Files.exists(compilation.output));
        assertNotNull(compilation.failure);
        assertTrue(compilation.program.isEmpty());
        return position;
    }

    private TestCompilation compile(String source) throws IOException {
        Path directory = temp.newFolder().toPath();
        Path input = Files.writeString(directory.resolve("program.asm"), source);
        return compile(input);
    }

    private TestCompilation compile(Path input) {
        Capture<CompilerContext<ByteCode>> registered = newCapture();
        ContextPool contexts = createMock(ContextPool.class);
        contexts.register(eq(1L), capture(registered), eq(CompilerContext.class));
        replay(contexts);
        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(contexts).anyTimes();
        replay(api);
        Assembler8086 compiler = new Assembler8086(1, api, PluginSettings.UNAVAILABLE);
        List<CompilerMessage> errors = new ArrayList<>();
        compiler.addCompilerListener(message -> {
            if (message.getType() == CompilerMessage.Type.ERROR) errors.add(message);
        });

        Path output = input.resolveSibling("program.hex");
        CompilerContext<ByteCode> context = registered.getValue();
        AtomicReference<CompiledProgram<ByteCode>> published = new AtomicReference<>();
        context.addPublicationListener((program, loadable) -> published.set(program));
        try {
            compiler.compile(input, Optional.empty());
            return new TestCompilation(null, Optional.ofNullable(published.get()), output, errors);
        } catch (CompileException failure) {
            return new TestCompilation(failure, Optional.ofNullable(published.get()), output, errors);
        }
    }

    private static void assertSourceAt(CompiledProgram<ByteCode> program, int address, SourceCodePosition expected) {
        List<SourceCodePosition> sources = program.getSourceMappings().stream()
                .filter(entry -> entry.start <= address && address < entry.end && entry.kind.equals("source"))
                .map(entry -> entry.source).collect(Collectors.toList());
        assertEquals(Integer.toHexString(address), List.of(expected), sources);
    }

    private static void assertBytes(NavigableMap<Integer, Byte> code, int address, int... expected) {
        for (int i = 0; i < expected.length; i++) {
            assertEquals(Integer.toHexString(address + i), Byte.valueOf((byte) expected[i]), code.get(address + i));
        }
    }

    private static final class TestCompilation {
        final CompileException failure;
        final Optional<CompiledProgram<ByteCode>> program;
        final Path output;
        final List<CompilerMessage> errors;

        TestCompilation(CompileException failure, Optional<CompiledProgram<ByteCode>> program, Path output,
                        List<CompilerMessage> errors) {
            this.failure = failure;
            this.program = program;
            this.output = output;
            this.errors = errors;
        }

        NavigableMap<Integer, Byte> code() throws IOException {
            assertNull(errors.toString(), failure);
            return IntelHEX.parse(output).getCode();
        }
    }
}
