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
package net.emustudio.plugins.compiler.brainduck;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.plugins.ContextPool;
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
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class CompilerBrainduckTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private final List<CompilerMessage> messages = new ArrayList<>();
    private CompilerBrainduck compiler;
    private CompilerContext<ByteCode> context;
    private Annotations annotations;
    private Path source;
    private Path output;

    @SuppressWarnings("unchecked")
    @Before
    public void setUp() {
        Capture<CompilerContext<ByteCode>> capturedContext = newCapture();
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

        compiler = new CompilerBrainduck(0L, applicationApi, CommandLineApplication.NO_SETTINGS);
        compiler.addCompilerListener(new CompilerListener() {
            @Override
            public void onMessage(CompilerMessage message) {
                messages.add(message);
            }
        });
        compiler.initialize();
        verify(pool);
        context = capturedContext.getValue();

        source = folder.getRoot().toPath().resolve("program.b");
        output = folder.getRoot().toPath().resolve("program.hex");
    }

    private void compile(String content) throws Exception {
        Files.writeString(source, content, StandardCharsets.UTF_8);
        assertTrue(messages.toString(), compiler.compile(source, output));
    }

    private void assertProgram(int... bytes) {
        byte[] expected = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
            expected[i] = (byte) bytes[i];
        }
        CompiledProgram<ByteCode> program = context.getCompiledProgram().orElseThrow();
        assertEquals(1, program.getPayload().getBlocks().size());
        assertEquals(0, program.getPayload().getBlocks().get(0).getAddress());
        assertArrayEquals(expected, program.getPayload().getBlocks().get(0).getData());
    }

    @Test
    public void testVersionIsFromTheBuild() {
        assertFalse(compiler.getDescriptor().getVersion().contains("@"));
    }

    @Test
    public void testCompile() throws Exception {
        compile(";><+-.,[]");

        assertProgram(0, 1, 2, 3, 4, 5, 6, 7, 8, 0);
    }

    @Test
    public void testCompileProgramWithComments() throws Exception {
        compile(
                "Code:   Pseudo code:\n" +
                        ">>      Move the pointer to cell2\n" +
                        "[-]     Set cell2 to 0 \n" +
                        "<<      Move the pointer back to cell0\n" +
                        "[       While cell0 is not 0\n" +
                        "  -       Subtract 1 from cell0\n" +
                        "  >>      Move the pointer to cell2\n" +
                        "  +       Add 1 to cell2\n" +
                        "  <<      Move the pointer back to cell0\n" +
                        "]       End while"
        );

        assertProgram(1, 1, 7, 4, 8, 2, 2, 7, 4, 1, 1, 3, 2, 2, 8, 0);
    }

    @Test
    public void testProgramAfterCommentIsIgnored() throws Exception {
        compile("So this is the comment and program >>\n");

        assertProgram(0);
    }

    @Test
    public void testCompileEmptyEol() throws Exception {
        compile(";\n>");

        assertProgram(0, 1, 0);
    }

    @Test
    public void testOutputIsIntelHex() throws Exception {
        compile(">>");

        assertEquals(output, context.getCompiledProgram().orElseThrow().getOutputFile());
        assertEquals(List.of(":03000000010100FB", ":00000001FF"), Files.readAllLines(output));
    }

    @Test
    public void testProgramStartsAtZero() throws Exception {
        compile("+");

        assertEquals(0, context.getCompiledProgram().orElseThrow().getEntryPoint().orElseThrow());
    }

    @Test
    public void testFailedCompilationDoesNotPublishProgram() throws Exception {
        compile(">>");

        assertFalse(compiler.compile(folder.getRoot().toPath().resolve("nonexistent.b"), output));
        assertTrue(context.getCompiledProgram().isEmpty());
    }

    @Test
    public void testSourceLinesAreAnnotated() throws Exception {
        reset(annotations);
        Capture<SourceCodePosition> first = newCapture();
        Capture<SourceCodePosition> second = newCapture();
        expect(annotations.add(eq(0), eq(2), eq(Annotations.Kind.SOURCE), eq("+> move"), capture(first)))
                .andReturn(null).once();
        expect(annotations.add(eq(2), eq(5), eq(Annotations.Kind.SOURCE), eq("[-]"), capture(second)))
                .andReturn(null).once();
        replay(annotations);

        compile("comment\n  +> move\n[-]\n");

        verify(annotations);
        assertEquals(source, first.getValue().getFile());
        assertEquals(2, first.getValue().getLine());
        assertEquals(2, first.getValue().getColumn());
        assertEquals(3, second.getValue().getLine());
        assertEquals(0, second.getValue().getColumn());
    }

    @Test
    public void testLexerMapsTokenTypes() {
        LexicalAnalyzer lexer = compiler.createLexer();
        lexer.reset("+ [\ncomment\n");

        List<TokenType> types = new ArrayList<>();
        Token token;
        do {
            token = lexer.next();
            types.add(token.getType());
        } while (token.getType() != TokenType.EOF);

        assertEquals(List.of(
                TokenType.RESERVED, TokenType.WHITESPACE, TokenType.RESERVED, TokenType.COMMENT, TokenType.COMMENT,
                TokenType.EOF
        ), types);
    }

    @Test
    public void testAllTokensHaveType() {
        LexicalAnalyzer lexer = compiler.createLexer();
        lexer.reset(";><+-.,[] x\n");

        Token token;
        do {
            token = lexer.next();
            assertNotEquals(token.getText(), TokenType.ERROR, token.getType());
        } while (token.getType() != TokenType.EOF);
    }
}
