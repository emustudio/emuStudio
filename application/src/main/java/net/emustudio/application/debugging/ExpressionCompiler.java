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

import net.emustudio.emulib.application.debugging.ExpressionException;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;
import net.emustudio.emulib.number.Numbers;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Compiles an expression to {@link Node}s. The grammar is in the Javadoc of
 * {@link net.emustudio.emulib.application.debugging.Debugging}. Types and numbers of arguments are checked here, so an
 * evaluation fails only because of the values.
 */
final class ExpressionCompiler {
    private static final List<String> TWO_CHAR_OPERATORS = List.of("<<", ">>", "<=", ">=", "==", "!=", "&&", "||");
    private static final String ONE_CHAR_OPERATORS = "+-*/%<>&|^~!?:(),";
    private static final Map<String, Integer> PRIORITIES = Map.ofEntries(
            Map.entry("*", 10), Map.entry("/", 10), Map.entry("%", 10),
            Map.entry("+", 9), Map.entry("-", 9),
            Map.entry("<<", 8), Map.entry(">>", 8),
            Map.entry("<", 7), Map.entry("<=", 7), Map.entry(">", 7), Map.entry(">=", 7),
            Map.entry("==", 6), Map.entry("!=", 6),
            Map.entry("&", 5),
            Map.entry("^", 4),
            Map.entry("|", 3),
            Map.entry("&&", 2),
            Map.entry("||", 1)
    );

    private final String source;
    private final Map<String, Symbol<?>> symbols;
    private final Machine machine;
    private int next;
    private Token token;

    private ExpressionCompiler(String source, Map<String, Symbol<?>> symbols, Machine machine) {
        this.source = source;
        this.symbols = symbols;
        this.machine = machine;
    }

    /**
     * @param symbols symbols of plugins by their names
     */
    static Node compile(String source, Map<String, Symbol<?>> symbols, Machine machine) throws ExpressionException {
        ExpressionCompiler compiler = new ExpressionCompiler(source, symbols, machine);
        compiler.advance();
        if (compiler.token.kind == Kind.END) {
            throw new ExpressionException("the expression is empty", 0);
        }
        Node root = compiler.expression();
        if (compiler.token.kind != Kind.END) {
            throw compiler.unexpected();
        }
        return root;
    }

    private Node expression() throws ExpressionException {
        Node condition = binary(1);
        if (!isOperator("?")) {
            return condition;
        }
        int position = token.position;
        advance();
        Node yes = expression();
        expect(":");
        Node no = expression();
        if (condition.isText()) {
            throw new ExpressionException("the condition must be a number", condition.position);
        }
        return new Node.Conditional(position, condition, yes, no);
    }

    private Node binary(int minPriority) throws ExpressionException {
        Node left = unary();
        while (token.kind == Kind.OPERATOR && PRIORITIES.getOrDefault(token.text, 0) >= minPriority) {
            String operator = token.text;
            int position = token.position;
            int priority = PRIORITIES.get(operator);
            advance();
            Node right = binary(priority + 1);
            left = combine(operator, position, left, right);
        }
        return left;
    }

    private Node combine(String operator, int position, Node left, Node right) throws ExpressionException {
        if (left.isText() || right.isText()) {
            switch (operator) {
                case "+":
                    return new Node.Concatenation(position, left, right);
                case "==":
                case "!=":
                    return new Node.TextEquality(position, operator.equals("=="), left, right);
                default:
                    throw new ExpressionException("operator " + operator + " needs numbers, not texts", position);
            }
        }
        return new Node.Binary(position, operator, left, right);
    }

    private Node unary() throws ExpressionException {
        if (token.kind == Kind.OPERATOR && token.text.length() == 1 && "+-~!".contains(token.text)) {
            char operator = token.text.charAt(0);
            int position = token.position;
            advance();
            Node operand = unary();
            if (operand.isText()) {
                throw new ExpressionException("operator " + operator + " needs a number, not a text", position);
            }
            return new Node.Unary(position, operator, operand);
        }
        return primary();
    }

    private Node primary() throws ExpressionException {
        Token current = token;
        switch (current.kind) {
            case NUMBER:
                advance();
                return new Node.NumberLiteral(current.position, current.value);
            case TEXT:
                advance();
                return new Node.TextLiteral(current.position, current.text);
            case NAME:
                advance();
                return call(current);
            case OPERATOR:
                if (current.text.equals("(")) {
                    advance();
                    Node inner = expression();
                    expect(")");
                    return inner;
                }
                throw unexpected();
            default:
                throw new ExpressionException("a value is missing at the end", source.length());
        }
    }

    private Node call(Token name) throws ExpressionException {
        List<Node> arguments = new ArrayList<>();
        if (isOperator("(")) {
            advance();
            if (!isOperator(")")) {
                arguments.add(expression());
                while (isOperator(",")) {
                    advance();
                    arguments.add(expression());
                }
            }
            expect(")");
        }
        Optional<Builtin> builtin = Builtin.byName(name.text);
        if (builtin.isPresent()) {
            return builtinCall(name, builtin.get(), arguments);
        }
        Symbol<?> symbol = symbols.get(name.text);
        if (symbol == null) {
            throw new ExpressionException("unknown symbol '" + name.text + "'", name.position);
        }
        List<ValueType<?>> parameters = symbol.getParameters();
        if (arguments.size() != parameters.size()) {
            throw new ExpressionException(
                    "'" + name.text + "' takes " + count(parameters.size()) + ", not " + arguments.size(), name.position
            );
        }
        for (int i = 0; i < arguments.size(); i++) {
            Node argument = arguments.get(i);
            if (argument.isText() == parameters.get(i).isNumber()) {
                throw new ExpressionException("argument " + (i + 1) + " of '" + name.text + "' must be a "
                        + (parameters.get(i).isNumber() ? "number" : "text"), argument.position);
            }
        }
        return new Node.SymbolCall(name.position, symbol, arguments);
    }

    private Node builtinCall(Token name, Builtin builtin, List<Node> arguments) throws ExpressionException {
        int min = builtin.minArguments();
        int max = builtin.maxArguments();
        if (arguments.size() < min || arguments.size() > max) {
            String expected = (min == max) ? count(max) : (min + " or " + count(max));
            throw new ExpressionException(
                    "'" + name.text + "' takes " + expected + ", not " + arguments.size(), name.position
            );
        }
        for (int i = 0; i < arguments.size(); i++) {
            Node argument = arguments.get(i);
            if (argument.isText()) {
                throw new ExpressionException(
                        "argument " + (i + 1) + " of '" + name.text + "' must be a number", argument.position
                );
            }
        }
        if (builtin.hasBitsParameter() && arguments.size() == 2 && arguments.get(1) instanceof Node.NumberLiteral) {
            long bits = ((Node.NumberLiteral) arguments.get(1)).value;
            boolean valid = (builtin == Builtin.FLT) ? (bits == 32 || bits == 64) : (bits >= 1 && bits <= 64);
            if (!valid) {
                String allowed = (builtin == Builtin.FLT) ? "32 or 64" : "from 1 to 64";
                throw new ExpressionException("bits must be " + allowed, arguments.get(1).position);
            }
        }
        return new Node.BuiltinCall(name.position, builtin, arguments, machine);
    }

    private static String count(int arguments) {
        switch (arguments) {
            case 0:
                return "no arguments";
            case 1:
                return "1 argument";
            default:
                return arguments + " arguments";
        }
    }

    private boolean isOperator(String operator) {
        return token.kind == Kind.OPERATOR && token.text.equals(operator);
    }

    private void expect(String operator) throws ExpressionException {
        if (!isOperator(operator)) {
            if (token.kind == Kind.END) {
                throw new ExpressionException("'" + operator + "' is missing at the end", source.length());
            }
            throw new ExpressionException("'" + operator + "' expected", token.position);
        }
        advance();
    }

    private ExpressionException unexpected() {
        String what = (token.kind == Kind.TEXT) ? "text" : source.substring(token.position, token.end);
        return new ExpressionException("unexpected " + what, token.position);
    }

    private void advance() throws ExpressionException {
        while (next < source.length() && Character.isWhitespace(source.charAt(next))) {
            next++;
        }
        int start = next;
        if (start >= source.length()) {
            token = new Token(Kind.END, start, start, "", 0);
            return;
        }
        char c = source.charAt(start);
        if (isDigit(c) || isLetter(c)) {
            while (next < source.length() && (isDigit(source.charAt(next)) || isLetter(source.charAt(next))
                    || source.charAt(next) == '_')) {
                next++;
            }
            String word = source.substring(start, next);
            if (isLetter(c)) {
                token = new Token(Kind.NAME, start, next, word.toLowerCase(Locale.ROOT), 0);
                return;
            }
            try {
                token = new Token(Kind.NUMBER, start, next, word, Numbers.parseLong(word));
            } catch (NumberFormatException e) {
                throw new ExpressionException("invalid number " + word, start);
            }
        } else if (c == '\'' || c == '"') {
            int end = source.indexOf(c, start + 1);
            if (end < 0) {
                throw new ExpressionException("missing " + c + " at the end", start);
            }
            String content = source.substring(start + 1, end);
            next = end + 1;
            if (c == '"') {
                token = new Token(Kind.TEXT, start, next, content, 0);
            } else if (content.length() == 1) {
                token = new Token(Kind.NUMBER, start, next, content, content.charAt(0));
            } else {
                throw new ExpressionException("a character must be one letter", start);
            }
        } else {
            String two = source.substring(start, Math.min(start + 2, source.length()));
            if (TWO_CHAR_OPERATORS.contains(two)) {
                next = start + 2;
                token = new Token(Kind.OPERATOR, start, next, two, 0);
            } else if (ONE_CHAR_OPERATORS.indexOf(c) >= 0) {
                next = start + 1;
                token = new Token(Kind.OPERATOR, start, next, String.valueOf(c), 0);
            } else {
                throw new ExpressionException("unexpected character " + c, start);
            }
        }
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private enum Kind {
        NUMBER, TEXT, NAME, OPERATOR, END
    }

    private static final class Token {
        final Kind kind;
        final int position;
        final int end;
        final String text;
        final long value;

        Token(Kind kind, int position, int end, String text, long value) {
            this.kind = kind;
            this.position = position;
            this.end = end;
            this.text = text;
            this.value = value;
        }
    }
}
