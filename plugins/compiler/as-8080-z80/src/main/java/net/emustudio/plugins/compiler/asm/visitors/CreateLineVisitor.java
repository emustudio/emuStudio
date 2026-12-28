/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.visitors;

import net.emustudio.plugins.compiler.asm.AsmParser.RLineContext;
import net.emustudio.plugins.compiler.asm.AsmParser.RStatementContext;
import net.emustudio.plugins.compiler.asm.AsmParserBaseVisitor;
import net.emustudio.plugins.compiler.asm.ast.Node;
import net.emustudio.plugins.compiler.asm.ast.pseudo.PseudoLabel;

import java.nio.file.Path;
import java.util.Objects;

public class CreateLineVisitor extends AsmParserBaseVisitor<Node> {
    private final Path sourceFileName;

    public CreateLineVisitor(Path sourceFileName) {
        this.sourceFileName = Objects.requireNonNull(sourceFileName);
    }

    @Override
    public Node visitRLine(RLineContext ctx) {
        Node label = null;
        if (ctx.label != null) {
            label = new PseudoLabel(sourceFileName, ctx.label);
        }
        Node statement = null;
        if (ctx.statement != null) {
            statement = visit(ctx.statement);
        }
        if (label != null) {
            if (statement != null) {
                label.addChild(statement);
            }
            return label;
        }
        return statement;
    }

    @Override
    public Node visitRStatement(RStatementContext ctx) {
        if (ctx.instr != null) {
            return CreateVisitors.instruction(sourceFileName, ctx.instr.i8080, ctx.instr.z80);
        } else if (ctx.data != null) {
            return dataVisitor().visit(ctx.data);
        } else if (ctx.pseudo != null) {
            return pseudoVisitor().visit(ctx.pseudo);
        }
        throw new IllegalStateException("No statement defined!");
    }

    private CreateDataVisitor dataVisitor() {
        return CreateVisitors.data(sourceFileName);
    }

    private CreatePseudoVisitor pseudoVisitor() {
        return CreateVisitors.pseudo(sourceFileName);
    }
}
