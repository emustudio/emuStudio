/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asZ80.ast.Node;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

public class CompileError {
    public static final int ERROR_AMBIGUOUS_EXPRESSION = 1;
    public static final int ERROR_EXPRESSION_IS_BIGGER_THAN_EXPECTED = 2;
    public static final int ERROR_VALUE_MUST_BE_POSITIVE = 3;
    public static final int ERROR_VALUE_OUT_OF_BOUNDS = 4;
    public static final int ERROR_UNMATCHED_ENT = 5;
    public static final int ERROR_INVALID_DIRECTIVE = 6;
    public static final int ERROR_JUMP_OUT_OF_RANGE = 7;

    public final String msg;
    public final int errorCode;
    public final SourceCodePosition position;

    private CompileError(SourceCodePosition position, int errorCode, String msg) {
        this.position = Objects.requireNonNull(position);
        this.errorCode = errorCode;
        this.msg = Objects.requireNonNull(msg);
    }

    private CompileError(Node node, int errorCode, String msg) {
        this(node.position, errorCode, msg);
    }

    public static CompileError directiveError(Node node, String message) {
        return new CompileError(node, ERROR_INVALID_DIRECTIVE, message);
    }

    public static CompileError ambiguousExpression(Node node) {
        return new CompileError(node, ERROR_AMBIGUOUS_EXPRESSION, "Ambiguous expression");
    }

    public static CompileError expressionIsBiggerThanExpected(Node node, int expectedBytes, int wasBytes) {
        return new CompileError(
                node,
                ERROR_EXPRESSION_IS_BIGGER_THAN_EXPECTED,
                "Expression (" + wasBytes + " bytes) is bigger than expected (" + expectedBytes + " byte(s))"
        );
    }

    public static CompileError valueMustBePositive(Node node) {
        return new CompileError(node, ERROR_VALUE_MUST_BE_POSITIVE, "Value must be positive");
    }

    public static CompileError unmatchedEnt(Node node) {
        return new CompileError(node, ERROR_UNMATCHED_ENT, "ENT without an active DISP");
    }

    public static CompileError addressSpaceExceeded(Node node, String addressType) {
        return new CompileError(node, ERROR_VALUE_OUT_OF_BOUNDS,
                "Statement exceeds 16-bit " + addressType + " address space (0xFFFF)");
    }

    public static CompileError valueOutOfBounds(Node node, int min, int max) {
        return new CompileError(
                node, ERROR_VALUE_OUT_OF_BOUNDS, "Value is out of bounds (min=" + min + ", max=" + max + ")"
        );
    }

    public static CompileError valueOutOfBounds(Node node, Set<Integer> allowedValues) {
        List<String> hexaValues = allowedValues
                .stream()
                .sorted()
                .map(Integer::toHexString)
                .map(x -> "0x" + x)
                .collect(Collectors.toList());

        return new CompileError(
                node, ERROR_VALUE_OUT_OF_BOUNDS, "Value is out of bounds (allowed values=" + hexaValues + ")"
        );
    }

    public static CompileError jumpOutOfRange(Node node, int distance) {
        return new CompileError(
                node, ERROR_JUMP_OUT_OF_RANGE,
                "Relative jump is out of range (distance=" + distance + ", min=" + Byte.MIN_VALUE + ", max=" + Byte.MAX_VALUE + ")"
        );
    }

    @Override
    public String toString() {
        return "CompileError{" +
                position +
                ", msg='" + msg + '\'' +
                ", errorCode=" + errorCode +
                '}';
    }
}
