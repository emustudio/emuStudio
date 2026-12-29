/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging;

import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.jcip.annotations.Immutable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Compiled part of an expression. It is a number or a text, and it never changes. Evaluation throws
 * {@link EvaluationException} if the value cannot be computed.
 */
@Immutable
abstract class Node {
    final int position;

    Node(int position) {
        this.position = position;
    }

    abstract boolean isText();

    /**
     * @return true if the node is a text which cannot be read as a number. A text of a plugin can, because e.g. registers
     * of the RAM machine hold both numbers and texts.
     */
    boolean isOnlyText() {
        return isText();
    }

    /**
     * @return true if the node is a number which can be negative
     */
    boolean isSigned() {
        return false;
    }

    /**
     * @return number of bits of the widest number symbol used by the node; 0 if it uses none
     */
    int width() {
        return 0;
    }

    long number(Scope scope) {
        throw new IllegalStateException("Not a number");
    }

    String text(Scope scope) {
        throw new IllegalStateException("Not a text");
    }

    /**
     * @return a text as it is, a signed number in decimal digits, another number in hexadecimal digits
     */
    final String show(Scope scope) {
        return isText() ? text(scope) : showNumber(number(scope));
    }

    final String showNumber(long value) {
        if (isSigned()) {
            return Long.toString(value);
        }
        return Numbers.formatHex(value, (width() > 0) ? width() : minimalBits(value));
    }

    abstract void collectNames(Set<String> names);

    /**
     * @return format of the value; empty if it is a text which cannot be formatted
     */
    Optional<Format> format() {
        return isOnlyText() ? Optional.empty() : Optional.of(Format.DEFAULT);
    }

    /**
     * @return whole bytes which the value needs, at least one
     */
    static int minimalBits(long value) {
        int needed = 64 - Long.numberOfLeadingZeros(value);
        return Math.max(8, (needed + 7) & ~7);
    }

    /**
     * Where an expression is evaluated.
     */
    interface Scope {

        /**
         * @return value of the built-in symbol addr
         */
        long addr();
    }

    static final class NumberLiteral extends Node {
        final long value;

        NumberLiteral(int position, long value) {
            super(position);
            this.value = value;
        }

        @Override
        boolean isText() {
            return false;
        }

        @Override
        long number(Scope scope) {
            return value;
        }

        @Override
        void collectNames(Set<String> names) {
        }
    }

    static final class TextLiteral extends Node {
        private final String value;

        TextLiteral(int position, String value) {
            super(position);
            this.value = value;
        }

        @Override
        boolean isText() {
            return true;
        }

        @Override
        String text(Scope scope) {
            return value;
        }

        @Override
        void collectNames(Set<String> names) {
        }
    }

    /**
     * Text of a plugin where a number is needed.
     */
    static final class TextAsNumber extends Node {
        private final Node text;

        TextAsNumber(Node text) {
            super(text.position);
            this.text = text;
        }

        @Override
        boolean isText() {
            return false;
        }

        @Override
        boolean isSigned() {
            return true;
        }

        @Override
        long number(Scope scope) {
            String value = text.text(scope);
            try {
                return parse(value);
            } catch (NumberFormatException e) {
                throw new EvaluationException("'" + value + "' is not a number");
            }
        }

        static long parse(String text) {
            return text.isBlank() ? 0 : Numbers.parseLong(text.trim());
        }

        @Override
        void collectNames(Set<String> names) {
            text.collectNames(names);
        }
    }

    static final class Unary extends Node {
        private final char operator;
        private final Node operand;

        Unary(int position, char operator, Node operand) {
            super(position);
            this.operator = operator;
            this.operand = operand;
        }

        @Override
        boolean isText() {
            return false;
        }

        @Override
        int width() {
            return (operator == '!') ? 1 : operand.width();
        }

        @Override
        boolean isSigned() {
            return operator != '!' && operand.isSigned();
        }

        @Override
        long number(Scope scope) {
            long value = operand.number(scope);
            switch (operator) {
                case '-':
                    return -value;
                case '~':
                    return ~value;
                case '!':
                    return (value == 0) ? 1 : 0;
                default:
                    return value;
            }
        }

        @Override
        void collectNames(Set<String> names) {
            operand.collectNames(names);
        }
    }

    /**
     * Operators which take two numbers. The numbers are signed if one of them is.
     */
    static final class Binary extends Node {
        private final String operator;
        private final Node left;
        private final Node right;

        Binary(int position, String operator, Node left, Node right) {
            super(position);
            this.operator = operator;
            this.left = left;
            this.right = right;
        }

        @Override
        boolean isText() {
            return false;
        }

        @Override
        int width() {
            switch (operator) {
                case "<<":
                case ">>":
                    return left.width();
                case "<":
                case "<=":
                case ">":
                case ">=":
                case "==":
                case "!=":
                case "&&":
                case "||":
                    return 1;
                default:
                    return Math.max(left.width(), right.width());
            }
        }

        @Override
        boolean isSigned() {
            switch (operator) {
                case "<<":
                case ">>":
                    return left.isSigned();
                case "<":
                case "<=":
                case ">":
                case ">=":
                case "==":
                case "!=":
                case "&&":
                case "||":
                    return false;
                default:
                    return hasSignedOperand();
            }
        }

        private boolean hasSignedOperand() {
            return left.isSigned() || right.isSigned();
        }

        private int compare(long a, long b) {
            return hasSignedOperand() ? Long.compare(a, b) : Long.compareUnsigned(a, b);
        }

        @Override
        long number(Scope scope) {
            long a = left.number(scope);
            if (operator.equals("&&")) {
                return (a != 0 && right.number(scope) != 0) ? 1 : 0;
            } else if (operator.equals("||")) {
                return (a != 0 || right.number(scope) != 0) ? 1 : 0;
            }
            long b = right.number(scope);
            switch (operator) {
                case "*":
                    return a * b;
                case "/":
                    return hasSignedOperand() ? a / nonZero(b) : Long.divideUnsigned(a, nonZero(b));
                case "%":
                    return hasSignedOperand() ? a % nonZero(b) : Long.remainderUnsigned(a, nonZero(b));
                case "+":
                    return a + b;
                case "-":
                    return a - b;
                case "<<":
                    return (Long.compareUnsigned(b, 64) < 0) ? a << b : 0;
                case ">>":
                    if (left.isSigned()) {
                        return a >> ((Long.compareUnsigned(b, 64) < 0) ? b : 63);
                    }
                    return (Long.compareUnsigned(b, 64) < 0) ? a >>> b : 0;
                case "<":
                    return bool(compare(a, b) < 0);
                case "<=":
                    return bool(compare(a, b) <= 0);
                case ">":
                    return bool(compare(a, b) > 0);
                case ">=":
                    return bool(compare(a, b) >= 0);
                case "==":
                    return bool(a == b);
                case "!=":
                    return bool(a != b);
                case "&":
                    return a & b;
                case "^":
                    return a ^ b;
                case "|":
                    return a | b;
                default:
                    throw new IllegalStateException("Unknown operator " + operator);
            }
        }

        private static long nonZero(long divisor) {
            if (divisor == 0) {
                throw new EvaluationException("division by zero");
            }
            return divisor;
        }

        @Override
        void collectNames(Set<String> names) {
            left.collectNames(names);
            right.collectNames(names);
        }
    }

    /**
     * {@code ==} and {@code !=} of texts, or of a text and a number. They are equal if the text is the number in any
     * format.
     */
    static final class TextEquality extends Node {
        private final boolean equal;
        private final Node left;
        private final Node right;

        TextEquality(int position, boolean equal, Node left, Node right) {
            super(position);
            this.equal = equal;
            this.left = left;
            this.right = right;
        }

        @Override
        boolean isText() {
            return false;
        }

        @Override
        int width() {
            return 1;
        }

        @Override
        long number(Scope scope) {
            return bool(areEqual(scope) == equal);
        }

        private boolean areEqual(Scope scope) {
            if (left.isText() && right.isText()) {
                return left.text(scope).equals(right.text(scope));
            }
            String text = (left.isText() ? left : right).text(scope);
            long number = (left.isText() ? right : left).number(scope);
            try {
                return TextAsNumber.parse(text) == number;
            } catch (NumberFormatException e) {
                return false;
            }
        }

        @Override
        void collectNames(Set<String> names) {
            left.collectNames(names);
            right.collectNames(names);
        }
    }

    static final class Concatenation extends Node {
        private final Node left;
        private final Node right;

        Concatenation(int position, Node left, Node right) {
            super(position);
            this.left = left;
            this.right = right;
        }

        @Override
        boolean isText() {
            return true;
        }

        @Override
        String text(Scope scope) {
            return left.show(scope) + right.show(scope);
        }

        @Override
        void collectNames(Set<String> names) {
            left.collectNames(names);
            right.collectNames(names);
        }
    }

    static final class Conditional extends Node {
        private final Node condition;
        private final Node yes;
        private final Node no;

        Conditional(int position, Node condition, Node yes, Node no) {
            super(position);
            this.condition = condition;
            this.yes = yes;
            this.no = no;
        }

        @Override
        boolean isText() {
            return yes.isText() || no.isText();
        }

        @Override
        int width() {
            return Math.max(yes.width(), no.width());
        }

        @Override
        boolean isSigned() {
            return yes.isSigned() || no.isSigned();
        }

        @Override
        long number(Scope scope) {
            return ((condition.number(scope) != 0) ? yes : no).number(scope);
        }

        @Override
        String text(Scope scope) {
            Node chosen = (condition.number(scope) != 0) ? yes : no;
            return chosen.isText() ? chosen.text(scope) : showNumber(chosen.number(scope));
        }

        @Override
        void collectNames(Set<String> names) {
            condition.collectNames(names);
            yes.collectNames(names);
            no.collectNames(names);
        }
    }

    /**
     * Value or function registered by a plugin.
     */
    static final class SymbolCall extends Node {
        private final Symbol<?> symbol;
        private final List<Node> arguments;

        SymbolCall(int position, Symbol<?> symbol, List<Node> arguments) {
            super(position);
            this.symbol = Objects.requireNonNull(symbol);
            this.arguments = List.copyOf(arguments);
        }

        @Override
        boolean isText() {
            return !symbol.getType().isNumber();
        }

        @Override
        boolean isOnlyText() {
            return false;
        }

        @Override
        boolean isSigned() {
            return symbol.getType().isSigned();
        }

        @Override
        int width() {
            return symbol.getType().getBits();
        }

        @Override
        long number(Scope scope) {
            Symbol.Arguments values = evaluateArguments(scope);
            try {
                return symbol.getNumber(values);
            } catch (RuntimeException e) {
                throw failure(e);
            }
        }

        @Override
        String text(Scope scope) {
            Symbol.Arguments values = evaluateArguments(scope);
            try {
                return Objects.requireNonNullElse(symbol.getText(values), "");
            } catch (RuntimeException e) {
                throw failure(e);
            }
        }

        private Symbol.Arguments evaluateArguments(Scope scope) {
            List<ValueType<?>> parameters = symbol.getParameters();
            long[] numbers = new long[parameters.size()];
            String[] texts = new String[parameters.size()];
            for (int i = 0; i < parameters.size(); i++) {
                ValueType<?> parameter = parameters.get(i);
                if (parameter.isNumber()) {
                    numbers[i] = parameter.truncate(arguments.get(i).number(scope));
                } else {
                    texts[i] = arguments.get(i).text(scope);
                }
            }
            return new Symbol.Arguments() {
                @Override
                public long number(int index) {
                    return numbers[index];
                }

                @Override
                public String text(int index) {
                    return texts[index];
                }
            };
        }

        private EvaluationException failure(RuntimeException e) {
            String message = e.getMessage();
            return new EvaluationException(symbol.getName() + ": "
                    + ((message == null || message.isBlank()) ? e.getClass().getSimpleName() : message));
        }

        @Override
        void collectNames(Set<String> names) {
            names.add(symbol.getName());
            arguments.forEach(argument -> argument.collectNames(names));
        }
    }

    static final class BuiltinCall extends Node {
        private final Builtin builtin;
        private final List<Node> arguments;
        private final List<String> argumentSources;
        private final Machine machine;

        BuiltinCall(int position, Builtin builtin, List<Node> arguments, List<String> argumentSources,
                    Machine machine) {
            super(position);
            this.builtin = Objects.requireNonNull(builtin);
            this.arguments = List.copyOf(arguments);
            this.argumentSources = List.copyOf(argumentSources);
            this.machine = Objects.requireNonNull(machine);
        }

        @Override
        boolean isText() {
            return builtin.text;
        }

        @Override
        Optional<Format> format() {
            return Format.of(builtin).or(super::format);
        }

        /**
         * @return source of each argument, in their order
         */
        List<String> argumentSources() {
            return argumentSources;
        }

        @Override
        int width() {
            switch (builtin) {
                case PC:
                case ADDR:
                case NEXT:
                    return machine.addressBits();
                case LEN:
                    return 8;
                default:
                    return 0;
            }
        }

        @Override
        long number(Scope scope) {
            switch (builtin) {
                case PC:
                    return machine.pc();
                case ADDR:
                    return scope.addr();
                case LEN:
                    return machine.decode(address(scope)).getLength();
                case NEXT:
                    return machine.next(address(scope));
                default:
                    throw new IllegalStateException("Not a number: " + builtin.name);
            }
        }

        @Override
        String text(Scope scope) {
            switch (builtin) {
                case STATE:
                    return machine.state();
                case FREQ:
                    return machine.frequency();
                case INSTR:
                    return machine.tryDecode(address(scope)).map(DecodedInstruction::getText).orElse("unknown");
                case OPCODE:
                    return machine.tryDecode(address(scope))
                            .map(instruction -> Numbers.formatHexDigits(instruction.getOpcode()))
                            .orElse("");
                case LABEL:
                    return machine.annotations(address(scope), Annotations.Kind.LABEL, ", ");
                case COMMENT:
                    return machine.annotations(address(scope), Annotations.Kind.COMMENT, "; ");
                default:
                    return format(arguments.get(0).number(scope), scope);
            }
        }

        private String format(long value, Scope scope) {
            switch (builtin) {
                case HEX:
                    return Numbers.formatHex(value, bits(scope, value));
                case DEC:
                    return arguments.get(0).isSigned() ? Long.toString(value) : Long.toUnsignedString(value);
                case SDEC:
                    return Numbers.formatSigned(value, bits(scope, value));
                case OCT: {
                    int bits = bits(scope, value);
                    String digits = Long.toOctalString(ValueType.number(bits).truncate(value));
                    return "0".repeat(Math.max(0, (bits + 2) / 3 - digits.length())) + digits + "o";
                }
                case BIN:
                    return Numbers.formatBinary(value, bits(scope, value));
                case CHR:
                    return Numbers.formatChar(value);
                case FLT: {
                    int bits = bits(scope, value);
                    if (bits != 32 && bits != 64) {
                        throw new EvaluationException("flt needs 32 or 64 bits, not " + bits);
                    }
                    return Numbers.formatFloat(value, bits);
                }
                default:
                    throw new IllegalStateException("Not a text: " + builtin.name);
            }
        }

        private long address(Scope scope) {
            if (arguments.isEmpty()) {
                return scope.addr();
            }
            return ValueType.number(machine.addressBits()).truncate(arguments.get(0).number(scope));
        }

        private int bits(Scope scope, long value) {
            if (arguments.size() < 2) {
                int width = arguments.get(0).width();
                return (width > 0) ? width : minimalBits(value);
            }
            long bits = arguments.get(1).number(scope);
            if (bits < 1 || bits > 64) {
                throw new EvaluationException("bits must be from 1 to 64, not " + Long.toUnsignedString(bits));
            }
            return (int) bits;
        }

        @Override
        void collectNames(Set<String> names) {
            names.add(builtin.name);
            arguments.forEach(argument -> argument.collectNames(names));
        }
    }

    private static long bool(boolean value) {
        return value ? 1 : 0;
    }
}
