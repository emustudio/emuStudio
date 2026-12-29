/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80.parser;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Program;
import net.emustudio.plugins.compiler.asm.ast.data.DataDB;
import net.emustudio.plugins.compiler.asm.z80.Instr;
import org.junit.Test;

import java.nio.file.Path;

import static net.emustudio.plugins.compiler.asm.AsmParser.OPCODE_Z80_RET;
import static net.emustudio.plugins.compiler.asm.z80.Utils.assertTrees;
import static net.emustudio.plugins.compiler.asm.z80.Utils.parseProgram;

public class ParseDataTest {
    private final static SourceCodePosition POSITION = new SourceCodePosition(Path.of(""), 1, 0);

    @Test
    public void testDBinstruction() {
        Program program = parseProgram("db ret");
        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new Instr(POSITION, OPCODE_Z80_RET, 3, 1, 1))),
                program
        );
    }
}
