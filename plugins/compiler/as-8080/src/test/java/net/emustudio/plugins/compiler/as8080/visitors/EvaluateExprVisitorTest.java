/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.visitors;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Evaluated;
import net.emustudio.plugins.compiler.as8080.ast.Program;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDB;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDS;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDW;
import net.emustudio.plugins.compiler.as8080.ast.expr.*;
import net.emustudio.plugins.compiler.as8080.ast.instr.InstrExpr;
import net.emustudio.plugins.compiler.as8080.ast.instr.InstrNoArgs;
import net.emustudio.plugins.compiler.as8080.ast.instr.InstrRegExpr;
import net.emustudio.plugins.compiler.as8080.ast.instr.InstrRegPairExpr;
import net.emustudio.plugins.compiler.as8080.ast.pseudo.*;
import org.junit.Test;

import java.nio.file.Path;
import java.util.List;

import static net.emustudio.plugins.compiler.as8080.As8080Parser.*;
import static net.emustudio.plugins.compiler.as8080.CompileError.ERROR_AMBIGUOUS_EXPRESSION;
import static net.emustudio.plugins.compiler.as8080.Utils.assertTrees;
import static org.junit.Assert.*;

public class EvaluateExprVisitorTest {
    private final static SourceCodePosition POSITION = new SourceCodePosition(Path.of(""), 1, 0);

    @Test
    public void testEvaluateDB() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new DataDB(POSITION)
                        .addChild(new ExprInfix(POSITION, InfixOperator.ADD)
                                .addChild(new ExprNumber(POSITION, 1))
                                .addChild(new ExprNumber(POSITION, 2)))
                        .addChild(new ExprNumber(POSITION, 'h'))
                        .addChild(new ExprNumber(POSITION, 'e'))
                        .addChild(new ExprNumber(POSITION, 'l'))
                        .addChild(new ExprNumber(POSITION, 'l'))
                        .addChild(new ExprNumber(POSITION, 'o'))
                );

        EvaluateExprVisitor visitor = new EvaluateExprVisitor();
        visitor.visit(program);

        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new Evaluated(POSITION, 3))
                                .addChild(new Evaluated(POSITION, 'h'))
                                .addChild(new Evaluated(POSITION, 'e'))
                                .addChild(new Evaluated(POSITION, 'l'))
                                .addChild(new Evaluated(POSITION, 'l'))
                                .addChild(new Evaluated(POSITION, 'o'))),
                program
        );
    }

    @Test
    public void testEvaluateDW() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new DataDW(POSITION)
                        .addChild(new ExprInfix(POSITION, InfixOperator.ADD)
                                .addChild(new ExprNumber(POSITION, 1))
                                .addChild(new ExprNumber(POSITION, 2))))
                .addChild(new DataDW(POSITION)
                        .addChild(new ExprNumber(POSITION, 0)));

        EvaluateExprVisitor visitor = new EvaluateExprVisitor();
        visitor.visit(program);

        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDW(POSITION)
                                .addChild(new Evaluated(POSITION, 3)))
                        .addChild(new DataDW(POSITION)
                                .addChild(new Evaluated(POSITION, 0))),
                program
        );
        assertEquals(0, program.getChild(0).getAddress());
        assertEquals(2, program.getChild(1).getAddress());
    }

    @Test
    public void testEvaluateDS() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new DataDS(POSITION)
                        .addChild(new ExprInfix(POSITION, InfixOperator.ADD)
                                .addChild(new ExprNumber(POSITION, 1))
                                .addChild(new ExprNumber(POSITION, 2))))
                .addChild(new DataDB(POSITION)
                        .addChild(new ExprNumber(POSITION, 0)));

        EvaluateExprVisitor visitor = new EvaluateExprVisitor();
        visitor.visit(program);

        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDS(POSITION)
                                .addChild(new Evaluated(POSITION, 3)))
                        .addChild(new DataDB(POSITION)
                                .addChild(new Evaluated(POSITION, 0))),
                program
        );
        assertEquals(0, program.getChild(0).getAddress());
        assertEquals(3, program.getChild(1).getAddress());
    }

    @Test
    public void testEvaluateDSambiguous() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new DataDS(POSITION)
                        .addChild(new ExprId(POSITION, "label")))
                .addChild(new PseudoLabel(POSITION, "label"));

        EvaluateExprVisitor visitor = new EvaluateExprVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasError(ERROR_AMBIGUOUS_EXPRESSION));
    }

    @Test
    public void testEvaluateDSconstReference() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new DataDS(POSITION)
                        .addChild(new ExprId(POSITION, "label")))
                .addChild(new PseudoEqu(POSITION, "label")
                        .addChild(new ExprNumber(POSITION, 5)));

        EvaluateExprVisitor visitor = new EvaluateExprVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasNoErrors());

        Evaluated label = program.env().get("label");
        assertNotNull(label);
        assertEquals(0, label.getAddress());

        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDS(POSITION)
                                .addChild(new Evaluated(POSITION, 5))),
                program
        );
    }

    @Test
    public void testEvaluateEQUfivePasses() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new PseudoEqu(POSITION, "one")
                        .addChild(new ExprId(POSITION, "two")))
                .addChild(new PseudoEqu(POSITION, "two")
                        .addChild(new ExprId(POSITION, "three")))
                .addChild(new PseudoEqu(POSITION, "three")
                        .addChild(new ExprId(POSITION, "four")))
                .addChild(new PseudoEqu(POSITION, "four")
                        .addChild(new ExprId(POSITION, "five")))
                .addChild(new PseudoEqu(POSITION, "five")
                        .addChild(new ExprCurrentAddress(POSITION)));

        EvaluateExprVisitor visitor = new EvaluateExprVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasNoErrors());
        assertTrees(new Program(Path.of("")), program);

        List<String> constants = List.of("one", "two", "three", "four", "five");
        for (String c : constants) {
            Evaluated constant = program.env().get(c);
            assertNotNull(constant);
            assertEquals(0, constant.getAddress());
            assertEquals(0, constant.value);
        }
    }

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
                .addChild(new PseudoSet(POSITION, "const")
                        .addChild(new ExprNumber(POSITION, 1)))
                .addChild(new InstrRegExpr(POSITION, OPCODE_MVI, REG_B)
                        .addChild(new ExprId(POSITION, "const")))
                .addChild(new PseudoSet(POSITION, "const")
                        .addChild(new ExprNumber(POSITION, 2)));

        EvaluateExprVisitor visitor = new EvaluateExprVisitor();
        visitor.visit(program);

        assertTrees(
                new Program(Path.of(""))
                        .addChild(new InstrRegExpr(POSITION, OPCODE_MVI, REG_A)
                                .addChild(new Evaluated(POSITION, 1)))
                        .addChild(new PseudoSet(POSITION, "const")
                                .addChild(new Evaluated(POSITION, 1)))
                        .addChild(new InstrRegExpr(POSITION, OPCODE_MVI, REG_B)
                                .addChild(new Evaluated(POSITION, 1)))
                        .addChild(new PseudoSet(POSITION, "const")
                                .addChild(new Evaluated(POSITION, 2))),
                program
        );
    }

    @Test
    public void testEvaluateSETforwardMoreTimes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new DataDB(POSITION)
                        .addChild(new ExprId(POSITION, "id")))
                .addChild(new PseudoSet(POSITION, "id")
                        .addChild(new ExprId(POSITION, "const")))
                .addChild(new PseudoSet(POSITION, "id")
                        .addChild(new ExprNumber(POSITION, 2)))
                .addChild(new PseudoEqu(POSITION, "const")
                        .addChild(new ExprNumber(POSITION, 1)));

        EvaluateExprVisitor visitor = new EvaluateExprVisitor();
        visitor.visit(program);

        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new Evaluated(POSITION, 1)))
                        .addChild(new PseudoSet(POSITION, "id")
                                .addChild(new Evaluated(POSITION, 1)))
                        .addChild(new PseudoSet(POSITION, "id")
                                .addChild(new Evaluated(POSITION, 2))),
                program
        );
    }

    @Test
    public void testTwoSETthenReference() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new PseudoSet(POSITION, "id")
                        .addChild(new ExprId(POSITION, "const")))
                .addChild(new PseudoSet(POSITION, "id")
                        .addChild(new ExprNumber(POSITION, 2)))
                .addChild(new PseudoEqu(POSITION, "const")
                        .addChild(new ExprNumber(POSITION, 1)))
                .addChild(new DataDB(POSITION)
                        .addChild(new ExprId(POSITION, "id")));

        EvaluateExprVisitor visitor = new EvaluateExprVisitor();
        visitor.visit(program);

        assertTrees(
                new Program(Path.of(""))
                        .addChild(new PseudoSet(POSITION, "id")
                                .addChild(new Evaluated(POSITION, 1)))
                        .addChild(new PseudoSet(POSITION, "id")
                                .addChild(new Evaluated(POSITION, 2)))
                        .addChild(new DataDB(POSITION)
                                .addChild(new Evaluated(POSITION, 2))),
                program
        );
    }

    @Test
    public void forwardLabelResolvesInEachByteExpressionInSourceOrder() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new DataDB(POSITION)
                        .addChild(new ExprInfix(POSITION, InfixOperator.ADD)
                                .addChild(new ExprCurrentAddress(POSITION))
                                .addChild(new ExprId(POSITION, "label")))
                        .addChild(new ExprInfix(POSITION, InfixOperator.ADD)
                                .addChild(new ExprCurrentAddress(POSITION))
                                .addChild(new ExprId(POSITION, "label")))
                        .addChild(new ExprInfix(POSITION, InfixOperator.ADD)
                                .addChild(new ExprCurrentAddress(POSITION))
                                .addChild(new ExprId(POSITION, "label"))))
                .addChild(new PseudoLabel(POSITION, "label"));
        EvaluateExprVisitor visitor = new EvaluateExprVisitor();

        visitor.visit(program);

        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new Evaluated(POSITION, 3))
                                .addChild(new Evaluated(POSITION, 4))
                                .addChild(new Evaluated(POSITION, 5)))
                        .addChild(new PseudoLabel(POSITION, "label")),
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
