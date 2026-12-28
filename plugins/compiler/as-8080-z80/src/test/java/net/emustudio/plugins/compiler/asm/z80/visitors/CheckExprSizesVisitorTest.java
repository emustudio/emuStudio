/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80.visitors;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Evaluated;
import net.emustudio.plugins.compiler.asm.ast.Program;
import net.emustudio.plugins.compiler.asm.ast.expr.ExprId;
import net.emustudio.plugins.compiler.asm.ast.pseudo.PseudoMacroArgument;
import net.emustudio.plugins.compiler.asm.ast.pseudo.PseudoMacroCall;
import net.emustudio.plugins.compiler.asm.ast.pseudo.PseudoOrg;
import net.emustudio.plugins.compiler.asm.visitors.CheckExprSizesVisitor;
import net.emustudio.plugins.compiler.asm.z80.Instr;
import org.junit.Test;

import java.nio.file.Path;

import static net.emustudio.plugins.compiler.asm.AsmParser.*;
import static net.emustudio.plugins.compiler.asm.CompileError.ERROR_VALUE_OUT_OF_BOUNDS;
import static net.emustudio.plugins.compiler.asm.z80.Utils.assertTrees;
import static org.junit.Assert.assertTrue;

public class CheckExprSizesVisitorTest {
    private final static SourceCodePosition POSITION = new SourceCodePosition(Path.of(""), 1, 0);

    @Test
    public void testInstrExprTwoBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new Instr(POSITION, OPCODE_Z80_ADD, 3, 0, 6).setSizeBytes(2)
                        .addChild(new Evaluated(POSITION, 0xFF00).setSizeBytes(1)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasError(ERROR_VALUE_OUT_OF_BOUNDS));
    }

    @Test
    public void testInstrExprThreeBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new Instr(POSITION, OPCODE_Z80_JP, 3, 0, 3).setSizeBytes(3)
                        .addChild(new Evaluated(POSITION, 0xFF000).setSizeBytes(2)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasError(ERROR_VALUE_OUT_OF_BOUNDS));
    }

    @Test
    public void testInstrRegExprOneByte() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new Instr(POSITION, OPCODE_Z80_LD, 0, 7, 6).setSizeBytes(2)
                        .addChild(new Evaluated(POSITION, 0xFF).setSizeBytes(1)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasNoErrors());
    }

    @Test
    public void testInstrRegExprTwoBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new Instr(POSITION, OPCODE_Z80_LD, 0, 7, 6).setSizeBytes(2)
                        .addChild(new Evaluated(POSITION, 0x100).setSizeBytes(1))); // bad size

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasError(ERROR_VALUE_OUT_OF_BOUNDS));
    }

    @Test
    public void testInstrRegPairExprTwoBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new Instr(POSITION, OPCODE_Z80_LD, 0, 0, 1).setSizeBytes(3)
                        .addChild(new Evaluated(POSITION, 0xFFFF).setSizeBytes(2)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasNoErrors());
    }

    @Test
    public void testInstrRegPairExprThreeBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new Instr(POSITION, OPCODE_Z80_LD, 0, 0, 1).setSizeBytes(3)
                        .addChild(new Evaluated(POSITION, 0x10000).setSizeBytes(2))); // bad size

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasError(ERROR_VALUE_OUT_OF_BOUNDS));
    }

    @Test
    public void testPseudoOrgTwoBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new PseudoOrg(POSITION).setSizeBytes(2)
                        .addChild(new Evaluated(POSITION, 0xFFFF).setSizeBytes(2)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasNoErrors());
    }

    @Test
    public void originRejectsAddressesAboveFFFF() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new PseudoOrg(POSITION).setSizeBytes(2)
                        .addChild(new Evaluated(POSITION, 0x10000).setSizeBytes(2)));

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
                        .addChild(new Instr(POSITION, OPCODE_Z80_LD, 0, 0, 1).setSizeBytes(3)
                                .addChild(new Evaluated(POSITION, 0).setSizeBytes(2)))
                        .addChild(new PseudoMacroCall(POSITION, "y")
                                .addChild(new PseudoMacroArgument(POSITION)
                                        .addChild(new ExprId(POSITION, "arg"))
                                        .addChild(new Evaluated(POSITION, 1)))
                                .addChild(new Instr(POSITION, OPCODE_Z80_LD, 0, 0, 1).setSizeBytes(3)
                                        .addChild(new Evaluated(POSITION, 1).setSizeBytes(2))))
                        .addChild(new Instr(POSITION, OPCODE_Z80_LD, 0, 0, 1).setSizeBytes(3)
                                .addChild(new Evaluated(POSITION, 0).setSizeBytes(2))));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrees(
                new Program(Path.of(""))
                        .addChild(new PseudoMacroCall(POSITION, "x")
                                .addChild(new Instr(POSITION, OPCODE_Z80_LD, 0, 0, 1).setSizeBytes(3)
                                        .addChild(new Evaluated(POSITION, 0).setSizeBytes(2)))
                                .addChild(new PseudoMacroCall(POSITION, "y")
                                        .addChild(new Instr(POSITION, OPCODE_Z80_LD, 0, 0, 1).setSizeBytes(3)
                                                .addChild(new Evaluated(POSITION, 1).setSizeBytes(2))))
                                .addChild(new Instr(POSITION, OPCODE_Z80_LD, 0, 0, 1).setSizeBytes(3)
                                        .addChild(new Evaluated(POSITION, 0).setSizeBytes(2)))),
                program
        );
    }
}
