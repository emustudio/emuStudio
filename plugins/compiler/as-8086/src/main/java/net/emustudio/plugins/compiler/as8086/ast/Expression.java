/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.ast;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;

import java.util.function.ToIntFunction;

/**
 * An unevaluated expression from an instruction operand or directive. Its concrete node type
 * selects an evaluation rule, and its source position anchors any diagnostic.
 */
public abstract class Expression {
    /**
     * Position of the literal, symbol, or operator that created this expression.
     */
    public final SourceCodePosition position;

    /**
     * Creates an expression node.
     *
     * @param position source position associated with this expression
     */
    protected Expression(SourceCodePosition position) {
        this.position = position;
    }

    /**
     * Dispatches to the evaluator for this expression type.
     *
     * @param visitor expression evaluation pass
     * @param address value of the location counter, or {@code null} if layout has not reached it
     * @return the expression's numeric value
     */
    public abstract long accept(Visitor visitor, Integer address);

    /**
     * Indicates whether evaluation depends only on literals. The encoder can shorten a
     * literal displacement without making instruction widths depend on label addresses.
     *
     * @return whether the expression has no symbol or location-counter reference
     */
    public boolean isLiteral() {
        return true;
    }

    /**
     * Finds an implicit memory width from a data name in this expression. Unary operators
     * such as {@code OFFSET} treat their operand as a numeric value and suppress that type.
     *
     * @param symbolWidth lookup of declared data widths by symbol name
     * @return width in bytes, or zero when no data type is inferred
     */
    public int memoryWidth(ToIntFunction<String> symbolWidth) {
        return 0;
    }

    /**
     * Creates a diagnostic at this expression.
     *
     * @param message explanation to show to the source author
     * @return the exception to report to the compiler
     */
    public CompileException error(String message) {
        return new CompileException(position, message);
    }

    /**
     * Evaluation rules selected by the concrete expression node.
     */
    public interface Visitor {
        /**
         * Reads a parsed number.
         *
         * @param expression numeric literal
         * @param address    current location counter, unused for this node
         * @return literal value
         */
        long visit(NumberLiteral expression, Integer address);

        /**
         * Packs a quoted character constant into a number, with the first character in
         * the highest occupied byte.
         *
         * @param expression decoded quoted text
         * @param address    current location counter, unused for this node
         * @return packed value for use in a numeric expression
         */
        long visit(Text expression, Integer address);

        /**
         * Resolves a symbol to a label address or an {@code EQU} value.
         *
         * @param expression symbol reference
         * @param address    location where the reference occurs
         * @return the declared symbol's value
         */
        long visit(Symbol expression, Integer address);

        /**
         * Reads the current assembly location for a {@code $} expression.
         *
         * @param expression location-counter reference
         * @param address    current location counter, or {@code null} if not yet resolved
         * @return the current location
         */
        long visit(Location expression, Integer address);

        /**
         * Evaluates the operand and applies a unary operator.
         *
         * @param expression operator and its operand
         * @param address    current location counter for operand evaluation
         * @return result of the operator
         */
        long visit(Unary expression, Integer address);

        /**
         * Evaluates both operands and combines their values in source order.
         *
         * @param expression operator and its two operands
         * @param address    current location counter for operand evaluation
         * @return result of the operator
         */
        long visit(Binary expression, Integer address);
    }

    /**
     * A number already converted from its source radix.
     */
    public static final class NumberLiteral extends Expression {
        /**
         * Parsed numeric value.
         */
        public final long value;

        /**
         * Creates a numeric literal.
         *
         * @param position start of the literal
         * @param value    value after radix conversion
         */
        public NumberLiteral(SourceCodePosition position, long value) {
            super(position);
            this.value = value;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public long accept(Visitor visitor, Integer address) {
            return visitor.visit(this, address);
        }
    }

    /**
     * A quoted literal with delimiters removed and doubled quotes decoded. {@code DB} emits
     * its individual characters, while numeric contexts treat it as a packed constant.
     */
    public static final class Text extends Expression {
        /**
         * Decoded text in source character order.
         */
        public final String value;

        /**
         * Creates a text literal.
         *
         * @param position position of the opening quote
         * @param value    decoded literal text
         */
        public Text(SourceCodePosition position, String value) {
            super(position);
            this.value = value;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public long accept(Visitor visitor, Integer address) {
            return visitor.visit(this, address);
        }
    }

    /**
     * A reference to a label, named data, or constant in the declaration table.
     */
    public static final class Symbol extends Expression {
        /**
         * Source spelling of the referenced name.
         */
        public final String name;

        /**
         * Creates a symbolic reference.
         *
         * @param position position of the name
         * @param name     referenced name as written
         */
        public Symbol(SourceCodePosition position, String name) {
            super(position);
            this.name = name;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public long accept(Visitor visitor, Integer address) {
            return visitor.visit(this, address);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public boolean isLiteral() {
            return false;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public int memoryWidth(ToIntFunction<String> symbolWidth) {
            return symbolWidth.applyAsInt(name);
        }
    }

    /**
     * The {@code $} expression, evaluated in the current statement's address context.
     */
    public static final class Location extends Expression {
        /**
         * Creates a reference to the location counter.
         *
         * @param position position of the {@code $} token
         */
        public Location(SourceCodePosition position) {
            super(position);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public long accept(Visitor visitor, Integer address) {
            return visitor.visit(this, address);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public boolean isLiteral() {
            return false;
        }
    }

    /**
     * A prefix expression, such as a sign, {@code NOT}, or {@code OFFSET}.
     */
    public static final class Unary extends Expression {
        /**
         * Normalized operator from the grammar.
         */
        public final String operator;
        /**
         * Expression to which the operator applies.
         */
        public final Expression operand;

        /**
         * Creates a unary expression.
         *
         * @param position position of the operator
         * @param operator normalized operator
         * @param operand  operand expression
         */
        public Unary(SourceCodePosition position, String operator, Expression operand) {
            super(position);
            this.operator = operator;
            this.operand = operand;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public long accept(Visitor visitor, Integer address) {
            return visitor.visit(this, address);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public boolean isLiteral() {
            return operand.isLiteral();
        }
    }

    /**
     * An infix operator and its operands. The tree shape preserves grouping and precedence.
     */
    public static final class Binary extends Expression {
        /**
         * Normalized operator from the grammar.
         */
        public final String operator;
        /**
         * Expression to the left of the operator.
         */
        public final Expression left;
        /**
         * Expression to the right of the operator.
         */
        public final Expression right;

        /**
         * Creates a binary expression.
         *
         * @param position position of the operator
         * @param operator normalized operator
         * @param left     left operand
         * @param right    right operand
         */
        public Binary(SourceCodePosition position, String operator, Expression left, Expression right) {
            super(position);
            this.operator = operator;
            this.left = left;
            this.right = right;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public long accept(Visitor visitor, Integer address) {
            return visitor.visit(this, address);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public boolean isLiteral() {
            return left.isLiteral() && right.isLiteral();
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public int memoryWidth(ToIntFunction<String> symbolWidth) {
            int width = left.memoryWidth(symbolWidth);
            return width == 0 ? right.memoryWidth(symbolWidth) : width;
        }
    }
}
