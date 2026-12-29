/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80.parser;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Program;
import net.emustudio.plugins.compiler.asm.ast.data.DataDB;
import net.emustudio.plugins.compiler.asm.ast.expr.*;
import org.junit.Test;

import java.nio.file.Path;

import static net.emustudio.plugins.compiler.asm.z80.Utils.assertTrees;
import static net.emustudio.plugins.compiler.asm.z80.Utils.parseProgram;

public class ParseExprTest {
    private final static SourceCodePosition POSITION = new SourceCodePosition(Path.of(""), 1, 0);

    @Test
    public void testAndMulXorDivNotPlusMinus() {
        Program program = parseProgram("db not 1 & 2 | 2 ^ 5 = - 5 * 6 shl 4 - 1 shr 2");
        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new ExprInfix(POSITION, InfixOperator.OR)
                                        .addChild(new ExprInfix(POSITION, InfixOperator.AND)
                                                .addChild(new ExprUnary(POSITION, UnaryOperator.NOT)
                                                        .addChild(new ExprNumber(POSITION, 1)))
                                                .addChild(new ExprNumber(POSITION, 2)))
                                        .addChild(new ExprInfix(POSITION, InfixOperator.XOR)
                                                .addChild(new ExprNumber(POSITION, 2))
                                                .addChild(new ExprInfix(POSITION, InfixOperator.EQUAL)
                                                        .addChild(new ExprNumber(POSITION, 5))
                                                        .addChild(new ExprInfix(POSITION, InfixOperator.SHR)
                                                                .addChild(new ExprInfix(POSITION, InfixOperator.SHL)
                                                                        .addChild(new ExprInfix(POSITION, InfixOperator.MULTIPLY)
                                                                                .addChild(new ExprUnary(POSITION, UnaryOperator.SUBTRACT)
                                                                                        .addChild(new ExprNumber(POSITION, 5)))
                                                                                .addChild(new ExprNumber(POSITION, 6)))
                                                                        .addChild(new ExprInfix(POSITION, InfixOperator.SUBTRACT)
                                                                                .addChild(new ExprNumber(POSITION, 4))
                                                                                .addChild(new ExprNumber(POSITION, 1))))
                                                                .addChild(new ExprNumber(POSITION, 2))))))),
                program
        );
    }

    @Test
    public void testAndMulXorDivNotPlusMinusWithOperators() {
        //Program program = parseProgram("db ((~1) & 2) | (2 ^ (5 = ((((-5) * 6) << (4 - 1)) >> 2)))");
        Program program = parseProgram("db ~1 & 2 | 2 ^ 5 = -5 * 6 << 4 - 1 >> 2");
        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new ExprInfix(POSITION, InfixOperator.OR)
                                        .addChild(new ExprInfix(POSITION, InfixOperator.AND)
                                                .addChild(new ExprUnary(POSITION, UnaryOperator.NOT)
                                                        .addChild(new ExprNumber(POSITION, 1)))
                                                .addChild(new ExprNumber(POSITION, 2)))
                                        .addChild(new ExprInfix(POSITION, InfixOperator.XOR)
                                                .addChild(new ExprNumber(POSITION, 2))
                                                .addChild(new ExprInfix(POSITION, InfixOperator.EQUAL)
                                                        .addChild(new ExprNumber(POSITION, 5))
                                                        .addChild(new ExprInfix(POSITION, InfixOperator.SHR)
                                                                .addChild(new ExprInfix(POSITION, InfixOperator.SHL)
                                                                        .addChild(new ExprInfix(POSITION, InfixOperator.MULTIPLY)
                                                                                .addChild(new ExprUnary(POSITION, UnaryOperator.SUBTRACT)
                                                                                        .addChild(new ExprNumber(POSITION, 5)))
                                                                                .addChild(new ExprNumber(POSITION, 6)))
                                                                        .addChild(new ExprInfix(POSITION, InfixOperator.SUBTRACT)
                                                                                .addChild(new ExprNumber(POSITION, 4))
                                                                                .addChild(new ExprNumber(POSITION, 1))))
                                                                .addChild(new ExprNumber(POSITION, 2))))))),
                program
        );
    }
}
