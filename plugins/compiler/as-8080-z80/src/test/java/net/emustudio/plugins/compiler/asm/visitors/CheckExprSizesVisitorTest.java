/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.visitors;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Evaluated;
import net.emustudio.plugins.compiler.asm.ast.Program;
import net.emustudio.plugins.compiler.asm.ast.data.DataDB;
import net.emustudio.plugins.compiler.asm.ast.data.DataDS;
import net.emustudio.plugins.compiler.asm.ast.data.DataDW;
import org.junit.Test;

import java.nio.file.Path;

import static net.emustudio.plugins.compiler.asm.AsmParser.*;
import static net.emustudio.plugins.compiler.asm.CompileError.ERROR_EXPRESSION_IS_BIGGER_THAN_EXPECTED;
import static net.emustudio.plugins.compiler.asm.CompileError.ERROR_VALUE_OUT_OF_BOUNDS;
import static org.junit.Assert.assertTrue;

public class CheckExprSizesVisitorTest {
    private final static SourceCodePosition POSITION = new SourceCodePosition(Path.of(""), 1, 0);

    @Test
    public void testDBoneByte() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new DataDB(POSITION)
                        .addChild(new Evaluated(POSITION, 0xFF)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasNoErrors());
    }

    @Test
    public void testDBtwoBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new DataDB(POSITION)
                        .addChild(new Evaluated(POSITION, 0xFF))
                        .addChild(new Evaluated(POSITION, 0x100))); // bad size

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasError(ERROR_EXPRESSION_IS_BIGGER_THAN_EXPECTED));
    }

    @Test
    public void testDWtwoBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new DataDW(POSITION)
                        .addChild(new Evaluated(POSITION, 0xFFFF)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasNoErrors());
    }

    @Test
    public void testDWthreeBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new DataDW(POSITION)
                        .addChild(new Evaluated(POSITION, 0xFFFF))
                        .addChild(new Evaluated(POSITION, 0x10000)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasError(ERROR_EXPRESSION_IS_BIGGER_THAN_EXPECTED));
    }

    @Test
    public void testDStwoBytes() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new DataDS(POSITION)
                        .addChild(new Evaluated(POSITION, 0xFFFF)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasNoErrors());
    }

    @Test
    public void testDSCanReserveTheFullAddressSpace() {
        Program program = new Program(Path.of(""));
        program
                .addChild(new DataDS(POSITION)
                        .addChild(new Evaluated(POSITION, 0x10000)));

        CheckExprSizesVisitor visitor = new CheckExprSizesVisitor();
        visitor.visit(program);

        assertTrue(program.env().hasNoErrors());
    }

    @Test
    public void dsRejectsOneByteMoreThanTheAddressSpace() {
        Program program = new Program(Path.of(""));
        program.addChild(new DataDS(POSITION).addChild(new Evaluated(POSITION, 0x10001)));

        new CheckExprSizesVisitor().visit(program);

        assertTrue(program.env().hasError(ERROR_VALUE_OUT_OF_BOUNDS));
    }
}
