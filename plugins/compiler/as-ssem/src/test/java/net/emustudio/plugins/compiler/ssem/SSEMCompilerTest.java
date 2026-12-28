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
package net.emustudio.plugins.compiler.ssem;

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
import java.util.Arrays;
import java.util.List;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class SSEMCompilerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private final List<CompilerMessage> messages = new ArrayList<>();
    private SSEMCompiler compiler;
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
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(pool).anyTimes();
        expect(applicationApi.getAnnotations()).andReturn(annotations).anyTimes();
        replay(annotations, applicationApi);

        compiler = new SSEMCompiler(0L, applicationApi, CommandLineApplication.NO_SETTINGS);
        compiler.addCompilerListener(new CompilerListener() {
            @Override
            public void onMessage(CompilerMessage message) {
                messages.add(message);
            }
        });
        compiler.initialize();
        verify(pool);
        context = capturedContext.getValue();

        source = folder.getRoot().toPath().resolve("program.ssem");
        output = folder.getRoot().toPath().resolve("program.bssem");
    }

    private boolean compile(String content) throws Exception {
        Files.writeString(source, content, StandardCharsets.UTF_8);
        return compiler.compile(source, output);
    }

    private void assertProgram(int... bytes) throws Exception {
        byte[] expected = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
            expected[i] = (byte) bytes[i];
        }
        byte[] payload = context.getCompiledProgram().orElseThrow().getPayload().getBlocks().get(0).getData();
        assertArrayEquals(expected, Arrays.copyOf(payload, bytes.length));
        assertArrayEquals(expected, Arrays.copyOfRange(Files.readAllBytes(output), 4, 4 + bytes.length));
    }

    private CompilerMessage firstError() {
        return messages.stream()
                .filter(message -> message.getType() == CompilerMessage.Type.ERROR)
                .findFirst()
                .orElseThrow();
    }

    @Test
    public void testSTO() throws Exception {
        assertTrue(compile("00 STO 22\n"));
        assertProgram(0x68, 0x6, 0, 0);
    }

    @Test
    public void testLDN() throws Exception {
        assertTrue(compile("00 LDN 29"));
        assertProgram(0xB8, 0x2, 0, 0);
    }

    @Test
    public void testSUB() throws Exception {
        assertTrue(compile("00 SUB 30"));
        assertProgram(0x78, 0x1, 0, 0);
    }

    @Test
    public void testSTP() throws Exception {
        assertTrue(compile("00 STP"));
        assertProgram(0, 0x7, 0, 0);
    }

    @Test
    public void testProgramIsTheWholeMemory() throws Exception {
        assertTrue(compile("31 NUM -1\n"));

        CompiledProgram<ByteCode> program = context.getCompiledProgram().orElseThrow();
        assertEquals(output, program.getOutputFile());
        List<ByteCode.Block> blocks = program.getPayload().getBlocks();
        assertEquals(1, blocks.size());
        assertEquals(0, blocks.get(0).getAddress());
        assertEquals(128, blocks.get(0).getData().length);
        assertEquals(33 * 4, Files.size(output));
    }

    @Test
    public void testEntryPointIsTheLineAfterTheStartLine() throws Exception {
        assertTrue(compile("05 START\n06 STP\n"));

        assertEquals(6 * 4, context.getCompiledProgram().orElseThrow().getEntryPoint().orElseThrow());
        assertArrayEquals(new byte[]{0, 0, 0, 5}, Arrays.copyOf(Files.readAllBytes(output), 4));
    }

    @Test
    public void testEntryPointWrapsAround() throws Exception {
        assertTrue(compile("31 START\n00 STP\n"));

        assertEquals(0, context.getCompiledProgram().orElseThrow().getEntryPoint().orElseThrow());
    }

    @Test
    public void testDefaultEntryPointIsLineOne() throws Exception {
        assertTrue(compile("01 STP\n"));

        assertEquals(4, context.getCompiledProgram().orElseThrow().getEntryPoint().orElseThrow());
    }

    @Test
    public void testSyntaxErrorIsReportedWithPosition() throws Exception {
        assertFalse(compile("01 STP\n02 LDN\n"));

        SourceCodePosition position = firstError().getPosition().orElseThrow();
        assertEquals(source, position.getFile());
        assertEquals(2, position.getLine());
        assertTrue(context.getCompiledProgram().isEmpty());
    }

    @Test
    public void testSemanticErrorIsReportedWithPosition() throws Exception {
        assertFalse(compile("01 STP\n\n40 STP\n"));

        CompilerMessage error = firstError();
        assertTrue(error.getText().contains("out of bounds"));
        assertEquals(3, error.getPosition().orElseThrow().getLine());
    }

    @Test
    public void testLinesAreAnnotatedWithTheirSource() throws Exception {
        reset(annotations);
        Capture<SourceCodePosition> position = newCapture();
        expect(annotations.add(eq(8), eq(12), eq(Annotations.Kind.SOURCE), eq("02 LDN 29 -- load"), capture(position)))
                .andReturn(null).once();
        replay(annotations);

        assertTrue(compile("-- comment\n  02 LDN 29 -- load\n"));

        verify(annotations);
        assertEquals(2, position.getValue().getLine());
        assertEquals(2, position.getValue().getColumn());
    }

    @Test
    public void testVersionIsFromTheBuild() {
        assertFalse(compiler.getDescriptor().getVersion().contains("@"));
    }

    @Test
    public void testLexerMapsTokenTypes() {
        LexicalAnalyzer lexer = compiler.createLexer();
        lexer.reset("01 LDN 0x1F ; load\n02 BNUM 101\n03 xyz");

        List<TokenType> types = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        Token token;
        do {
            token = lexer.next();
            types.add(token.getType());
            texts.add(token.getText());
        } while (token.getType() != TokenType.EOF);

        assertEquals(List.of(
                TokenType.LITERAL, TokenType.WHITESPACE, TokenType.RESERVED, TokenType.WHITESPACE, TokenType.LITERAL,
                TokenType.WHITESPACE, TokenType.COMMENT, TokenType.WHITESPACE,
                TokenType.LITERAL, TokenType.WHITESPACE, TokenType.PREPROCESSOR, TokenType.WHITESPACE, TokenType.LITERAL,
                TokenType.WHITESPACE,
                TokenType.LITERAL, TokenType.WHITESPACE, TokenType.ERROR, TokenType.ERROR, TokenType.ERROR,
                TokenType.EOF
        ), types);
        assertEquals("101", texts.get(12));
    }
}
