/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080.parser;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Program;
import net.emustudio.plugins.compiler.asm.ast.data.DataDB;
import net.emustudio.plugins.compiler.asm.i8080.InstrNoArgs;
import org.junit.Test;

import java.nio.file.Path;

import static net.emustudio.plugins.compiler.asm.AsmParser.OPCODE_STC;
import static net.emustudio.plugins.compiler.asm.i8080.Utils.assertTrees;
import static net.emustudio.plugins.compiler.asm.i8080.Utils.parseProgram;

public class ParseDataTest {
    private final static SourceCodePosition POSITION = new SourceCodePosition(Path.of(""), 1, 0);

    @Test
    public void testDBinstruction() {
        Program program = parseProgram("db stc");
        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new InstrNoArgs(POSITION, OPCODE_STC))),
                program
        );
    }
}
