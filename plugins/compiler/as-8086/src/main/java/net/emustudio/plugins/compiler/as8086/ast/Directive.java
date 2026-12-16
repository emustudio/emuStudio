/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.ast;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8086.visitors.NodeVisitor;

import java.util.List;

/**
 * Source directives that change layout, emit data, or specify an entry point.
 */
public final class Directive {
    private Directive() {
    }

    /**
     * An {@code ORG} directive. Its expression must resolve during layout because subsequent
     * statements and declarations use the new location.
     */
    public static final class Origin extends Node {
        /**
         * Expression for the next byte's 16-bit address.
         */
        public final Expression address;

        /**
         * Creates an origin directive.
         *
         * @param position position of the {@code ORG} token
         * @param address  new location counter expression
         */
        public Origin(SourceCodePosition position, Expression address) {
            super(position);
            this.address = address;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void accept(NodeVisitor visitor) {
            visitor.visit(this);
        }
    }

    /**
     * An {@code END} directive that optionally identifies the first instruction to execute.
     */
    public static final class End extends Node {
        /**
         * Entry point expression, or {@code null} to use the lowest emitted address.
         */
        public final Expression entry;

        /**
         * Creates an end directive.
         *
         * @param position position of the {@code END} token
         * @param entry    optional entry point expression
         */
        public End(SourceCodePosition position, Expression entry) {
            super(position);
            this.entry = entry;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void accept(NodeVisitor visitor) {
            visitor.visit(this);
        }
    }

    /**
     * A {@code .CODE} or {@code .DATA} marker that selects the padding byte.
     */
    public static final class Section extends Node {
        public final boolean code;

        public Section(SourceCodePosition position, boolean code) {
            super(position);
            this.code = code;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void accept(NodeVisitor visitor) {
            visitor.visit(this);
        }
    }

    /**
     * An {@code EVEN} directive that aligns the flat location counter to the next even address.
     */
    public static final class Even extends Node {
        public Even(SourceCodePosition position) {
            super(position);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void accept(NodeVisitor visitor) {
            visitor.visit(this);
        }
    }

    /**
     * An {@code .ERRNZ} directive that requires its expression to evaluate to zero.
     */
    public static final class AssertZero extends Node {
        public final Expression expression;

        public AssertZero(SourceCodePosition position, Expression expression) {
            super(position);
            this.expression = expression;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void accept(NodeVisitor visitor) {
            visitor.visit(this);
        }
    }

    /**
     * A {@code DB}, {@code DW}, or {@code DD} directive. Each initializer uses the directive's
     * element width. Byte strings expand into individual bytes in source order.
     */
    public static final class Data extends Node {
        /**
         * Width of one element, in bytes.
         */
        public final int width;
        /**
         * Initializers in source order, including any nested repetitions.
         */
        public final List<Initializer> initializers;

        /**
         * Creates a data directive.
         *
         * @param position     source position of the statement
         * @param width        element width in bytes
         * @param initializers elements or repetitions to emit
         */
        public Data(SourceCodePosition position, int width, List<Initializer> initializers) {
            super(position);
            this.width = width;
            this.initializers = initializers;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void accept(NodeVisitor visitor) {
            visitor.visit(this);
        }
    }

    /**
     * One data value, an uninitialized element, or a nested {@code DUP} initializer.
     */
    public static final class Initializer {
        /**
         * Data expression or repeat count. {@code null} represents {@code ?}.
         */
        public final Expression value;
        /**
         * Nested initializers for {@code DUP}, or an empty list for a single element.
         */
        public final List<Initializer> repeated;

        /**
         * Creates an initializer. The enclosing directive supplies the element width.
         *
         * @param value    value expression, repeat count, or {@code null} for {@code ?}
         * @param repeated list of elements to repeat, empty for an ordinary value
         */
        public Initializer(Expression value, List<Initializer> repeated) {
            this.value = value;
            this.repeated = repeated;
        }
    }
}
