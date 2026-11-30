/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.e2e;

import net.emustudio.emulib.plugin.compiler.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class SourceEditingTest extends AbstractCompilerTest {
    @Test public void sourceTokensDescribeBlocksAndDeclarations() {
        assertTrue(compiler.createLexer().analyze("work macro p\nld a,p\nendm\n").stream().anyMatch(t -> t.getType() == Token.BLOCK_START));
        assertTrue(compiler.createLexer().analyze("target: nop\njp target\n").stream().anyMatch(t -> t.getType() == Token.SYMBOL_DEFINITION && "target".equals(t.getSymbolName())));
    }
}
