/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.parser;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.ast.Program;
import net.emustudio.plugins.compiler.asm.ast.data.DataDB;
import net.emustudio.plugins.compiler.asm.ast.expr.*;
import org.junit.Test;

import java.nio.file.Path;

import static net.emustudio.plugins.compiler.asm.i8080.Utils.assertTrees;

public class ParseExprTest extends AbstractCommonParserTest {
    public ParseExprTest(Dialect dialect) {
        super(dialect);
    }

    private final static SourceCodePosition POSITION = new SourceCodePosition(Path.of(""), 1, 0);

    @Test
    public void testPrioritiesAddMul() {
        Program program = parseProgram("db 2+3*4");
        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new ExprInfix(POSITION, InfixOperator.ADD)
                                        .addChild(new ExprNumber(POSITION, 2))
                                        .addChild(new ExprInfix(POSITION, InfixOperator.MULTIPLY)
                                                .addChild(new ExprNumber(POSITION, 3))
                                                .addChild(new ExprNumber(POSITION, 4))))),
                program
        );
    }

    @Test
    public void testPrioritiesMulAdd() {
        Program program = parseProgram("db 2*3+4");
        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new ExprInfix(POSITION, InfixOperator.ADD)
                                        .addChild(new ExprInfix(POSITION, InfixOperator.MULTIPLY)
                                                .addChild(new ExprNumber(POSITION, 2))
                                                .addChild(new ExprNumber(POSITION, 3)))
                                        .addChild(new ExprNumber(POSITION, 4)))),
                program
        );
    }

    @Test
    public void testAssociativityPlusMinus() {
        Program program = parseProgram("db 2-3+4-9");
        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new ExprInfix(POSITION, InfixOperator.SUBTRACT)
                                        .addChild(new ExprInfix(POSITION, InfixOperator.ADD)
                                                .addChild(new ExprInfix(POSITION, InfixOperator.SUBTRACT)
                                                        .addChild(new ExprNumber(POSITION, 2))
                                                        .addChild(new ExprNumber(POSITION, 3)))
                                                .addChild(new ExprNumber(POSITION, 4)))
                                        .addChild(new ExprNumber(POSITION, 9)))),
                program
        );
    }

    @Test
    public void testAssociativitMulDiv() {
        Program program = parseProgram("db 2/3*4/9");
        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new ExprInfix(POSITION, InfixOperator.DIVIDE)
                                        .addChild(new ExprInfix(POSITION, InfixOperator.MULTIPLY)
                                                .addChild(new ExprInfix(POSITION, InfixOperator.DIVIDE)
                                                        .addChild(new ExprNumber(POSITION, 2))
                                                        .addChild(new ExprNumber(POSITION, 3)))
                                                .addChild(new ExprNumber(POSITION, 4)))
                                        .addChild(new ExprNumber(POSITION, 9)))),
                program
        );
    }

    @Test
    public void testPrecedencePlusMinusMulDivMod() {
        Program program = parseProgram("db 2+3*4-9/2 mod 3");
        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new ExprInfix(POSITION, InfixOperator.SUBTRACT)
                                        .addChild(new ExprInfix(POSITION, InfixOperator.ADD)
                                                .addChild(new ExprNumber(POSITION, 2))
                                                .addChild(new ExprInfix(POSITION, InfixOperator.MULTIPLY)
                                                        .addChild(new ExprNumber(POSITION, 3))
                                                        .addChild(new ExprNumber(POSITION, 4))))
                                        .addChild(new ExprInfix(POSITION, InfixOperator.MOD)
                                                .addChild(new ExprInfix(POSITION, InfixOperator.DIVIDE)
                                                        .addChild(new ExprNumber(POSITION, 9))
                                                        .addChild(new ExprNumber(POSITION, 2)))
                                                .addChild(new ExprNumber(POSITION, 3))))),
                program
        );
    }

    @Test
    public void testAssociativityEqual() {
        Program program = parseProgram("db 1 + 2 + 2 = 5 = 5 = 6 - 1");
        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new ExprInfix(POSITION, InfixOperator.EQUAL)
                                        .addChild(new ExprInfix(POSITION, InfixOperator.ADD) // 1 + 2 + 2 associates to left
                                                .addChild(new ExprInfix(POSITION, InfixOperator.ADD)
                                                        .addChild(new ExprNumber(POSITION, 1))
                                                        .addChild(new ExprNumber(POSITION, 2)))
                                                .addChild(new ExprNumber(POSITION, 2)))
                                        .addChild(new ExprInfix(POSITION, InfixOperator.EQUAL)
                                                .addChild(new ExprNumber(POSITION, 5)) // ... = 5 associates to right
                                                .addChild(new ExprInfix(POSITION, InfixOperator.EQUAL)
                                                        .addChild(new ExprNumber(POSITION, 5))
                                                        .addChild(new ExprInfix(POSITION, InfixOperator.SUBTRACT) // minus has > precedence than =
                                                                .addChild(new ExprNumber(POSITION, 6))
                                                                .addChild(new ExprNumber(POSITION, 1))))))),
                program
        );
    }

    @Test
    public void testParenthesis() {
        Program program = parseProgram("db (2 + 3) * (4 - 2)");
        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new ExprInfix(POSITION, InfixOperator.MULTIPLY)
                                        .addChild(new ExprInfix(POSITION, InfixOperator.ADD)
                                                .addChild(new ExprNumber(POSITION, 2))
                                                .addChild(new ExprNumber(POSITION, 3)))
                                        .addChild(new ExprInfix(POSITION, InfixOperator.SUBTRACT)
                                                .addChild(new ExprNumber(POSITION, 4))
                                                .addChild(new ExprNumber(POSITION, 2))))),
                program
        );
    }
}
