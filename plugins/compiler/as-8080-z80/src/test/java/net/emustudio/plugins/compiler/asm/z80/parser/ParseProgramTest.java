/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80.parser;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Program;
import net.emustudio.plugins.compiler.asm.ast.expr.ExprNumber;
import net.emustudio.plugins.compiler.asm.ast.expr.ExprUnary;
import net.emustudio.plugins.compiler.asm.ast.expr.UnaryOperator;
import net.emustudio.plugins.compiler.asm.z80.Instr;
import net.emustudio.plugins.compiler.asm.z80.InstrXD;
import org.junit.Test;

import java.nio.file.Path;

import static net.emustudio.plugins.compiler.asm.AsmParser.*;
import static net.emustudio.plugins.compiler.asm.z80.Utils.assertTrees;
import static net.emustudio.plugins.compiler.asm.z80.Utils.parseProgram;

public class ParseProgramTest {
    private final static SourceCodePosition POSITION = new SourceCodePosition(Path.of(""), 1, 0);

    @Test
    public void testEmptyProgram() {
        Program program = parseProgram("");
        assertTrees(new Program(Path.of("")), program);
    }

    @Test
    public void testSingleInstrNoNewline() {
        Program program = parseProgram("nop");
        assertTrees(new Program(Path.of("")).addChild(new Instr(POSITION, OPCODE_Z80_NOP, 0, 0, 0)), program);
    }

    @Test
    public void testSingleInstrWithNewline() {
        Program program = parseProgram("nop\n");
        assertTrees(new Program(Path.of("")).addChild(new Instr(POSITION, OPCODE_Z80_NOP, 0, 0, 0)), program);
    }

    @Test
    public void testMultipleInstrTrailingNewline() {
        Program program = parseProgram("nop\nhalt\n");
        assertTrees(new Program(Path.of(""))
                        .addChild(new Instr(POSITION, OPCODE_Z80_NOP, 0, 0, 0))
                        .addChild(new Instr(POSITION, OPCODE_Z80_HALT, 1, 6, 6)),
                program);
    }

    @Test
    public void testMultipleInstrNoTrailingNewline() {
        Program program = parseProgram("nop\nhalt");
        assertTrees(new Program(Path.of(""))
                        .addChild(new Instr(POSITION, OPCODE_Z80_NOP, 0, 0, 0))
                        .addChild(new Instr(POSITION, OPCODE_Z80_HALT, 1, 6, 6)),
                program);
    }

    @Test
    public void testCommentOnly() {
        Program program = parseProgram("; just a comment");
        assertTrees(new Program(Path.of("")), program);
    }

    @Test
    public void testEmptyLines() {
        Program program = parseProgram("\n\n\nnop\n\n");
        assertTrees(new Program(Path.of("")).addChild(new Instr(POSITION, OPCODE_Z80_NOP, 0, 0, 0)), program);
    }

    @Test
    public void testDisplacementMinusInParser() {
        // ld a, (ix - 5) should parse with ExprUnary wrapping the displacement expression
        Program program = parseProgram("ld a, (ix - 5)");
        assertTrees(new Program(Path.of(""))
                        .addChild(new InstrXD(POSITION, OPCODE_Z80_LD, 0xDD, 1, 7, 6)
                                .addChild(new ExprUnary(POSITION, UnaryOperator.SUBTRACT)
                                        .addChild(new ExprNumber(POSITION, 5)))),
                program);
    }

    @Test
    public void testDisplacementPlusInParser() {
        // ld a, (ix + 5) should parse normally (no ExprUnary)
        Program program = parseProgram("ld a, (ix + 5)");
        assertTrees(new Program(Path.of(""))
                        .addChild(new InstrXD(POSITION, OPCODE_Z80_LD, 0xDD, 1, 7, 6)
                                .addChild(new ExprNumber(POSITION, 5))),
                program);
    }
}

