/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.parser;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Program;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDB;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDS;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDW;
import net.emustudio.plugins.compiler.as8080.ast.expr.ExprNumber;
import net.emustudio.plugins.compiler.as8080.ast.expr.ExprString;
import net.emustudio.plugins.compiler.as8080.ast.expr.ExprUnary;
import net.emustudio.plugins.compiler.as8080.ast.expr.UnaryOperator;
import net.emustudio.plugins.compiler.as8080.ast.instr.InstrNoArgs;
import org.junit.Test;

import java.nio.file.Path;

import static net.emustudio.plugins.compiler.as8080.As8080Parser.OPCODE_STC;
import static net.emustudio.plugins.compiler.as8080.Utils.assertTrees;
import static net.emustudio.plugins.compiler.as8080.Utils.parseProgram;

public class ParseDataTest {
    private final static SourceCodePosition POSITION = new SourceCodePosition(Path.of(""), 1, 0);

    @Test
    public void testDBstring1() {
        Program program = parseProgram("db 'hello'");
        assertTrees(new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new ExprString(POSITION, "hello"))),
                program
        );
    }

    @Test
    public void testDBstring2() {
        Program program = parseProgram("db \"hello\"");
        assertTrees(new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new ExprString(POSITION, "hello"))),
                program
        );
    }

    @Test
    public void testDBinstruction() {
        Program program = parseProgram("db stc");
        assertTrees(
                new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new InstrNoArgs(POSITION, OPCODE_STC))),
                program
        );
    }

    @Test
    public void testMultipleDB() {
        Program program = parseProgram("db -1,2,3");
        assertTrees(new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new ExprUnary(POSITION, UnaryOperator.SUBTRACT)
                                        .addChild(new ExprNumber(POSITION, 1)))
                                .addChild(new ExprNumber(POSITION, 2))
                                .addChild(new ExprNumber(POSITION, 3))),
                program
        );
    }

    @Test
    public void testDBwithNegativeValue() {
        Program program = parseProgram("db -1");
        assertTrees(new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new ExprUnary(POSITION, UnaryOperator.SUBTRACT)
                                        .addChild(new ExprNumber(POSITION, 1)))),
                program
        );
    }

    @Test
    public void testMultipleDBstringNumberString() {
        Program program = parseProgram("db -1,'hello',3");
        assertTrees(new Program(Path.of(""))
                        .addChild(new DataDB(POSITION)
                                .addChild(new ExprUnary(POSITION, UnaryOperator.SUBTRACT)
                                        .addChild(new ExprNumber(POSITION, 1)))
                                .addChild(new ExprString(POSITION, "hello"))
                                .addChild(new ExprNumber(POSITION, 3))),
                program
        );
    }

    @Test
    public void testMultipleDW() {
        Program program = parseProgram("dw -1,2,3");
        assertTrees(new Program(Path.of(""))
                        .addChild(new DataDW(POSITION)
                                .addChild(new ExprUnary(POSITION, UnaryOperator.SUBTRACT)
                                        .addChild(new ExprNumber(POSITION, 1)))
                                .addChild(new ExprNumber(POSITION, 2))
                                .addChild(new ExprNumber(POSITION, 3))),
                program
        );
    }

    @Test
    public void testDWwithNegativeValue() {
        Program program = parseProgram("dw -1");
        assertTrees(new Program(Path.of(""))
                        .addChild(new DataDW(POSITION)
                                .addChild(new ExprUnary(POSITION, UnaryOperator.SUBTRACT)
                                        .addChild(new ExprNumber(POSITION, 1)))),
                program
        );
    }

    @Test
    public void testDS() {
        Program program = parseProgram("ds 0x55");
        assertTrees(new Program(Path.of(""))
                        .addChild(new DataDS(POSITION)
                                .addChild(new ExprNumber(POSITION, 0x55))),
                program
        );
    }
}
