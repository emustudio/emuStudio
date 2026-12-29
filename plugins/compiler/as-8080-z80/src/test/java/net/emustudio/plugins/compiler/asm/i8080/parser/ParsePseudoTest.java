/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080.parser;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Node;
import net.emustudio.plugins.compiler.asm.ast.Program;
import net.emustudio.plugins.compiler.asm.ast.expr.ExprId;
import net.emustudio.plugins.compiler.asm.ast.expr.ExprNumber;
import net.emustudio.plugins.compiler.asm.ast.pseudo.*;
import net.emustudio.plugins.compiler.asm.i8080.InstrExpr;
import net.emustudio.plugins.compiler.asm.i8080.InstrNoArgs;
import org.junit.Test;

import java.nio.file.Path;

import static net.emustudio.plugins.compiler.asm.AsmParser.OPCODE_ANI;
import static net.emustudio.plugins.compiler.asm.AsmParser.OPCODE_RRC;
import static net.emustudio.plugins.compiler.asm.i8080.Utils.assertTrees;
import static net.emustudio.plugins.compiler.asm.i8080.Utils.parseProgram;

public class ParsePseudoTest {
    private final static SourceCodePosition POSITION = new SourceCodePosition(Path.of(""), 1, 0);

    @Test
    public void testVariable() {
        Program program = parseProgram("here set 0x55");
        assertTrees(new Program(Path.of(""))
                        .addChild(new PseudoVar(POSITION, "here")
                                .addChild(new ExprNumber(POSITION, 0x55))),
                program
        );
    }

    @Test
    public void testIf() {
        Program program = parseProgram("if 1\n"
                + "  rrc\n"
                + "  rrc\n"
                + "endif");

        assertTrees(new Program(Path.of(""))
                        .addChild(new PseudoIf(POSITION)
                                .addChild(new PseudoIfExpression(POSITION)
                                        .addChild(new ExprNumber(POSITION, 1)))
                                .addChild(new InstrNoArgs(POSITION, OPCODE_RRC))
                                .addChild(new InstrNoArgs(POSITION, OPCODE_RRC))),
                program
        );
    }

    @Test(expected = RuntimeException.class)
    public void testIfEndifMustBeOnNewLine() {
        parseProgram("if 1\nrrc\nrrc endif");
    }

    @Test
    public void testMacroDef() {
        Program program = parseProgram("shrt macro param1, param2\n"
                + "  rrc\n"
                + "  heylabel: ani 7Fh\n"
                + "endm\n\n");

        Node expected = new Program(Path.of(""))
                .addChild(new PseudoMacroDef(POSITION, "shrt")
                        .addChild(new PseudoMacroParameter(POSITION)
                                .addChild(new ExprId(POSITION, "param1")))
                        .addChild(new PseudoMacroParameter(POSITION)
                                .addChild(new ExprId(POSITION, "param2")))
                        .addChild(new InstrNoArgs(POSITION, OPCODE_RRC))
                        .addChild(new PseudoLabel(POSITION, "heylabel")
                                .addChild(new InstrExpr(POSITION, OPCODE_ANI)
                                        .addChild(new ExprNumber(POSITION, 0x7F)))));

        assertTrees(expected, program);
    }

    @Test(expected = RuntimeException.class)
    public void testMacroDefEndmMustBeOnNewLine() {
        parseProgram("shrt macro\nrrc\nrrc endm");
    }
}
