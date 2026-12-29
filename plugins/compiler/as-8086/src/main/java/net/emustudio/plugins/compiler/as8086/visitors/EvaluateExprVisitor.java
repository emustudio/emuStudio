/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.visitors;

import net.emustudio.plugins.compiler.as8086.ast.Expression;

/**
 * Evaluates expression nodes against the declaration table. Labels require a resolved address.
 * Constants evaluate recursively in their own declaration's location context, so a reference to
 * an {@code EQU} containing {@code $} uses the location of that definition.
 */
public final class EvaluateExprVisitor implements Expression.Visitor {
    private final CheckDeclarationsVisitor declarations;

    /**
     * Creates an evaluator backed by the declarations for this assembly.
     *
     * @param declarations symbol table populated by a completed declaration pass
     */
    public EvaluateExprVisitor(CheckDeclarationsVisitor declarations) {
        this.declarations = declarations;
    }

    int dataWidth(String name) {
        CheckDeclarationsVisitor.Symbol symbol = declarations.find(name);
        return symbol == null ? 0 : symbol.declaration.width;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public long visit(Expression.NumberLiteral expression, Integer address) {
        return expression.value;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public long visit(Expression.Text expression, Integer address) {
        int[] characters = expression.value.codePoints().toArray();
        if (characters.length == 0 || characters.length > 4) {
            throw expression.error("Expected a character constant of one to four bytes");
        }
        long value = 0;
        for (int character : characters) {
            if (character > 0xff) {
                throw expression.error("Character does not fit in a byte");
            }
            value = (value << 8) | character;
        }
        return value;
    }

    /**
     * {@inheritDoc}
     * Successful constant evaluations are cached. A second visit while the same constant is
     * being evaluated reports a circular definition.
     */
    @Override
    public long visit(Expression.Symbol expression, Integer address) {
        CheckDeclarationsVisitor.Symbol symbol = declarations.find(expression.name);
        if (symbol == null) {
            throw expression.error("Undefined symbol " + expression.name);
        }
        if (symbol.declaration.constant == null) {
            if (symbol.address == null) {
                throw expression.error("Layout requires an earlier definition of " + expression.name);
            }
            return symbol.address;
        }
        if (symbol.value != null) {
            return symbol.value;
        }
        if (symbol.evaluating) {
            throw expression.error("Circular EQU definition for " + expression.name);
        }
        symbol.evaluating = true;
        try {
            symbol.value = symbol.declaration.constant.accept(this, symbol.address);
            return symbol.value;
        } finally {
            symbol.evaluating = false;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public long visit(Expression.Location expression, Integer address) {
        if (address == null) {
            throw expression.error("Location counter is unavailable before this definition");
        }
        return address;
    }

    /**
     * {@inheritDoc}
     * {@code OFFSET} evaluates the address expression as a number. The operand AST also uses
     * the unary node to suppress the implicit memory type of a data name.
     */
    @Override
    public long visit(Expression.Unary expression, Integer address) {
        long argument = expression.operand.accept(this, address);
        switch (expression.operator) {
            case "-":
                try {
                    return Math.negateExact(argument);
                } catch (ArithmeticException e) {
                    throw expression.error(e.getMessage());
                }
            case "NOT":
                return ~argument;
            case "HIGH":
                return (argument >> 8) & 0xff;
            case "LOW":
                return argument & 0xff;
            case "+":
            case "OFFSET":
                return argument;
            default:
                throw new IllegalStateException("Unknown expression operator " + expression.operator);
        }
    }

    /**
     * {@inheritDoc}
     * Arithmetic failures are reported at the operator's position. Shift counts are checked
     * before Java can mask them.
     */
    @Override
    public long visit(Expression.Binary expression, Integer address) {
        long left = expression.left.accept(this, address);
        long right = expression.right.accept(this, address);
        try {
            switch (expression.operator) {
                case "+":
                    return Math.addExact(left, right);
                case "-":
                    return Math.subtractExact(left, right);
                case "*":
                    return Math.multiplyExact(left, right);
                case "/":
                    return left / right;
                case "MOD":
                    return left % right;
                case "SHL":
                case "SHR":
                    if (right < 0 || right > 63) {
                        throw expression.error("Shift count out of range");
                    }
                    return expression.operator.equals("SHL") ? left << right : left >>> right;
                case "AND":
                    return left & right;
                case "OR":
                    return left | right;
                case "XOR":
                    return left ^ right;
                default:
                    throw new IllegalStateException("Unknown expression operator " + expression.operator);
            }
        } catch (ArithmeticException e) {
            throw expression.error(e.getMessage());
        }
    }
}
