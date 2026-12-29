/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.visitors;

import net.emustudio.plugins.compiler.asm.AsmParser.RLineContext;
import net.emustudio.plugins.compiler.asm.AsmParserBaseVisitor;
import net.emustudio.plugins.compiler.asm.ast.Node;
import net.emustudio.plugins.compiler.asm.ast.Program;

import java.util.Objects;

/**
 * The visitor creates internal AST (= "Program") of the parse tree.
 */
public class CreateProgramVisitor extends AsmParserBaseVisitor<Program> {
    private final Program program;

    public CreateProgramVisitor(Program program) {
        this.program = Objects.requireNonNull(program);
    }

    @Override
    public Program visitRLine(RLineContext ctx) {
        Node statement = lineVisitor().visitRLine(ctx);
        if (statement != null) {
            program.addChild(statement);
        }
        return program;
    }

    private CreateLineVisitor lineVisitor() {
        return CreateVisitors.line(program.position.getFile());
    }
}
