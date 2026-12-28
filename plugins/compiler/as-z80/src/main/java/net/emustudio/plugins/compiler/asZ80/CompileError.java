/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80;

import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asZ80.ast.Node;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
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
    public static final int ERROR_SYNTAX = 12;
    public static final int ERROR_INVALID_NUMBER = 13;
    public static final int ERROR_DIVISION_BY_ZERO = 14;
    public static final int ERROR_JUMP_OUT_OF_RANGE = 15;

    public final Path file;
    public final int line;
    public final int column;
    public final String msg;
    public final int errorCode;

    private CompileError(Path file, int line, int column, int errorCode, String msg) {
        this.file = file;
        this.line = line;
        this.column = column;
        this.errorCode = errorCode;
        this.msg = Objects.requireNonNull(msg);
    }

    private CompileError(Node node, int errorCode, String msg) {
        this(node.getFile().orElse(null), node.line, node.column, errorCode, msg);
    }

    /**
     * Returns the position of the error in the source code.
     *
     * @return position; empty if the source file is not known
     */
    public Optional<SourceCodePosition> getPosition() {
        if (file == null || line < 1 || column < 0) {
            return Optional.empty();
        }
        return Optional.of(new SourceCodePosition(file, line, column));
    }

    public static CompileError syntaxError(CompilerMessage message) {
        Optional<SourceCodePosition> position = message.getPosition();
        return new CompileError(
                position.map(SourceCodePosition::getFile).orElse(null),
                position.map(SourceCodePosition::getLine).orElse(0),
                position.map(SourceCodePosition::getColumn).orElse(0),
                ERROR_SYNTAX,
                message.getText()
        );
    }

    public static CompileError invalidNumber(Path file, int line, int column, NumberFormatException e) {
        return new CompileError(file, line, column, ERROR_INVALID_NUMBER, "Invalid number (" + e.getMessage() + ")");
    }


    public static CompileError alreadyDeclared(Node node, String what) {
        return new CompileError(node, ERROR_ALREADY_DECLARED, what + " was already declared");
    }

    public static CompileError infiniteLoopDetected(Node node, String what) {
        return new CompileError(node, ERROR_INFINITE_LOOP_DETECTED, "Infinite " + what + " loop detected");
    }

    public static CompileError couldNotReadFile(Node node, Path filename, IOException e) {
        return new CompileError(
                node, ERROR_CANNOT_READ_FILE, "Could not read file: " + filename + " ("
                + ((e instanceof NoSuchFileException) ? "it does not exist" : e.getMessage()) + ")"
        );
    }

    public static CompileError notDefined(Node node, String what) {
        return new CompileError(node, ERROR_NOT_DEFINED, "Not defined: " + what);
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


    public static CompileError divisionByZero(Node node) {
        return new CompileError(node, ERROR_DIVISION_BY_ZERO, "Division by zero");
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
                "file=" + file +
                ", line=" + line +
                ", column=" + column +
                ", msg='" + msg + '\'' +
                ", errorCode=" + errorCode +
                '}';
    }
}
