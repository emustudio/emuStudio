/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.visitors;

import net.emustudio.plugins.compiler.asZ80.AsZ80Parser.RLineContext;
import net.emustudio.plugins.compiler.asZ80.AsZ80ParserBaseVisitor;
import net.emustudio.plugins.compiler.asZ80.ParsingUtils;
import net.emustudio.plugins.compiler.asZ80.ast.Node;
import net.emustudio.plugins.compiler.asZ80.ast.Program;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.PseudoLabel;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;
import java.util.Objects;

import static net.emustudio.plugins.compiler.asZ80.CompileError.invalidNumber;

/**
 * The visitor creates internal AST (= "Program") of the parse tree.
 */
public class CreateProgramVisitor extends AsZ80ParserBaseVisitor<Program> {
    private final Program program;
    private Node previous;
    private int previousLine;

    public CreateProgramVisitor(Program program) {
        this.program = Objects.requireNonNull(program);
    }

    @Override
    public Program visitRLine(RLineContext ctx) {
        Node statement;
        try {
            statement = CreateVisitors.line.visitRLine(ctx);
        } catch (NumberFormatException e) {
            Token start = ctx.getStart();
            Path file = program.getFile().orElse(null);
            program.env().error(invalidNumber(file, start.getLine(), start.getCharPositionInLine(), e));
            return program;
        }
        if (statement != null) {
            program.addChild(statement);
            previous = !statement.getChildren().isEmpty() && statement instanceof PseudoLabel
                    ? statement.getChild(0) : statement;
            previousLine = ctx.getStop() == null ? -1 : ctx.getStop().getLine();
        } else {
            attachCommentToPreviousLine(ctx);
        }
        return program;
    }

    // The grammar can parse a comment at the end of a line as a separate line
    private void attachCommentToPreviousLine(RLineContext ctx) {
        if (previous != null && previous.getComment().isEmpty() && ctx.comment() != null
                && ctx.comment().getStart().getLine() == previousLine) {
            ParsingUtils.parseComment(ctx.comment()).ifPresent(previous::setComment);
        }
        previous = null;
    }
}
