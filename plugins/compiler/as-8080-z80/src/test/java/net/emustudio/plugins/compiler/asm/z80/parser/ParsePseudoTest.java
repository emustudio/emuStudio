/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80.parser;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Node;
import net.emustudio.plugins.compiler.asm.ast.Program;
import net.emustudio.plugins.compiler.asm.ast.expr.ExprId;
import net.emustudio.plugins.compiler.asm.ast.expr.ExprNumber;
import net.emustudio.plugins.compiler.asm.ast.pseudo.*;
import net.emustudio.plugins.compiler.asm.z80.Instr;
import org.junit.Test;

import java.nio.file.Path;

import static net.emustudio.plugins.compiler.asm.AsmParser.OPCODE_Z80_AND;
import static net.emustudio.plugins.compiler.asm.AsmParser.OPCODE_Z80_RRCA;
import static net.emustudio.plugins.compiler.asm.z80.Utils.assertTrees;
import static net.emustudio.plugins.compiler.asm.z80.Utils.parseProgram;

public class ParsePseudoTest {
    private final static SourceCodePosition POSITION = new SourceCodePosition(Path.of(""), 1, 0);

    @Test
    public void testVariable() {
        Program program = parseProgram("here var 0x55");
        assertTrees(new Program(Path.of(""))
                        .addChild(new PseudoVar(POSITION, "here")
                                .addChild(new ExprNumber(POSITION, 0x55))),
                program
        );
    }

    @Test
    public void testIf() {
        Program program = parseProgram("if 1\n"
                + "  rrca\n"
                + "  rrca\n"
                + "endif");

        assertTrees(new Program(Path.of(""))
                        .addChild(new PseudoIf(POSITION)
                                .addChild(new PseudoIfExpression(POSITION)
                                        .addChild(new ExprNumber(POSITION, 1)))
                                .addChild(new Instr(POSITION, OPCODE_Z80_RRCA, 0, 1, 7))
                                .addChild(new Instr(POSITION, OPCODE_Z80_RRCA, 0, 1, 7))),
                program
        );
    }

    @Test(expected = RuntimeException.class)
    public void testIfEndifMustBeOnNewLine() {
        parseProgram("if 1\nrrca\nrrca endif");
    }

    @Test
    public void testMacroDef() {
        Program program = parseProgram("shrt macro param1, param2\n"
                + "  rrca\n"
                + "  heylabel: and 7Fh\n"
                + "endm\n\n");

        Node expected = new Program(Path.of(""))
                .addChild(new PseudoMacroDef(POSITION, "shrt")
                        .addChild(new PseudoMacroParameter(POSITION)
                                .addChild(new ExprId(POSITION, "param1")))
                        .addChild(new PseudoMacroParameter(POSITION)
                                .addChild(new ExprId(POSITION, "param2")))
                        .addChild(new Instr(POSITION, OPCODE_Z80_RRCA, 0, 1, 7))
                        .addChild(new PseudoLabel(POSITION, "heylabel")
                                .addChild(new Instr(POSITION, OPCODE_Z80_AND, 3, 4, 6)
                                        .addChild(new ExprNumber(POSITION, 0x7F)))));

        assertTrees(expected, program);
    }

    @Test(expected = RuntimeException.class)
    public void testMacroDefEndmMustBeOnNewLine() {
        parseProgram("shrt macro\nrrca\nrrca endm");
    }
}
