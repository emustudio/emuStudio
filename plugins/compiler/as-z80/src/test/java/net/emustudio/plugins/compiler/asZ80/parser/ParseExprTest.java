/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.parser;

import net.emustudio.plugins.compiler.asZ80.ast.Program;
import net.emustudio.plugins.compiler.asZ80.ast.data.DataDB;
import net.emustudio.plugins.compiler.asZ80.ast.expr.ExprInfix;
import net.emustudio.plugins.compiler.asZ80.ast.expr.ExprNumber;
import net.emustudio.plugins.compiler.asZ80.ast.expr.ExprUnary;
import org.junit.Test;

import static net.emustudio.plugins.compiler.asZ80.AsZ80Parser.*;
import static net.emustudio.plugins.compiler.asZ80.Utils.assertTrees;
import static net.emustudio.plugins.compiler.asZ80.Utils.parseProgram;

public class ParseExprTest {

    @Test
    public void testPrioritiesAddMul() {
        Program program = parseProgram("db 2+3*4");
        assertTrees(
                new Program()
                        .addChild(new DataDB(0, 0)
                                .addChild(new ExprInfix(0, 0, OP_ADD)
                                        .addChild(new ExprNumber(0, 0, 2))
                                        .addChild(new ExprInfix(0, 0, OP_MULTIPLY)
                                                .addChild(new ExprNumber(0, 0, 3))
                                                .addChild(new ExprNumber(0, 0, 4))))),
                program
        );
    }

    @Test
    public void testPrioritiesMulAdd() {
        Program program = parseProgram("db 2*3+4");
        assertTrees(
                new Program()
                        .addChild(new DataDB(0, 0)
                                .addChild(new ExprInfix(0, 0, OP_ADD)
                                        .addChild(new ExprInfix(0, 0, OP_MULTIPLY)
                                                .addChild(new ExprNumber(0, 0, 2))
                                                .addChild(new ExprNumber(0, 0, 3)))
                                        .addChild(new ExprNumber(0, 0, 4)))),
                program
        );
    }

    @Test
    public void testAssociativityPlusMinus() {
        Program program = parseProgram("db 2-3+4-9");
        assertTrees(
                new Program()
                        .addChild(new DataDB(0, 0)
                                .addChild(new ExprInfix(0, 0, OP_SUBTRACT)
                                        .addChild(new ExprInfix(0, 0, OP_ADD)
                                                .addChild(new ExprInfix(0, 0, OP_SUBTRACT)
                                                        .addChild(new ExprNumber(0, 0, 2))
                                                        .addChild(new ExprNumber(0, 0, 3)))
                                                .addChild(new ExprNumber(0, 0, 4)))
                                        .addChild(new ExprNumber(0, 0, 9)))),
                program
        );
    }

    @Test
    public void testAssociativitMulDiv() {
        Program program = parseProgram("db 2/3*4/9");
        assertTrees(
                new Program()
                        .addChild(new DataDB(0, 0)
                                .addChild(new ExprInfix(0, 0, OP_DIVIDE)
                                        .addChild(new ExprInfix(0, 0, OP_MULTIPLY)
                                                .addChild(new ExprInfix(0, 0, OP_DIVIDE)
                                                        .addChild(new ExprNumber(0, 0, 2))
                                                        .addChild(new ExprNumber(0, 0, 3)))
                                                .addChild(new ExprNumber(0, 0, 4)))
                                        .addChild(new ExprNumber(0, 0, 9)))),
                program
        );
    }

    @Test
    public void testPrecedencePlusMinusMulDivMod() {
        Program program = parseProgram("db 2+3*4-9/2 mod 3");
        assertTrees(
                new Program()
                        .addChild(new DataDB(0, 0)
                                .addChild(new ExprInfix(0, 0, OP_SUBTRACT)
                                        .addChild(new ExprInfix(0, 0, OP_ADD)
                                                .addChild(new ExprNumber(0, 0, 2))
                                                .addChild(new ExprInfix(0, 0, OP_MULTIPLY)
                                                        .addChild(new ExprNumber(0, 0, 3))
                                                        .addChild(new ExprNumber(0, 0, 4))))
                                        .addChild(new ExprInfix(0, 0, OP_MOD)
                                                .addChild(new ExprInfix(0, 0, OP_DIVIDE)
                                                        .addChild(new ExprNumber(0, 0, 9))
                                                        .addChild(new ExprNumber(0, 0, 2)))
                                                .addChild(new ExprNumber(0, 0, 3))))),
                program
        );
    }

    @Test
    public void testAssociativityEqual() {
        Program program = parseProgram("db 1 + 2 + 2 = 5 = 5 = 6 - 1");
        assertTrees(
                new Program()
                        .addChild(new DataDB(0, 0)
                                .addChild(new ExprInfix(0, 0, OP_EQUAL)
                                        .addChild(new ExprInfix(0, 0, OP_ADD) // 1 + 2 + 2 associates to left
                                                .addChild(new ExprInfix(0, 0, OP_ADD)
                                                        .addChild(new ExprNumber(0, 0, 1))
                                                        .addChild(new ExprNumber(0, 0, 2)))
                                                .addChild(new ExprNumber(0, 0, 2)))
                                        .addChild(new ExprInfix(0, 0, OP_EQUAL)
                                                .addChild(new ExprNumber(0, 0, 5)) // ... = 5 associates to right
                                                .addChild(new ExprInfix(0, 0, OP_EQUAL)
                                                        .addChild(new ExprNumber(0, 0, 5))
                                                        .addChild(new ExprInfix(0, 0, OP_SUBTRACT) // minus has > precedence than =
                                                                .addChild(new ExprNumber(0, 0, 6))
                                                                .addChild(new ExprNumber(0, 0, 1))))))),
                program
        );
    }

    @Test
    public void testAndMulXorDivNotPlusMinus() {
        Program program = parseProgram("db not 1 & 2 | 2 ^ 5 = - 5 * 6 shl 4 - 1 shr 2");
        assertTrees(
                new Program()
                        .addChild(new DataDB(0, 0)
                                .addChild(new ExprInfix(0, 0, OP_OR)
                                        .addChild(new ExprInfix(0, 0, OP_AND)
                                                .addChild(new ExprUnary(0, 0, OP_NOT)
                                                        .addChild(new ExprNumber(0, 0, 1)))
                                                .addChild(new ExprNumber(0, 0, 2)))
                                        .addChild(new ExprInfix(0, 0, OP_XOR)
                                                .addChild(new ExprNumber(0, 0, 2))
                                                .addChild(new ExprInfix(0, 0, OP_EQUAL)
                                                        .addChild(new ExprNumber(0, 0, 5))
                                                        .addChild(new ExprInfix(0, 0, OP_SHR)
                                                                .addChild(new ExprInfix(0, 0, OP_SHL)
                                                                        .addChild(new ExprInfix(0, 0, OP_MULTIPLY)
                                                                                .addChild(new ExprUnary(0, 0, OP_SUBTRACT)
                                                                                        .addChild(new ExprNumber(0, 0, 5)))
                                                                                .addChild(new ExprNumber(0, 0, 6)))
                                                                        .addChild(new ExprInfix(0, 0, OP_SUBTRACT)
                                                                                .addChild(new ExprNumber(0, 0, 4))
                                                                                .addChild(new ExprNumber(0, 0, 1))))
                                                                .addChild(new ExprNumber(0, 0, 2))))))),
                program
        );
    }

    @Test
    public void testAndMulXorDivNotPlusMinusWithOperators() {
        //Program program = parseProgram("db ((~1) & 2) | (2 ^ (5 = ((((-5) * 6) << (4 - 1)) >> 2)))");
        Program program = parseProgram("db ~1 & 2 | 2 ^ 5 = -5 * 6 << 4 - 1 >> 2");
        assertTrees(
                new Program()
                        .addChild(new DataDB(0, 0)
                                .addChild(new ExprInfix(0, 0, OP_OR)
                                        .addChild(new ExprInfix(0, 0, OP_AND)
                                                .addChild(new ExprUnary(0, 0, OP_NOT_2)
                                                        .addChild(new ExprNumber(0, 0, 1)))
                                                .addChild(new ExprNumber(0, 0, 2)))
                                        .addChild(new ExprInfix(0, 0, OP_XOR)
                                                .addChild(new ExprNumber(0, 0, 2))
                                                .addChild(new ExprInfix(0, 0, OP_EQUAL)
                                                        .addChild(new ExprNumber(0, 0, 5))
                                                        .addChild(new ExprInfix(0, 0, OP_SHR_2)
                                                                .addChild(new ExprInfix(0, 0, OP_SHL_2)
                                                                        .addChild(new ExprInfix(0, 0, OP_MULTIPLY)
                                                                                .addChild(new ExprUnary(0, 0, OP_SUBTRACT)
                                                                                        .addChild(new ExprNumber(0, 0, 5)))
                                                                                .addChild(new ExprNumber(0, 0, 6)))
                                                                        .addChild(new ExprInfix(0, 0, OP_SUBTRACT)
                                                                                .addChild(new ExprNumber(0, 0, 4))
                                                                                .addChild(new ExprNumber(0, 0, 1))))
                                                                .addChild(new ExprNumber(0, 0, 2))))))),
                program
        );
    }

    @Test
    public void testParenthesis() {
        Program program = parseProgram("db (2 + 3) * (4 - 2)");
        assertTrees(
                new Program()
                        .addChild(new DataDB(0, 0)
                                .addChild(new ExprInfix(0, 0, OP_MULTIPLY)
                                        .addChild(new ExprInfix(0, 0, OP_ADD)
                                                .addChild(new ExprNumber(0, 0, 2))
                                                .addChild(new ExprNumber(0, 0, 3)))
                                        .addChild(new ExprInfix(0, 0, OP_SUBTRACT)
                                                .addChild(new ExprNumber(0, 0, 4))
                                                .addChild(new ExprNumber(0, 0, 2))))),
                program
        );
    }
}
