/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.compiler.TokenType;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.ArrayList;
import java.util.List;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

@RunWith(Parameterized.class)
public class LexicalAnalyzerTest {
    private final Dialect dialect;

    public LexicalAnalyzerTest(Dialect dialect) {
        this.dialect = dialect;
    }

    @Parameterized.Parameters(name = "{0}")
    public static Dialect[] dialects() {
        return Dialect.values();
    }

    @Test
    public void testAllTokenTypesAreMapped() {
        for (int type = 1; type <= AsmParser.VOCABULARY.getMaxTokenType(); type++) {
            assertTrue("Token " + AsmParser.VOCABULARY.getSymbolicName(type) + " is not mapped",
                    AssemblerCompiler.TOKEN_TYPES.containsKey(type));
        }
    }

    @Test
    public void testIncludeFileIsIncludePath() {
        List<Token> tokens = lex("include 'lib/io.inc' ; io\n");

        assertTypes(tokens, TokenType.PREPROCESSOR, TokenType.WHITESPACE, TokenType.INCLUDE_PATH, TokenType.WHITESPACE,
                TokenType.COMMENT, TokenType.WHITESPACE, TokenType.EOF);
        assertEquals("'lib/io.inc'", tokens.get(2).getText());
        assertEquals(8, tokens.get(2).getOffset());
    }

    @Test
    public void testIncludeFileInDoubleQuotesIsIncludePath() {
        assertTypes(lex("INCLUDE \"io.inc\""), TokenType.PREPROCESSOR, TokenType.WHITESPACE, TokenType.INCLUDE_PATH,
                TokenType.EOF);
    }

    @Test
    public void testStringOutsideIncludeIsLiteral() {
        assertTypes(lex("db 'io.inc'"), TokenType.PREPROCESSOR, TokenType.WHITESPACE, TokenType.LITERAL, TokenType.EOF);
    }

    @Test
    public void testIncludeWithoutFileDoesNotAffectNextLine() {
        LexicalAnalyzer lexer = createLexer();
        lexer.reset("include".toCharArray(), 0, 7);
        assertEquals(TokenType.PREPROCESSOR, lexer.next().getType());

        lexer.reset("'x'".toCharArray(), 0, 3);
        assertEquals(TokenType.LITERAL, lexer.next().getType());
    }

    @Test
    public void testTokenTypes() {
        assertTypes(lex("here: " + (dialect == Dialect.Z80 ? "ld" : "mvi") + " a, 0x1F+3 /* x */"),
                TokenType.LABEL, TokenType.WHITESPACE, TokenType.RESERVED, TokenType.WHITESPACE, TokenType.REGISTER,
                TokenType.SEPARATOR, TokenType.WHITESPACE, TokenType.LITERAL, TokenType.OPERATOR, TokenType.LITERAL,
                TokenType.WHITESPACE, TokenType.COMMENT, TokenType.EOF);
        assertTypes(lex((dialect == Dialect.Z80 ? "jp" : "jmp") + " here !"), TokenType.RESERVED, TokenType.WHITESPACE, TokenType.IDENTIFIER,
                TokenType.WHITESPACE, TokenType.ERROR, TokenType.EOF);
    }

    @Test
    public void testConditionsAndInterruptModesAreReserved() {
        assumeTrue(dialect == Dialect.Z80);
        assertTypes(lex("jp nz, here"), TokenType.RESERVED, TokenType.WHITESPACE, TokenType.RESERVED,
                TokenType.SEPARATOR, TokenType.WHITESPACE, TokenType.IDENTIFIER, TokenType.EOF);
        assertTypes(lex("im 2"), TokenType.RESERVED, TokenType.WHITESPACE, TokenType.RESERVED, TokenType.EOF);
    }

    private LexicalAnalyzer createLexer() {
        ContextPool pool = createNiceMock(ContextPool.class);
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(pool).anyTimes();
        replay(pool, applicationApi);
        return Utils.createAssembler(dialect, applicationApi, CommandLineApplication.NO_SETTINGS).createLexer();
    }

    private List<Token> lex(String text) {
        LexicalAnalyzer lexer = createLexer();
        lexer.reset(text.toCharArray(), 0, text.length());
        List<Token> tokens = new ArrayList<>();
        Token token;
        do {
            token = lexer.next();
            tokens.add(token);
        } while (token.getType() != TokenType.EOF);
        return tokens;
    }

    private static void assertTypes(List<Token> tokens, TokenType... types) {
        List<TokenType> actual = new ArrayList<>();
        tokens.forEach(token -> actual.add(token.getType()));
        assertEquals(List.of(types), actual);
    }
}
