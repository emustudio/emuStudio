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
package net.emustudio.plugins.compiler.asZ80;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.compiler.TokenType;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class LexicalAnalyzerTest {

    @Test
    public void testAllTokenTypesAreMapped() {
        for (int type = 1; type <= AsZ80Lexer.VOCABULARY.getMaxTokenType(); type++) {
            assertTrue("Token " + AsZ80Lexer.VOCABULARY.getSymbolicName(type) + " is not mapped",
                    AssemblerZ80.TOKEN_TYPES.containsKey(type));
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
        assertTypes(lex("here: ld a, 0x1F+3 /* x */"),
                TokenType.LABEL, TokenType.WHITESPACE, TokenType.RESERVED, TokenType.WHITESPACE, TokenType.REGISTER,
                TokenType.SEPARATOR, TokenType.WHITESPACE, TokenType.LITERAL, TokenType.OPERATOR, TokenType.LITERAL,
                TokenType.WHITESPACE, TokenType.COMMENT, TokenType.EOF);
        assertTypes(lex("jp here !"), TokenType.RESERVED, TokenType.WHITESPACE, TokenType.IDENTIFIER,
                TokenType.WHITESPACE, TokenType.ERROR, TokenType.EOF);
    }

    @Test
    public void testConditionsAndInterruptModesAreReserved() {
        assertTypes(lex("jp nz, here"), TokenType.RESERVED, TokenType.WHITESPACE, TokenType.RESERVED,
                TokenType.SEPARATOR, TokenType.WHITESPACE, TokenType.IDENTIFIER, TokenType.EOF);
        assertTypes(lex("im 2"), TokenType.RESERVED, TokenType.WHITESPACE, TokenType.RESERVED, TokenType.EOF);
    }

    private static LexicalAnalyzer createLexer() {
        ContextPool pool = createNiceMock(ContextPool.class);
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(pool).anyTimes();
        replay(pool, applicationApi);
        return new AssemblerZ80(0L, applicationApi, CommandLineApplication.NO_SETTINGS).createLexer();
    }

    private static List<Token> lex(String text) {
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
