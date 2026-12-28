/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80.visitors;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ProgramImage;
import net.emustudio.plugins.compiler.asm.ast.Evaluated;
import net.emustudio.plugins.compiler.asm.ast.Program;
import net.emustudio.plugins.compiler.asm.ast.data.DataDB;
import net.emustudio.plugins.compiler.asm.ast.data.DataDS;
import net.emustudio.plugins.compiler.asm.ast.data.DataDW;
import net.emustudio.plugins.compiler.asm.ast.pseudo.PseudoMacroCall;
import net.emustudio.plugins.compiler.asm.ast.pseudo.PseudoOrg;
import net.emustudio.plugins.compiler.asm.visitors.GenerateCodeVisitor;
import net.emustudio.plugins.compiler.asm.z80.Instr;
import org.junit.Test;

import java.nio.file.Path;
import java.util.Map;

import static net.emustudio.plugins.compiler.asm.AsmParser.*;
import static org.junit.Assert.assertEquals;

public class GenerateCodeVisitorTest {
    private final static SourceCodePosition POSITION = new SourceCodePosition(Path.of(""), 1, 0);

    @Test
    public void testCodeGeneration() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new DataDB(POSITION)
                        .addChild(new Evaluated(POSITION, 255))
                        .addChild(new Instr(POSITION, OPCODE_Z80_RST, 3, 0, 7)
                                .addChild(new Evaluated(POSITION, 4))))
                .addChild(new DataDW(POSITION)
                        .addChild(new Evaluated(POSITION, 1)))
                .addChild(new DataDS(POSITION)
                        .addChild(new Evaluated(POSITION, 5)))
                .addChild(new PseudoMacroCall(POSITION, "x")
                        .addChild(new Instr(POSITION, OPCODE_Z80_LD, 0, 0, 1)
                                .setSizeBytes(3)
                                .addChild(new Evaluated(POSITION, 0xFEAB).setSizeBytes(2)))
                        .addChild(new PseudoMacroCall(POSITION, "y")
                                .addChild(new Instr(POSITION, OPCODE_Z80_LD, 0, 2, 1)
                                        .setSizeBytes(3)
                                        .addChild(new Evaluated(POSITION, 1).setSizeBytes(2))))
                        .addChild(new Instr(POSITION, OPCODE_Z80_LD, 0, 4, 1)
                                .setSizeBytes(3)
                                .addChild(new Evaluated(POSITION, 0x1234).setSizeBytes(2))));

        ProgramImage image = new ProgramImage(false);
        GenerateCodeVisitor visitor = new GenerateCodeVisitor(image);
        visitor.visit(program);
        Map<Integer, Byte> code = image.getCode();

        assertEquals((byte) 255, code.get(0).byteValue());
        assertEquals((byte) 0xc7, code.get(1).byteValue());
        assertEquals(1, code.get(2).byteValue()); // dw - lower byte
        assertEquals(0, code.get(3).byteValue()); // dw - upper byte
        assertEquals(0, code.get(4).byteValue());
        assertEquals(0, code.get(5).byteValue());
        assertEquals(0, code.get(6).byteValue());
        assertEquals(0, code.get(7).byteValue());
        assertEquals(0, code.get(8).byteValue());
        assertEquals(1, code.get(9).byteValue()); // ld bc
        assertEquals((byte) 0xAB, code.get(10).byteValue());
        assertEquals((byte) 0xFE, code.get(11).byteValue());
        assertEquals(0x11, code.get(12).byteValue()); // ld de
        assertEquals(1, code.get(13).byteValue());
        assertEquals(0, code.get(14).byteValue());
        assertEquals(0x21, code.get(15).byteValue()); // ld hl
        assertEquals(0x34, code.get(16).byteValue());
        assertEquals(0x12, code.get(17).byteValue());
    }

    @Test
    public void orgCanSeekBackwardWithoutFillingTheGap() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new PseudoOrg(POSITION)
                        .addChild(new Evaluated(POSITION, 5)))
                .addChild(new Instr(POSITION, OPCODE_Z80_CALL, 3, 0, 4)
                        .setSizeBytes(3)
                        .addChild(new Evaluated(POSITION, 0x400).setSizeBytes(2)))
                .addChild(new PseudoOrg(POSITION)
                        .addChild(new Evaluated(POSITION, 0)))
                .addChild(new Instr(POSITION, OPCODE_Z80_EX, 3, 5, 3));

        ProgramImage image = new ProgramImage(false);
        GenerateCodeVisitor visitor = new GenerateCodeVisitor(image);

        visitor.visit(program);

        assertEquals(Map.of(0, (byte) 0xEB, 5, (byte) 0xC4, 6, (byte) 0, 7, (byte) 4), image.getCode());
    }
}
