/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.compiler.ram;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.compiler.TokenType;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamLabel;
import net.emustudio.plugins.memory.ram.api.RamProgram;
import net.emustudio.plugins.memory.ram.api.RamValue;
import org.easymock.Capture;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static net.emustudio.plugins.memory.ram.api.RamInstruction.Direction.CONSTANT;
import static net.emustudio.plugins.memory.ram.api.RamInstruction.Direction.DIRECT;
import static net.emustudio.plugins.memory.ram.api.RamInstruction.Direction.INDIRECT;
import static net.emustudio.plugins.memory.ram.api.RamInstruction.Opcode.*;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class CompilerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private final List<CompilerMessage> messages = new ArrayList<>();
    private CompilerRAM compiler;
    private CompilerContext<RamProgram> context;
    private Annotations annotations;
    private Path source;
    private Path output;

    @SuppressWarnings("unchecked")
    @Before
    public void setUp() {
        Capture<CompilerContext<RamProgram>> capturedContext = newCapture();
        ContextPool pool = createMock(ContextPool.class);
        pool.register(eq(CompilerContext.class), capture(capturedContext));
        expectLastCall().once();
        replay(pool);

        annotations = createNiceMock(Annotations.class);
        replay(annotations);
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(pool).anyTimes();
        expect(applicationApi.getAnnotations()).andReturn(annotations).anyTimes();
        replay(applicationApi);

        compiler = new CompilerRAM(0L, applicationApi, CommandLineApplication.NO_SETTINGS);
        compiler.addCompilerListener(new CompilerListener() {
            @Override
            public void onMessage(CompilerMessage message) {
                messages.add(message);
            }
        });
        compiler.initialize();
        verify(pool);
        context = capturedContext.getValue();

        source = folder.getRoot().toPath().resolve("program.ram");
        output = folder.getRoot().toPath().resolve("program.bram");
    }

    private boolean compile(String content) throws Exception {
        Files.writeString(source, content, StandardCharsets.UTF_8);
        return compiler.compile(source, output);
    }

    private RamProgram program() {
        return context.getCompiledProgram().orElseThrow().getPayload();
    }

    private void assertProgram(RamInstruction... instructions) {
        assertEquals(List.of(instructions), program().getInstructions());
    }

    private CompilerMessage firstError() {
        return messages.stream()
                .filter(message -> message.getType() == CompilerMessage.Type.ERROR)
                .findFirst()
                .orElseThrow();
    }

    @Test
    public void testREAD() throws Exception {
        assertTrue(compile("READ 5\nREAD *6"));

        assertProgram(
                RamInstruction.of(READ, DIRECT, RamValue.number(5)),
                RamInstruction.of(READ, INDIRECT, RamValue.number(6))
        );
    }

    @Test
    public void testWRITE() throws Exception {
        assertTrue(compile("WRITE =3\nWRITE 4\nWRITE *8"));

        assertProgram(
                RamInstruction.of(WRITE, CONSTANT, RamValue.number(3)),
                RamInstruction.of(WRITE, DIRECT, RamValue.number(4)),
                RamInstruction.of(WRITE, INDIRECT, RamValue.number(8))
        );
    }

    @Test
    public void testLOAD() throws Exception {
        assertTrue(compile("LOAD ='hello'\nLOAD 7\nLOAD *11"));

        assertProgram(
                RamInstruction.of(LOAD, CONSTANT, RamValue.string("hello")),
                RamInstruction.of(LOAD, DIRECT, RamValue.number(7)),
                RamInstruction.of(LOAD, INDIRECT, RamValue.number(11))
        );
    }

    @Test
    public void testSTORE() throws Exception {
        assertTrue(compile("STORE 111111112\nSTORE *55\n"));

        assertProgram(
                RamInstruction.of(STORE, DIRECT, RamValue.number(111111112)),
                RamInstruction.of(STORE, INDIRECT, RamValue.number(55))
        );
    }

    @Test
    public void testArithmetic() throws Exception {
        assertTrue(compile("ADD =\"omg omg\"\nSUB 229\nMUL *2453\nDIV =-2"));

        assertProgram(
                RamInstruction.of(ADD, CONSTANT, RamValue.string("omg omg")),
                RamInstruction.of(SUB, DIRECT, RamValue.number(229)),
                RamInstruction.of(MUL, INDIRECT, RamValue.number(2453)),
                RamInstruction.of(DIV, CONSTANT, RamValue.number(-2))
        );
    }

    @Test
    public void testNumbersInAllRadixes() throws Exception {
        assertTrue(compile("load =0x1F\nload =1Fh\nload =17o\nload =101b\nload =12d"));

        assertProgram(
                RamInstruction.of(LOAD, CONSTANT, RamValue.number(31)),
                RamInstruction.of(LOAD, CONSTANT, RamValue.number(31)),
                RamInstruction.of(LOAD, CONSTANT, RamValue.number(15)),
                RamInstruction.of(LOAD, CONSTANT, RamValue.number(5)),
                RamInstruction.of(LOAD, CONSTANT, RamValue.number(12))
        );
    }

    @Test
    public void testJumps() throws Exception {
        assertTrue(compile("here: JMP here\nJZ There\nJGTZ there\nthere: HALT"));

        RamLabel here = new RamLabel(0, "here");
        RamLabel there = new RamLabel(3, "there");
        assertProgram(
                RamInstruction.jump(JMP, here),
                RamInstruction.jump(JZ, there),
                RamInstruction.jump(JGTZ, there),
                RamInstruction.halt()
        );
        assertEquals(List.of(here, there), program().getLabels());
    }

    @Test
    public void testLabelOnItsOwnLine() throws Exception {
        assertTrue(compile("jmp end\nend:\n\nhalt"));

        assertEquals(List.of(new RamLabel(1, "end")), program().getLabels());
    }

    @Test
    public void testInputs() throws Exception {
        assertTrue(compile("<input> 3 -4 'hello' \"world\" 0x10\nhalt"));

        assertEquals(List.of(
                RamValue.number(3), RamValue.number(-4), RamValue.string("hello"), RamValue.string("world"),
                RamValue.number(16)
        ), program().getInputs());
    }

    @Test
    public void testOutputFileHoldsTheProgram() throws Exception {
        assertTrue(compile("<input> 1\nloop: read 1\njmp loop"));

        CompiledProgram<RamProgram> compiled = context.getCompiledProgram().orElseThrow();
        assertEquals(output, compiled.getOutputFile());
        assertEquals(0, compiled.getEntryPoint().orElseThrow());
        assertEquals(compiled.getPayload(), RamProgram.load(output));
    }

    @Test
    public void testNegativeRegisterIsAnError() throws Exception {
        assertFalse(compile("halt\nSTORE -2"));

        CompilerMessage error = firstError();
        assertTrue(error.getText().contains("non-negative"));
        assertEquals(2, error.getPosition().orElseThrow().getLine());
        assertEquals(6, error.getPosition().orElseThrow().getColumn());
        assertTrue(context.getCompiledProgram().isEmpty());
    }

    @Test
    public void testTooBigNumberIsAnError() throws Exception {
        assertFalse(compile("load =99999999999"));

        assertTrue(firstError().getText().contains("99999999999"));
    }

    @Test
    public void testUndefinedLabelIsAnError() throws Exception {
        assertFalse(compile("halt\n  jmp nowhere"));

        CompilerMessage error = firstError();
        assertTrue(error.getText().contains("nowhere"));
        assertEquals(2, error.getPosition().orElseThrow().getLine());
        assertEquals(6, error.getPosition().orElseThrow().getColumn());
    }

    @Test
    public void testDuplicateLabelIsAnError() throws Exception {
        assertFalse(compile("loop: halt\nLOOP: halt"));

        CompilerMessage error = firstError();
        assertTrue(error.getText().contains("LOOP"));
        assertEquals(2, error.getPosition().orElseThrow().getLine());
    }

    @Test
    public void testSyntaxErrorIsReportedWithPosition() throws Exception {
        assertFalse(compile("halt\nread =5\n"));

        SourceCodePosition position = firstError().getPosition().orElseThrow();
        assertEquals(source, position.getFile());
        assertEquals(2, position.getLine());
        assertFalse(Files.exists(output));
    }

    @Test
    public void testInstructionsAndLabelsAreAnnotated() throws Exception {
        reset(annotations);
        Capture<SourceCodePosition> position = newCapture();
        expect(annotations.add(eq(0), eq(1), eq(Annotations.Kind.SOURCE), eq("halt"), anyObject()))
                .andReturn(null).once();
        expect(annotations.add(eq(1), eq(2), eq(Annotations.Kind.SOURCE), eq("loop: jmp loop ; again"), anyObject()))
                .andReturn(null).once();
        expect(annotations.add(eq(1), eq(2), eq(Annotations.Kind.LABEL), eq("loop"), capture(position)))
                .andReturn(null).once();
        replay(annotations);

        assertTrue(compile("halt\n  loop: jmp loop ; again\n"));

        verify(annotations);
        assertEquals(2, position.getValue().getLine());
        assertEquals(2, position.getValue().getColumn());
    }

    @Test
    public void testAllExamplesCompile() throws Exception {
        int count = 0;
        try (DirectoryStream<Path> examples = Files.newDirectoryStream(Path.of("src/main/examples"), "*.ram")) {
            for (Path example : examples) {
                Path exampleOutput = folder.getRoot().toPath().resolve(example.getFileName() + ".bram");
                assertTrue(example + ": " + messages, compiler.compile(example, exampleOutput));
                count++;
            }
        }
        assertEquals(7, count);
    }

    @Test
    public void testFactorialExample() throws Exception {
        assertTrue(compiler.compile(Path.of("src/main/examples/factorial.ram"), output));

        RamProgram program = program();
        assertEquals(List.of(RamValue.number(8)), program.getInputs());
        assertEquals(RamInstruction.of(READ, DIRECT, RamValue.number(1)), program.getInstructions().get(0));
        assertEquals(RamInstruction.jump(JGTZ, new RamLabel(6, "ok")), program.getInstructions().get(2));
        assertEquals(RamInstruction.halt(), program.getInstructions().get(program.getInstructions().size() - 1));
    }

    @Test
    public void testVersionIsFromTheBuild() {
        assertFalse(compiler.getDescriptor().getVersion().contains("@"));
    }

    @Test
    public void testLexerMapsTokenTypes() {
        LexicalAnalyzer lexer = compiler.createLexer();
        lexer.reset("x: load =5 ; c\n<input> 'a'\njmp x $");

        List<TokenType> types = new ArrayList<>();
        Token token;
        do {
            token = lexer.next();
            types.add(token.getType());
        } while (token.getType() != TokenType.EOF);

        assertEquals(List.of(
                TokenType.LABEL, TokenType.WHITESPACE, TokenType.RESERVED, TokenType.WHITESPACE, TokenType.OPERATOR,
                TokenType.LITERAL, TokenType.WHITESPACE, TokenType.COMMENT, TokenType.WHITESPACE,
                TokenType.PREPROCESSOR, TokenType.WHITESPACE, TokenType.LITERAL, TokenType.WHITESPACE,
                TokenType.RESERVED, TokenType.WHITESPACE, TokenType.IDENTIFIER, TokenType.WHITESPACE, TokenType.ERROR,
                TokenType.EOF
        ), types);
    }
}
