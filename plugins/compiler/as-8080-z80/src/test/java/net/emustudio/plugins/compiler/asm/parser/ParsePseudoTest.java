/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.parser;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.ast.Node;
import net.emustudio.plugins.compiler.asm.ast.Program;
import net.emustudio.plugins.compiler.asm.ast.expr.ExprId;
import net.emustudio.plugins.compiler.asm.ast.expr.ExprInfix;
import net.emustudio.plugins.compiler.asm.ast.expr.ExprNumber;
import net.emustudio.plugins.compiler.asm.ast.expr.InfixOperator;
import net.emustudio.plugins.compiler.asm.ast.pseudo.*;
import org.junit.Test;

import java.nio.file.Path;
import java.util.List;

import static net.emustudio.plugins.compiler.asm.i8080.Utils.assertTrees;

public class ParsePseudoTest extends AbstractCommonParserTest {
    public ParsePseudoTest(Dialect dialect) {
        super(dialect);
    }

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
