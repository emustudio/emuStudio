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

import net.emustudio.emulib.application.debugging.Expression;
import net.emustudio.emulib.application.debugging.ExpressionException;
import net.jcip.annotations.Immutable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Expression ready to be evaluated, or the error which stopped its compilation. Any thread can evaluate it.
 */
@Immutable
public final class CompiledExpression implements Expression {
    private static final Logger LOGGER = LoggerFactory.getLogger(CompiledExpression.class);
    private static final Set<String> LIVE_NAMES = Set.of(Builtin.STATE.name, Builtin.FREQ.name);

    private final String source;
    private final Node root;
    private final Machine machine;
    private final ExpressionException error;
    private final boolean live;

    private CompiledExpression(String source, Node root, Machine machine, ExpressionException error) {
        this.source = Objects.requireNonNull(source);
        this.root = root;
        this.machine = machine;
        this.error = error;
        if (root == null) {
            this.live = true;
        } else {
            Set<String> names = new HashSet<>();
            root.collectNames(names);
            this.live = LIVE_NAMES.containsAll(names);
        }
    }

    static CompiledExpression valid(String source, Node root, Machine machine) {
        return new CompiledExpression(source, Objects.requireNonNull(root), Objects.requireNonNull(machine), null);
    }

    static CompiledExpression invalid(String source, ExpressionException error) {
        return new CompiledExpression(source, null, null, Objects.requireNonNull(error));
    }

    public String getSource() {
        return source;
    }

    /**
     * @return the reason why the expression could not be compiled
     */
    public Optional<ExpressionException> getError() {
        return Optional.ofNullable(error);
    }

    /**
     * @return true if the value can be shown while the CPU is running: the expression uses no symbols except
     * {@code state} and {@code freq}
     */
    public boolean isLive() {
        return live;
    }

    @Override
    public String evaluate() {
        return evaluateCurrent().getText();
    }

    /**
     * @return value with {@code addr} equal to {@code pc}
     */
    public Evaluation evaluateCurrent() {
        return evaluate(() -> machine.pc());
    }

    /**
     * @param address value of {@code addr}, e.g. the address of a row in the debugger
     */
    public Evaluation evaluateAt(int address) {
        return evaluate(() -> Integer.toUnsignedLong(address));
    }

    private Evaluation evaluate(Node.Scope scope) {
        if (error != null) {
            return Evaluation.error(error.getMessage() + " (column " + (error.getPosition() + 1) + ")");
        }
        try {
            return Evaluation.value(root.show(scope));
        } catch (EvaluationException e) {
            return Evaluation.error(e.getMessage());
        } catch (RuntimeException e) {
            LOGGER.debug("Could not evaluate expression '{}'", source, e);
            return Evaluation.error(Optional.ofNullable(e.getMessage()).orElse(e.getClass().getSimpleName()));
        }
    }

    @Override
    public String toString() {
        return source;
    }
}
