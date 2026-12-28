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
package net.emustudio.plugins.compiler.rasp;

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
import net.emustudio.plugins.memory.rasp.api.RaspLabel;
import net.emustudio.plugins.memory.rasp.api.RaspProgram;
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
import java.util.Map;
import java.util.TreeMap;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class CompilerTest {
    private static final int READ = 1;
    private static final int JMP = 15;
    private static final int JZ = 16;
    private static final int JGTZ = 17;
    private static final int HALT = 18;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private final List<CompilerMessage> messages = new ArrayList<>();
    private CompilerRASP compiler;
    private CompilerContext<RaspProgram> context;
    private Annotations annotations;
    private Path source;
    private Path output;

    @SuppressWarnings("unchecked")
    @Before
    public void setUp() {
        Capture<CompilerContext<RaspProgram>> capturedContext = newCapture();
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

        compiler = new CompilerRASP(0L, applicationApi, CommandLineApplication.NO_SETTINGS);
        compiler.addCompilerListener(new CompilerListener() {
            @Override
            public void onMessage(CompilerMessage message) {
                messages.add(message);
            }
        });
        compiler.initialize();
        verify(pool);
        context = capturedContext.getValue();

        source = folder.getRoot().toPath().resolve("program.rasp");
        output = folder.getRoot().toPath().resolve("program.brasp");
    }

    private boolean compile(String content) throws Exception {
        Files.writeString(source, content, StandardCharsets.UTF_8);
        return compiler.compile(source, output);
    }

    private RaspProgram program() {
        return context.getCompiledProgram().orElseThrow().getPayload();
    }

    private void assertProgram(int address, int... cells) {
        Map<Integer, Integer> expected = new TreeMap<>();
        for (int i = 0; i < cells.length; i++) {
            expected.put(address + i, cells[i]);
        }
        assertEquals(expected, program().getCells());
    }

    private CompilerMessage firstError() {
        return messages.stream()
                .filter(message -> message.getType() == CompilerMessage.Type.ERROR)
                .findFirst()
                .orElseThrow();
    }

    @Test
    public void testREAD() throws Exception {
        assertTrue(compile("READ 5"));
        assertProgram(20, READ, 5);
    }

    @Test
    public void testWRITE() throws Exception {
        assertTrue(compile("WRITE =3\nWRITE 4"));
        assertProgram(20, 2, 3, 3, 4);
    }

    @Test
    public void testLOAD() throws Exception {
        assertTrue(compile("LOAD =6\nLOAD 7"));
        assertProgram(20, 4, 6, 5, 7);
    }

    @Test
    public void testSTORE() throws Exception {
        assertTrue(compile("STORE 65535"));
        assertProgram(20, 6, 65535);
    }

    @Test
    public void testArithmetic() throws Exception {
        assertTrue(compile("ADD =2\nADD 99\nSUB =3\nSUB 229\nMUL =-5\nMUL 229\nDIV =0\nDIV 0x10"));
        assertProgram(20, 7, 2, 8, 99, 9, 3, 10, 229, 11, -5, 12, 229, 13, 0, 14, 16);
    }

    @Test
    public void testHALT() throws Exception {
        assertTrue(compile("halt"));
        assertProgram(20, HALT);
    }

    @Test
    public void testJumps() throws Exception {
        assertTrue(compile("org 22\nSTART: jmp HERE\njz start\nHERE: jgtz Here\nhalt"));

        assertProgram(22, JMP, 26, JZ, 22, JGTZ, 26, HALT);
        assertEquals(List.of(new RaspLabel(22, "START"), new RaspLabel(26, "HERE")), program().getLabels());
    }

    @Test
    public void testEntryPointIsTheFirstInstruction() throws Exception {
        assertTrue(compile("<input> 1 -2 0x10\norg 105\nhalt\norg 3\nhalt"));

        CompiledProgram<RaspProgram> compiled = context.getCompiledProgram().orElseThrow();
        assertEquals(105, compiled.getEntryPoint().orElseThrow());
        assertEquals(105, compiled.getPayload().getEntryPoint());
        assertEquals(List.of(1, -2, 16), compiled.getPayload().getInputs());
    }

    @Test
    public void testDefaultEntryPointLeavesRoomForRegisters() throws Exception {
        assertTrue(compile("; nothing"));

        assertEquals(20, context.getCompiledProgram().orElseThrow().getEntryPoint().orElseThrow());
    }

    @Test
    public void testOutputFileHoldsTheProgram() throws Exception {
        assertTrue(compile("<input> 7\norg 5\nloop: read 1\njmp loop"));

        CompiledProgram<RaspProgram> compiled = context.getCompiledProgram().orElseThrow();
        assertEquals(output, compiled.getOutputFile());
        assertEquals(compiled.getPayload(), RaspProgram.load(output));
    }

    @Test
    public void testNegativeRegisterIsAnError() throws Exception {
        assertFalse(compile("halt\nSTORE -2"));

        CompilerMessage error = firstError();
        assertTrue(error.getText().contains("Register"));
        assertEquals(2, error.getPosition().orElseThrow().getLine());
        assertEquals(6, error.getPosition().orElseThrow().getColumn());
        assertTrue(context.getCompiledProgram().isEmpty());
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
        assertFalse(compile("label:\nLabel:"));

        assertEquals(2, firstError().getPosition().orElseThrow().getLine());
    }

    @Test
    public void testOriginOutOfMemoryIsAnError() throws Exception {
        assertFalse(compile("org 65536"));

        assertTrue(firstError().getText().contains("65536"));
    }

    @Test
    public void testProgramOverTheEndOfMemoryIsAnError() throws Exception {
        assertFalse(compile("org 65535\nload =1"));

        assertEquals(2, firstError().getPosition().orElseThrow().getLine());
    }

    @Test
    public void testOverlappingInstructionsAreAnError() throws Exception {
        assertFalse(compile("org 30\nload =1\norg 31\nhalt"));

        CompilerMessage error = firstError();
        assertTrue(error.getText().contains("31"));
        assertEquals(4, error.getPosition().orElseThrow().getLine());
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
        expect(annotations.add(eq(5), eq(7), eq(Annotations.Kind.SOURCE), eq("ok: load =1 ; one"), anyObject()))
                .andReturn(null).once();
        expect(annotations.add(eq(7), eq(8), eq(Annotations.Kind.SOURCE), eq("halt"), anyObject()))
                .andReturn(null).once();
        expect(annotations.add(eq(5), eq(6), eq(Annotations.Kind.LABEL), eq("ok"), capture(position)))
                .andReturn(null).once();
        replay(annotations);

        assertTrue(compile("org 5\n  ok: load =1 ; one\nhalt\n"));

        verify(annotations);
        assertEquals(2, position.getValue().getLine());
        assertEquals(2, position.getValue().getColumn());
    }

    @Test
    public void testAllExamplesCompile() throws Exception {
        int count = 0;
        try (DirectoryStream<Path> examples = Files.newDirectoryStream(Path.of("src/main/examples"), "*.rasp")) {
            for (Path example : examples) {
                Path exampleOutput = folder.getRoot().toPath().resolve(example.getFileName() + ".brasp");
                assertTrue(example + ": " + messages, compiler.compile(example, exampleOutput));
                count++;
            }
        }
        assertEquals(6, count);
    }

    @Test
    public void testFactorialExample() throws Exception {
        assertTrue(compiler.compile(Path.of("src/main/examples/factorial.rasp"), output));

        assertProgram(5,
                4, 1, 6, 2, 6, 3, 1, 1, 5, 1, JGTZ, 19, JMP, 37,
                5, 3, 10, 1, JZ, 37, 5, 3, 7, 1, 6, 3, 12, 2, 6, 2, JMP, 19,
                3, 2, HALT
        );
        assertEquals(List.of(new RaspLabel(19, "ok"), new RaspLabel(37, "finish")), program().getLabels());
        assertEquals(5, program().getEntryPoint());
        assertTrue(program().getInputs().isEmpty());
    }

    @Test
    public void testVersionIsFromTheBuild() {
        assertFalse(compiler.getDescriptor().getVersion().contains("@"));
    }

    @Test
    public void testLexerMapsTokenTypes() {
        LexicalAnalyzer lexer = compiler.createLexer();
        lexer.reset("x: load =5 ; c\norg 3\njmp x $");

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
