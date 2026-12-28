/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.visitors;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8086.As8086BaseVisitor;
import net.emustudio.plugins.compiler.as8086.ast.Expression;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.RuleNode;
import org.antlr.v4.runtime.tree.TerminalNode;

import java.nio.file.Path;
import java.util.Locale;

import static net.emustudio.plugins.compiler.as8086.As8086Parser.*;

/**
 * Builds an expression AST from the ANTLR parse tree. Operators retain their source positions for
 * diagnostics. The grammar determines precedence, and this pass builds left-associative trees
 * within each binary precedence level.
 */
final class CreateExprVisitor extends As8086BaseVisitor<Expression> {
    static SourceCodePosition position(Token token) {
        Path file = Path.of(token.getInputStream().getSourceName());
        return new SourceCodePosition(file, token.getLine(), token.getCharPositionInLine());
    }

    static String unquote(String text) {
        String quote = text.substring(0, 1);
        return text.substring(1, text.length() - 1).replace(quote + quote, quote);
    }

    static String upper(String text) {
        return text.toUpperCase(Locale.ROOT);
    }

    private static long number(String text) {
        int end = text.length() - 1;
        switch (text.charAt(end)) {
            case 'H':
                return Long.parseLong(text.substring(0, end), 16);
            case 'B':
                return Long.parseLong(text.substring(0, end), 2);
            case 'O':
            case 'Q':
                return Long.parseLong(text.substring(0, end), 8);
            case 'D':
                return Long.parseLong(text.substring(0, end));
            default:
                return Long.parseLong(text);
        }
    }

    /**
     * Folds a grammar rule containing operands and binary operators at one precedence level.
     * A rule with a single child returns that child's expression directly.
     *
     * @param node expression rule
     * @return the expression for the whole rule
     */
    @Override
    public Expression visitChildren(RuleNode node) {
        Expression result = visit(node.getChild(0));
        for (int i = 1; i < node.getChildCount(); i += 2) {
            Token operator = ((TerminalNode) node.getChild(i)).getSymbol();
            result = new Expression.Binary(position(operator), upper(operator.getText()), result,
                    visit(node.getChild(i + 1)));
        }
        return result;
    }

    /**
     * Builds a bitwise complement node. In MASM mode, {@code NOT} binds after arithmetic
     * and before the binary bitwise operators.
     *
     * @param context parsed bitwise complement level
     * @return the complement expression, or the underlying arithmetic expression
     */
    @Override
    public Expression visitBitNot(BitNotContext context) {
        if (context.NOT() == null) {
            return visit(context.sum());
        }
        return new Expression.Unary(position(context.start), "NOT", visit(context.bitNot()));
    }

    /**
     * Wraps the nested expression in a unary operator, or unwraps the underlying atom.
     *
     * @param context parsed unary expression
     * @return expression with its operator at the root, if present
     */
    @Override
    public Expression visitUnary(UnaryContext context) {
        if (context.atom() != null) {
            return visit(context.atom());
        }
        return new Expression.Unary(position(context.start), upper(context.start.getText()), visit(context.unary()));
    }

    /**
     * Converts a literal, symbol, or location counter into a leaf. Parentheses are represented
     * by the resulting tree shape.
     *
     * @param context parsed atom
     * @return expression for the atom
     * @throws CompileException if a numeric literal exceeds the supported range
     */
    @Override
    public Expression visitAtom(AtomContext context) {
        SourceCodePosition position = position(context.start);
        if (context.expression() != null) {
            return visit(context.expression());
        }
        if (context.ID() != null) {
            return new Expression.Symbol(position, context.getText());
        }
        if (context.DOLLAR() != null) {
            return new Expression.Location(position);
        }
        String text = context.getText();
        if (context.STRING() != null) {
            return new Expression.Text(position, unquote(text));
        }
        try {
            return new Expression.NumberLiteral(position, number(upper(text)));
        } catch (NumberFormatException e) {
            throw new CompileException("Number out of range: " + text, position, e);
        }
    }
}
