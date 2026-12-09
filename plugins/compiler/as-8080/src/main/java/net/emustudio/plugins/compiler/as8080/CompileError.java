/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Node;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

public class CompileError {
    public static final int ERROR_ALREADY_DECLARED = 1;
    public static final int ERROR_INFINITE_LOOP_DETECTED = 2;
    public static final int ERROR_CANNOT_READ_FILE = 3;
    public static final int ERROR_NOT_DEFINED = 4;
    public static final int ERROR_AMBIGUOUS_EXPRESSION = 5;
    public static final int ERROR_IF_EXPRESSION_REFERENCES_OWN_BLOCK = 6;
    public static final int ERROR_DECLARATION_REFERENCES_ITSELF = 7;
    public static final int ERROR_MACRO_ARGUMENTS_DO_NOT_MATCH = 8;
    public static final int ERROR_EXPRESSION_IS_BIGGER_THAN_EXPECTED = 9;
    public static final int ERROR_VALUE_MUST_BE_POSITIVE = 10;
    public static final int ERROR_VALUE_OUT_OF_BOUNDS = 11;
    public static final int ERROR_UNMATCHED_ENT = 12;

    public static final int ERROR_INVALID_DIRECTIVE = 12;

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


    public static CompileError alreadyDeclared(Node node, String what) {
        return new CompileError(node, ERROR_ALREADY_DECLARED, what + " was already declared");
    }

    public static CompileError infiniteLoopDetected(Node node, String what) {
        return new CompileError(node, ERROR_INFINITE_LOOP_DETECTED, "Infinite " + what + " loop detected");
    }

    public static CompileError couldNotReadFile(Node node, String filename, IOException e) {
        return new CompileError(
                node, ERROR_CANNOT_READ_FILE, "Could not read file: " + filename + " (" + e.getMessage() + ")"
        );
    }

    public static CompileError notDefined(Node node, String what) {
        return new CompileError(node, ERROR_NOT_DEFINED, "Not defined: " + what);
    }

    public static CompileError directiveError(Node node, String message) {
        return new CompileError(node, ERROR_INVALID_DIRECTIVE, message);
    }

    public static CompileError ambiguousExpression(Node node) {
        return new CompileError(node, ERROR_AMBIGUOUS_EXPRESSION, "Ambiguous expression");
    }

    public static CompileError ifExpressionReferencesOwnBlock(Node node) {
        return new CompileError(
                node, ERROR_IF_EXPRESSION_REFERENCES_OWN_BLOCK, "If expression references declaration in its own block"
        );
    }

    public static CompileError declarationReferencesItself(Node node) {
        return new CompileError(node, ERROR_DECLARATION_REFERENCES_ITSELF, "Declaration references itself");
    }

    public static CompileError macroArgumentsDoNotMatch(Node node) {
        return new CompileError(
                node, ERROR_MACRO_ARGUMENTS_DO_NOT_MATCH, "Macro call arguments do not match with defined parameters"
        );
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


    @Override
    public String toString() {
        return "CompileError{" +
                position +
                ", msg='" + msg + '\'' +
                ", errorCode=" + errorCode +
                '}';
    }
}
