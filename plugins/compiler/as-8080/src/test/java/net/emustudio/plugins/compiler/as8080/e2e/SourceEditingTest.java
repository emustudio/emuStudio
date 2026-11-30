/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.e2e;

import net.emustudio.emulib.plugin.compiler.*;
import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class SourceEditingTest extends AbstractCompilerTest {
    @Test public void sourceTokensDescribeDeclarationsAndIncludes() {
        String source = "value equ 1\nwork macro param\nlocal: mvi a,param\nendm\ninclude 'other.asm'\nwork value\n";
        List<Token> tokens = compiler.createLexer().analyze(source);
        for (String name : List.of("value", "work", "param", "local")) {
            assertTrue(tokens.stream().anyMatch(t -> t.getType() == Token.SYMBOL_DEFINITION && name.equals(t.getSymbolName())));
        }
        assertTrue(tokens.stream().anyMatch(t -> "other.asm".equals(t.getReferencedFile())));
    }
    @Test public void semanticAnalysisRejectsSyntaxErrors() {
        assertThrows(IllegalArgumentException.class, () -> compiler.createLexer().analyze("mvi a,\n"));
    }
    @Test public void metadataOffsetsMatchJavaStringsAfterSupplementaryCharacters() {
        String source = "; 😀 comment\nvalue: nop\njmp value\n";
        List<Token> tokens = compiler.createLexer().analyze(source);
        Token definition = tokens.stream().filter(t -> t.getType() == Token.SYMBOL_DEFINITION).findFirst().orElseThrow();
        assertEquals(source.indexOf("value:"), definition.getOffset());
    }
}
