/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.parser;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asZ80.ast.Node;
import net.emustudio.plugins.compiler.asZ80.ast.Program;
import net.emustudio.plugins.compiler.asZ80.ast.expr.ExprId;
import net.emustudio.plugins.compiler.asZ80.ast.expr.ExprInfix;
import net.emustudio.plugins.compiler.asZ80.ast.expr.ExprNumber;
import net.emustudio.plugins.compiler.asZ80.ast.expr.InfixOperator;
import net.emustudio.plugins.compiler.asZ80.ast.instr.Instr;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.*;
import org.junit.Test;

import java.nio.file.Path;
import java.util.List;

import static net.emustudio.plugins.compiler.asZ80.AsZ80Lexer.OPCODE_AND;
import static net.emustudio.plugins.compiler.asZ80.AsZ80Lexer.OPCODE_RRCA;
import static net.emustudio.plugins.compiler.asZ80.Utils.assertTrees;
import static net.emustudio.plugins.compiler.asZ80.Utils.parseProgram;

public class ParsePseudoTest {
    private final static SourceCodePosition POSITION = new SourceCodePosition(Path.of(""), 1, 0);


    @Test
    public void testConstant() {
        Program program = parseProgram("here equ 0x55");
        assertTrees(new Program(Path.of(""))
                        .addChild(new PseudoEqu(POSITION, "here")
                                .addChild(new ExprNumber(POSITION, 0x55))),
                program
        );
    }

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
    public void testOrg() {
        Program program = parseProgram("org 55+88");
        assertTrees(new Program(Path.of(""))
                        .addChild(new PseudoOrg(POSITION)
                                .addChild(new ExprInfix(POSITION, InfixOperator.ADD)
                                        .addChild(new ExprNumber(POSITION, 55))
                                        .addChild(new ExprNumber(POSITION, 88)))),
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
                                .addChild(new Instr(POSITION, OPCODE_RRCA, 0, 1, 7))
                                .addChild(new Instr(POSITION, OPCODE_RRCA, 0, 1, 7))),
                program
        );
    }

    @Test
    public void testIfEmpty() {
        List<String> programs = List.of(
                "if 1\n\n\nendif",
                "if 1\n\nendif",
                "if 1\nendif"
        );

        for (String src : programs) {
            Program program = parseProgram(src);
            Node expected = new Program(Path.of(""))
                    .addChild(new PseudoIf(POSITION)
                            .addChild(new PseudoIfExpression(POSITION)
                                    .addChild(new ExprNumber(POSITION, 1))));
            assertTrees(expected, program);
        }
    }

    @Test(expected = RuntimeException.class)
    public void testIfEndifMustBeOnNewLine() {
        parseProgram("if 1\nrrca\nrrca endif");
    }

    @Test
    public void testTwoLabelsInsideIf() {
        Program program = parseProgram("if 1\n"
                + "  label1:\n"
                + "  label2:\n"
                + "endif");

        assertTrees(new Program(Path.of(""))
                        .addChild(new PseudoIf(POSITION)
                                .addChild(new PseudoIfExpression(POSITION)
                                        .addChild(new ExprNumber(POSITION, 1)))
                                .addChild(new PseudoLabel(POSITION, "label1"))
                                .addChild(new PseudoLabel(POSITION, "label2"))),
                program
        );
    }

    @Test
    public void testInclude() {
        Program program = parseProgram("include 'filename.asm'");
        assertTrees(
                new Program(Path.of("")).addChild(new PseudoInclude(POSITION, "filename.asm")),
                program
        );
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
                        .addChild(new Instr(POSITION, OPCODE_RRCA, 0, 1, 7))
                        .addChild(new PseudoLabel(POSITION, "heylabel")
                                .addChild(new Instr(POSITION, OPCODE_AND, 3, 4, 6)
                                        .addChild(new ExprNumber(POSITION, 0x7F)))));

        assertTrees(expected, program);
    }

    @Test
    public void testMacroDefEmpty() {
        List<String> programs = List.of(
                "shrt macro\n\n\nendm",
                "shrt macro\n\nendm",
                "shrt macro\nendm"
        );

        for (String src : programs) {
            Program program = parseProgram(src);
            Node expected = new Program(Path.of("")).addChild(new PseudoMacroDef(POSITION, "shrt"));
            assertTrees(expected, program);
        }
    }

    @Test(expected = RuntimeException.class)
    public void testMacroDefEndmMustBeOnNewLine() {
        parseProgram("shrt macro\nrrca\nrrca endm");
    }

    @Test
    public void testMacroCallNoParams() {
        Program program = parseProgram("shrt");
        Node expected = new Program(Path.of("")).addChild(new PseudoMacroCall(POSITION, "shrt"));
        assertTrees(expected, program);
    }

    @Test
    public void testMacroCallWithParams() {
        Program program = parseProgram("shrt param1, 45");

        Node expected = new Program(Path.of(""))
                .addChild(new PseudoMacroCall(POSITION, "shrt")
                        .addChild(new PseudoMacroArgument(POSITION)
                                .addChild(new ExprId(POSITION, "param1")))
                        .addChild(new PseudoMacroArgument(POSITION)
                                .addChild(new ExprNumber(POSITION, 45))));

        assertTrees(expected, program);
    }
}
