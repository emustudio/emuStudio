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
