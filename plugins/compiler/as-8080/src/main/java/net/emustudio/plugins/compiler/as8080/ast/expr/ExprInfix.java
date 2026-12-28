/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast.expr;

import net.emustudio.plugins.compiler.as8080.CompileError;
import net.emustudio.plugins.compiler.as8080.ast.Evaluated;
import net.emustudio.plugins.compiler.as8080.ast.NameSpace;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.visitors.NodeVisitor;
import org.antlr.v4.runtime.Token;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;

import static net.emustudio.plugins.compiler.as8080.As8080Parser.*;

public class ExprInfix extends Node {
    private final static Set<Integer> DIVISIONS = Set.of(OP_DIVIDE, OP_MOD, OP_MOD_2);
    private final static Map<Integer, BiFunction<Integer, Integer, Integer>> infixOps = new HashMap<>();

    static {
        infixOps.put(OP_ADD, Integer::sum);
        infixOps.put(OP_SUBTRACT, (x, y) -> x - y);
        infixOps.put(OP_DIVIDE, (x, y) -> x / y);
        infixOps.put(OP_MULTIPLY, (x, y) -> x * y);
        infixOps.put(OP_MOD, (x, y) -> x % y);
        infixOps.put(OP_MOD_2, (x, y) -> x % y);
        infixOps.put(OP_AND, (x, y) -> x & y);
        infixOps.put(OP_AND_2, (x, y) -> x & y);
        infixOps.put(OP_OR, (x, y) -> x | y);
        infixOps.put(OP_OR_2, (x, y) -> x | y);
        infixOps.put(OP_XOR, (x, y) -> x ^ y);
        infixOps.put(OP_XOR_2, (x, y) -> x ^ y);
        infixOps.put(OP_SHL, (x, y) -> x << y);
        infixOps.put(OP_SHL_2, (x, y) -> x << y);
        infixOps.put(OP_SHR, (x, y) -> x >>> y);
        infixOps.put(OP_SHR_2, (x, y) -> x >>> y);
        infixOps.put(OP_EQUAL, (x, y) -> ((x.equals(y)) ? 1 : 0));
        infixOps.put(OP_LT, (x, y) -> (x < y) ? 1 : 0);
        infixOps.put(OP_LTE, (x, y) -> (x <= y) ? 1 : 0);
        infixOps.put(OP_GT, (x, y) -> (x > y) ? 1 : 0);
        infixOps.put(OP_GTE, (x, y) -> (x >= y) ? 1 : 0);
    }

    public final int operationCode;
    private final BiFunction<Integer, Integer, Integer> operation;
    private boolean divisionByZeroReported;

    public ExprInfix(int line, int column, int op) {
        super(line, column);
        this.operationCode = op;
        this.operation = Objects.requireNonNull(infixOps.get(op), "Unknown infix operation");
        // children are: left, right
    }

    public ExprInfix(Token op) {
        this(op.getLine(), op.getCharPositionInLine(), op.getType());
    }

    @Override
    public void accept(NodeVisitor visitor) {
        visitor.visit(this);
    }

    @Override
    public Optional<Evaluated> eval(Optional<Integer> currentAddress, NameSpace env) {
        Node leftChild = getChild(0);
        Node rightChild = getChild(1);

        Optional<Evaluated> left = leftChild.eval(currentAddress, env);
        Optional<Evaluated> right = rightChild.eval(currentAddress, env);

        if (left.isPresent() && right.isPresent()) {
            int l = left.get().value;
            int r = right.get().value;
            if (r == 0 && DIVISIONS.contains(operationCode)) {
                if (!divisionByZeroReported) { // the parent can evaluate this node more times
                    divisionByZeroReported = true;
                    env.error(CompileError.divisionByZero(this));
                }
                return Optional.of(new Evaluated(line, column, 0));
            }
            return Optional.of(new Evaluated(line, column, operation.apply(l, r)));
        }

        return Optional.empty();
    }

    @Override
    protected String toStringShallow() {
        return "ExprInfix(" + operationCode + ")";
    }

    @Override
    protected Node mkCopy() {
        return new ExprInfix(line, column, operationCode);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        if (!super.equals(o)) return false;
        ExprInfix exprInfix = (ExprInfix) o;
        return operationCode == exprInfix.operationCode;
    }
}
