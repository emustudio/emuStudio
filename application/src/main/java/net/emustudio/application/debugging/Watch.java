/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging;

import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;

/**
 * An expression which the user watches in the debugger, with its value. The value is compared with the value at the
 * previous stop of the emulation, so the debugger can show what has changed.
 */
@ThreadSafe
public final class Watch {
    private final CompiledExpression expression;
    @GuardedBy("this")
    private Evaluation value = Evaluation.BLANK;
    @GuardedBy("this")
    private Evaluation atLastStop;
    @GuardedBy("this")
    private Evaluation atPreviousStop;

    public Watch(CompiledExpression expression) {
        this.expression = Objects.requireNonNull(expression);
    }

    public CompiledExpression getExpression() {
        return expression;
    }

    /**
     * @return value from the last evaluation; blank before the first one
     */
    public synchronized Evaluation getValue() {
        return value;
    }

    /**
     * Evaluates the expression again.
     */
    public synchronized void evaluate() {
        value = expression.evaluateCurrent();
    }

    /**
     * Evaluates the expression after the emulation stopped, and remembers the value for the comparison.
     */
    public synchronized void stop() {
        evaluate();
        atPreviousStop = atLastStop;
        atLastStop = value;
    }

    /**
     * @return true if the value differs from the value at the previous stop
     */
    public synchronized boolean isChanged() {
        return atPreviousStop != null && !value.getText().equals(atPreviousStop.getText());
    }
}
