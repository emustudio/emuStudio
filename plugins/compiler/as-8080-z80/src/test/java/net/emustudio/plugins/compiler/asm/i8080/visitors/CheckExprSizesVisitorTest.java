/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080.visitors;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Evaluated;
import net.emustudio.plugins.compiler.asm.ast.Program;
import net.emustudio.plugins.compiler.asm.ast.expr.ExprId;
import net.emustudio.plugins.compiler.asm.ast.pseudo.PseudoMacroArgument;
import net.emustudio.plugins.compiler.asm.ast.pseudo.PseudoMacroCall;
import net.emustudio.plugins.compiler.asm.ast.pseudo.PseudoOrg;
import net.emustudio.plugins.compiler.asm.i8080.InstrExpr;
import net.emustudio.plugins.compiler.asm.i8080.InstrRegExpr;
import net.emustudio.plugins.compiler.asm.i8080.InstrRegPairExpr;
import net.emustudio.plugins.compiler.asm.visitors.CheckExprSizesVisitor;
import org.junit.Test;

import java.nio.file.Path;

import static net.emustudio.plugins.compiler.asm.AsmParser.*;
import static net.emustudio.plugins.compiler.asm.CompileError.ERROR_EXPRESSION_IS_BIGGER_THAN_EXPECTED;
import static net.emustudio.plugins.compiler.asm.CompileError.ERROR_VALUE_OUT_OF_BOUNDS;
import static net.emustudio.plugins.compiler.asm.i8080.Utils.assertTrees;
import static org.junit.Assert.assertTrue;

public class CheckExprSizesVisitorTest {
    private final static SourceCodePosition POSITION = new SourceCodePosition(Path.of(""), 1, 0);

    @Test
    public void testInstrExprTwoBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new InstrExpr(POSITION, OPCODE_ADI)
                        .addChild(new Evaluated(POSITION, 0xFF00)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasError(ERROR_EXPRESSION_IS_BIGGER_THAN_EXPECTED));
    }

    @Test
    public void testInstrExprThreeBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new InstrExpr(POSITION, OPCODE_JMP)
                        .addChild(new Evaluated(POSITION, 0xFF000)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasError(ERROR_EXPRESSION_IS_BIGGER_THAN_EXPECTED));
    }

    @Test
    public void testInstrRegExprOneByte() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new InstrRegExpr(POSITION, OPCODE_MVI, REG_A)
                        .addChild(new Evaluated(POSITION, 0xFF)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasNoErrors());
    }

    @Test
    public void testInstrRegExprTwoBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new InstrRegExpr(POSITION, OPCODE_MVI, REG_A)
                        .addChild(new Evaluated(POSITION, 0x100))); // bad size

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasError(ERROR_EXPRESSION_IS_BIGGER_THAN_EXPECTED));
    }

    @Test
    public void testInstrRegPairExprTwoBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new InstrRegPairExpr(POSITION, OPCODE_LXI, REG_B)
                        .addChild(new Evaluated(POSITION, 0xFFFF)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasNoErrors());
    }

    @Test
    public void testInstrRegPairExprThreeBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new InstrRegPairExpr(POSITION, OPCODE_LXI, REG_B)
                        .addChild(new Evaluated(POSITION, 0x10000))); // bad size

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasError(ERROR_EXPRESSION_IS_BIGGER_THAN_EXPECTED));
    }

    @Test
    public void testPseudoOrgTwoBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new PseudoOrg(POSITION)
                        .addChild(new Evaluated(POSITION, 0xFFFF)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasNoErrors());
    }

    @Test
    public void originRejectsAddressesAboveFFFF() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new PseudoOrg(POSITION)
                        .addChild(new Evaluated(POSITION, 0x10000)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasError(ERROR_VALUE_OUT_OF_BOUNDS));
    }

    @Test
    public void testMacroArgumentsAreRemoved() {
        Program program = new Program(Path.of(""));
        program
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
                                .addChild(new Evaluated(POSITION, 0))));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrees(
                new Program(Path.of(""))
                        .addChild(new PseudoMacroCall(POSITION, "x")
                                .addChild(new InstrRegPairExpr(POSITION, OPCODE_LXI, REG_B)
                                        .addChild(new Evaluated(POSITION, 0)))
                                .addChild(new PseudoMacroCall(POSITION, "y")
                                        .addChild(new InstrRegPairExpr(POSITION, OPCODE_LXI, REG_B)
                                                .addChild(new Evaluated(POSITION, 1))))
                                .addChild(new InstrRegPairExpr(POSITION, OPCODE_LXI, REG_B)
                                        .addChild(new Evaluated(POSITION, 0)))),
                program
        );
    }
}
