/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080.visitors;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Evaluated;
import net.emustudio.plugins.compiler.asm.ast.Program;
import net.emustudio.plugins.compiler.asm.ast.expr.*;
import net.emustudio.plugins.compiler.asm.ast.pseudo.*;
import net.emustudio.plugins.compiler.asm.i8080.InstrExpr;
import net.emustudio.plugins.compiler.asm.i8080.InstrNoArgs;
import net.emustudio.plugins.compiler.asm.i8080.InstrRegExpr;
import net.emustudio.plugins.compiler.asm.i8080.InstrRegPairExpr;
import net.emustudio.plugins.compiler.asm.visitors.EvaluateExprVisitor;
import org.junit.Test;

import java.nio.file.Path;

import static net.emustudio.plugins.compiler.asm.AsmParser.*;
import static net.emustudio.plugins.compiler.asm.CompileError.ERROR_AMBIGUOUS_EXPRESSION;
import static net.emustudio.plugins.compiler.asm.i8080.Utils.assertTrees;
import static org.junit.Assert.*;

public class EvaluateExprVisitorTest {
    private final static SourceCodePosition POSITION = new SourceCodePosition(Path.of(""), 1, 0);

    @Test
    public void testEvaluateIFwithForwardConst() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new InstrRegExpr(POSITION, OPCODE_MVI, REG_A)
                        .addChild(new ExprId(POSITION, "const")))
                .addChild(new PseudoIf(POSITION)
                        .addChild(new PseudoIfExpression(POSITION)
                                .addChild(new ExprInfix(POSITION, InfixOperator.EQUAL)
                                        .addChild(new ExprCurrentAddress(POSITION))
                                        .addChild(new ExprNumber(POSITION, 2))))
                        .addChild(new InstrExpr(POSITION, OPCODE_RST)
                                .addChild(new ExprNumber(POSITION, 0))))
                .addChild(new PseudoEqu(POSITION, "const")
                        .addChild(new ExprInfix(POSITION, InfixOperator.ADD)
                                .addChild(new ExprCurrentAddress(POSITION))
                                .addChild(new ExprCurrentAddress(POSITION))));

        EvaluateExprVisitor visitor = new EvaluateExprVisitor();
        visitor.visit(program);

        assertTrees(
                new Program(Path.of(""))
                        .addChild(new InstrRegExpr(POSITION, OPCODE_MVI, REG_A)
                                .addChild(new Evaluated(POSITION, 6)))
                        .addChild(new InstrExpr(POSITION, OPCODE_RST)
                                .addChild(new Evaluated(POSITION, 0))),
                program
        );
        assertEquals(0, program.getChild(0).getAddress());
        assertEquals(2, program.getChild(1).getAddress());
    }

    @Test
    public void testEvaluateIFwithForwardAddressReference() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new PseudoIf(POSITION)
                        .addChild(new PseudoIfExpression(POSITION)
                                .addChild(new ExprInfix(POSITION, InfixOperator.EQUAL)
                                        .addChild(new ExprCurrentAddress(POSITION))
                                        .addChild(new ExprId(POSITION, "const"))))
                        .addChild(new InstrExpr(POSITION, OPCODE_RST)
                                .addChild(new ExprNumber(POSITION, 0))))
                .addChild(new PseudoEqu(POSITION, "const")
                        .addChild(new ExprInfix(POSITION, InfixOperator.ADD)
                                .addChild(new ExprCurrentAddress(POSITION))
                                .addChild(new ExprCurrentAddress(POSITION))));

        EvaluateExprVisitor visitor = new EvaluateExprVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasError(ERROR_AMBIGUOUS_EXPRESSION));
    }

    @Test
    public void testEvaluateIFexcludeBlock() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new PseudoIf(POSITION)
                        .addChild(new PseudoIfExpression(POSITION)
                                .addChild(new ExprNumber(POSITION, 0)))
                        .addChild(new InstrExpr(POSITION, OPCODE_RST)
                                .addChild(new ExprNumber(POSITION, 0))));

        EvaluateExprVisitor visitor = new EvaluateExprVisitor();
        visitor.visit(program);

        assertTrees(new Program(Path.of("")), program);
    }

    @Test
    public void testEvaluateSETforwardTwoTimes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new InstrRegExpr(POSITION, OPCODE_MVI, REG_A)
                        .addChild(new ExprId(POSITION, "const")))
                .addChild(new PseudoVar(POSITION, "const")
                        .addChild(new ExprNumber(POSITION, 1)))
                .addChild(new InstrRegExpr(POSITION, OPCODE_MVI, REG_B)
                        .addChild(new ExprId(POSITION, "const")))
                .addChild(new PseudoVar(POSITION, "const")
                        .addChild(new ExprNumber(POSITION, 2)));

        EvaluateExprVisitor visitor = new EvaluateExprVisitor();
        visitor.visit(program);

        assertTrees(
                new Program(Path.of(""))
                        .addChild(new InstrRegExpr(POSITION, OPCODE_MVI, REG_A)
                                .addChild(new Evaluated(POSITION, 1)))
                        .addChild(new PseudoVar(POSITION, "const")
                                .addChild(new Evaluated(POSITION, 1)))
                        .addChild(new InstrRegExpr(POSITION, OPCODE_MVI, REG_B)
                                .addChild(new Evaluated(POSITION, 1)))
                        .addChild(new PseudoVar(POSITION, "const")
                                .addChild(new Evaluated(POSITION, 2))),
                program
        );
    }

    @Test
    public void macroInstructionUsesTheAddressOfTheLabelPassedAsArgument() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new PseudoLabel(POSITION, "label"))
                .addChild(new PseudoMacroCall(POSITION, "x")
                        .addChild(new PseudoMacroArgument(POSITION)
                                .addChild(new ExprId(POSITION, "addr"))
                                .addChild(new ExprId(POSITION, "label")))
                        .addChild(new InstrRegPairExpr(POSITION, OPCODE_LXI, REG_B)
                                .addChild(new ExprId(POSITION, "addr"))));
        EvaluateExprVisitor visitor = new EvaluateExprVisitor();

        visitor.visit(program);

        assertTrees(
                new Program(Path.of(""))
                        .addChild(new PseudoLabel(POSITION, "label"))
                        .addChild(new PseudoMacroCall(POSITION, "x")
                                .addChild(new PseudoMacroArgument(POSITION)
                                        .addChild(new ExprId(POSITION, "addr"))
                                        .addChild(new Evaluated(POSITION, 0)))
                                .addChild(new InstrRegPairExpr(POSITION, OPCODE_LXI, REG_B)
                                        .addChild(new Evaluated(POSITION, 0)))),
                program
        );
    }

    @Test
    public void testEvaluateMacroCallAmbiguous() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new PseudoMacroCall(POSITION, "x")
                        .addChild(new PseudoMacroArgument(POSITION)
                                .addChild(new ExprId(POSITION, "label"))
                                .addChild(new ExprId(POSITION, "addr")))
                        .addChild(new InstrRegPairExpr(POSITION, OPCODE_LXI, REG_B)
                                .addChild(new ExprId(POSITION, "addr"))))
                .addChild(new PseudoLabel(POSITION, "label"));

        EvaluateExprVisitor visitor = new EvaluateExprVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasError(ERROR_AMBIGUOUS_EXPRESSION));
    }

    @Test
    public void testEvaluateMacroScopedArguments() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new PseudoMacroCall(POSITION, "x")
                        .addChild(new PseudoMacroArgument(POSITION)
                                .addChild(new ExprId(POSITION, "arg"))
                                .addChild(new ExprNumber(POSITION, 0)))
                        .addChild(new InstrRegPairExpr(POSITION, OPCODE_LXI, REG_B)
                                .addChild(new ExprId(POSITION, "arg")))
                        .addChild(new PseudoMacroCall(POSITION, "y")
                                .addChild(new PseudoMacroArgument(POSITION)
                                        .addChild(new ExprId(POSITION, "arg"))
                                        .addChild(new ExprNumber(POSITION, 1)))
                                .addChild(new InstrRegPairExpr(POSITION, OPCODE_LXI, REG_B)
                                        .addChild(new ExprId(POSITION, "arg"))))
                        .addChild(new InstrRegPairExpr(POSITION, OPCODE_LXI, REG_B)
                                .addChild(new ExprId(POSITION, "arg"))));

        EvaluateExprVisitor visitor = new EvaluateExprVisitor();
        visitor.visit(program);

        assertTrees(
                new Program(Path.of(""))
                        .addChild(new PseudoMacroCall(POSITION, "x")
                                .addChild(new PseudoMacroArgument(POSITION)
                                        .addChild(new ExprId(POSITION, "arg"))
                                        .addChild(new Evaluated(POSITION, 0)))
                                .addChild(new InstrRegPairExpr(POSITION, OPCODE_LXI, REG_B)
                                        .addChild(new Evaluated(POSITION, 0)))
                                .addChild(new PseudoMacroCall(POSITION, "y")
                                        .addChild(new PseudoMacroArgument(POSITION)
                                                .addChild(new ExprId(POSITION, "arg"))
                                                .addChild(new Evaluated(POSITION, 1)))
                                        .addChild(new InstrRegPairExpr(POSITION, OPCODE_LXI, REG_B)
                                                .addChild(new Evaluated(POSITION, 1))))
                                .addChild(new InstrRegPairExpr(POSITION, OPCODE_LXI, REG_B)
                                        .addChild(new Evaluated(POSITION, 0)))),
                program
        );
    }

    @Test
    public void evaluatedLabelKeepsItsInstruction() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new PseudoLabel(POSITION, "label")
                        .addChild(new InstrNoArgs(POSITION, OPCODE_RET)));
        EvaluateExprVisitor visitor = new EvaluateExprVisitor();

        visitor.visit(program);

        assertTrees(
                new Program(Path.of("")).addChild(new PseudoLabel(POSITION, "label")
                        .addChild(new InstrNoArgs(POSITION, OPCODE_RET))),
                program
        );
    }
}
