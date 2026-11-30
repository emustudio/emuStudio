/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.e2e;

import net.emustudio.emulib.plugin.compiler.Token;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class SourceEditingTest extends AbstractCompilerTest {
    @Test public void sourceTokensDescribeBlocksAndDeclarations() {
        assertTrue(compiler.createLexer().analyze("work macro p\nld a,p\nendm\n").stream().anyMatch(t -> t.getType() == Token.BLOCK_START));
        assertTrue(compiler.createLexer().analyze("target: nop\njp target\n").stream().anyMatch(t -> t.getType() == Token.SYMBOL_DEFINITION && "target".equals(t.getSymbolName())));
    }

    @Test
    public void sourceTokensDescribeMacroParametersVariablesAndIncludes() {
        String source = "value var 1\nwork macro param\nld a,param\nendm\ninclude 'other.asm'\nwork value\n";
        List<Token> tokens = compiler.createLexer().analyze(source);

        for (String name : List.of("value", "work", "param")) {
            assertTrue(name, tokens.stream().anyMatch(t -> t.getType() == Token.SYMBOL_DEFINITION
                    && name.equals(t.getSymbolName())));
        }
        assertTrue(tokens.stream().anyMatch(t -> t.getType() == Token.INCLUDE_PATH
                && "other.asm".equals(t.getReferencedFile())));
    }
}
