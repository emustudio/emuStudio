/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.visitors;

import net.emustudio.plugins.compiler.asZ80.AsZ80Parser.RLineContext;
import net.emustudio.plugins.compiler.asZ80.AsZ80Parser.RStatementContext;
import net.emustudio.plugins.compiler.asZ80.AsZ80ParserBaseVisitor;
import net.emustudio.plugins.compiler.asZ80.ParsingUtils;
import net.emustudio.plugins.compiler.asZ80.ast.Node;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.PseudoLabel;

import java.util.Optional;

public class CreateLineVisitor extends AsZ80ParserBaseVisitor<Node> {

    @Override
    public Node visitRLine(RLineContext ctx) {
        Node label = null;
        if (ctx.label != null) {
            label = new PseudoLabel(ctx.label);
        }
        Node statement = null;
        if (ctx.statement != null) {
            statement = visit(ctx.statement);
        }
        Optional<String> comment = ParsingUtils.parseComment(ctx.comment());
        if (comment.isPresent()) {
            if (statement != null) {
                statement.setComment(comment.get());
            } else if (label != null) {
                label.setComment(comment.get());
            }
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
            return CreateVisitors.instr.visit(ctx.instr);
        } else if (ctx.data != null) {
            return CreateVisitors.data.visit(ctx.data);
        } else if (ctx.pseudo != null) {
            return CreateVisitors.pseudo.visit(ctx.pseudo);
        }
        throw new IllegalStateException("No statement defined!");
    }
}
