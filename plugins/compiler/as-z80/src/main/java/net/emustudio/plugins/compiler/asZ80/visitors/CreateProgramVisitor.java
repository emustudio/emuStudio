/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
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
