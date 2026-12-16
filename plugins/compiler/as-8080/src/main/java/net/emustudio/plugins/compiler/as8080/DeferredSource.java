/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.antlr.ParserErrorListener;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.ast.Program;
import net.emustudio.plugins.compiler.as8080.ast.pseudo.PseudoLabel;
import net.emustudio.plugins.compiler.as8080.visitors.CreateProgramVisitor;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.WritableToken;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds block delimiters without parsing the statements inside them.
 */
public final class DeferredSource {
    private static final String IDENTIFIER = "[a-z_?@.][a-z_?@.0-9]*";
    private static final Pattern LABEL = Pattern.compile("^\\s*" + IDENTIFIER + ":", Pattern.CASE_INSENSITIVE);
    private static final Pattern WORDS = Pattern.compile("^\\s*(" + IDENTIFIER + ")(?:\\s+(" + IDENTIFIER + "))?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern STRING_TAIL = Pattern.compile(
            "^\\s*(?:$|[,:);#/*%+<>=&|^!-]|(?:and|or|xor|mod|shl|shr)\\b)", Pattern.CASE_INSENSITIVE);

    private DeferredSource() {
    }

    public static List<SourceStatement> scan(String file, String source) {
        List<SourceStatement> result = new ArrayList<>();
        Deque<SourceStatement> blocks = new ArrayDeque<>();
        StringBuilder segment = new StringBuilder();
        boolean inComment = false;
        boolean assertionTail = false;
        boolean continuesPastCloser = false;
        char quote = 0;
        int statementLine = 1;
        int column = 0;
        String[] lines = source.split("\\R", -1);
        for (int lineNumber = 0; lineNumber < lines.length; lineNumber++) {
            String line = lines[lineNumber];
            if (quote != 0 && !continuesPastCloser && closesBlock(line, blocks)) {
                continuesPastCloser = hasStringEnd(lines, lineNumber, quote);
                if (!continuesPastCloser) {
                    add(result, blocks, new SourceStatement(file, statementLine, column, segment.toString()));
                    segment.setLength(0);
                    quote = 0;
                }
            }
            if (quote == 0) {
                statementLine = lineNumber + 1;
                column = 0;
            }
            for (int offset = 0; offset < line.length(); offset++) {
                char next = line.charAt(offset);
                char following = offset + 1 < line.length() ? line.charAt(offset + 1) : 0;
                if (inComment) {
                    segment.append(' ');
                    if (Character.isSurrogatePair(next, following)) {
                        offset++;
                    } else if (next == '*' && following == '/') {
                        segment.append(' ');
                        offset++;
                        inComment = false;
                    }
                } else if (quote != 0) {
                    segment.append(next);
                    if (next == '\\' && quote == '"' && following != 0) {
                        segment.append(following);
                        offset++;
                    } else if (next == quote) {
                        quote = 0;
                        continuesPastCloser = false;
                    }
                } else if (next == ';' || (!assertionTail && (next == '#'
                        || (next == '/' && following == '/') || (next == '-' && following == '-')))) {
                    break;
                } else if (!assertionTail && next == '/' && following == '*') {
                    segment.append("  ");
                    offset++;
                    inComment = true;
                } else if (next == '"' || (next == '\'' && (offset == 0 || !Character.isLetterOrDigit(line.charAt(offset - 1))))) {
                    quote = next;
                    segment.append(next);
                } else if (next == '<' && isBinaryFilenameStart(segment)) {
                    quote = '>';
                    segment.append(next);
                } else if (next == ':' && !isLabel(segment)) {
                    add(result, blocks, new SourceStatement(file, statementLine, column, segment.toString()));
                    statementLine = lineNumber + 1;
                    column = line.codePointCount(0, offset + 1);
                    segment.setLength(0);
                    assertionTail = false;
                } else {
                    if (next == ',' && !assertionTail) {
                        Matcher head = WORDS.matcher(removeLabel(segment.toString()));
                        assertionTail = head.find() && head.group(1).matches("(?i)\\.?assert");
                    }
                    segment.append(next);
                }
            }
            if (quote != 0 && isLegacyDataString(segment)) {
                segment.append('\n');
            } else {
                add(result, blocks, new SourceStatement(file, statementLine, column, segment.toString()));
                segment.setLength(0);
                quote = 0;
                assertionTail = false;
            }
        }
        if (segment.length() > 0) {
            add(result, blocks, new SourceStatement(file, statementLine, column, segment.toString()));
        }
        return result;
    }

    private static boolean closesBlock(String line, Deque<SourceStatement> blocks) {
        Kind closer = Kind.identify(line).closes;
        return closer != null && blocks.stream().anyMatch(statement -> statement.kind == closer);
    }

    private static boolean hasStringEnd(String[] lines, int start, char quote) {
        for (int lineNumber = start; lineNumber < lines.length; lineNumber++) {
            String line = lines[lineNumber];
            for (int offset = 0; offset < line.length(); offset++) {
                char next = line.charAt(offset);
                if (quote == '"' && next == '\\') {
                    offset++;
                } else if (next == quote) {
                    if (quote == '\'' && offset + 1 < line.length() && line.charAt(offset + 1) == quote) {
                        offset++;
                    } else {
                        return STRING_TAIL.matcher(line).region(offset + 1, line.length()).lookingAt();
                    }
                }
            }
        }
        return false;
    }

    private static boolean isLegacyDataString(CharSequence source) {
        Matcher words = WORDS.matcher(removeLabel(source.toString()));
        return words.find() && ("db".equalsIgnoreCase(words.group(1)) || "dw".equalsIgnoreCase(words.group(1)));
    }

    private static boolean isLabel(CharSequence prefix) {
        return LABEL.matcher(prefix.toString() + ':').matches();
    }

    private static boolean isBinaryFilenameStart(CharSequence prefix) {
        String body = removeLabel(prefix.toString()).strip().toLowerCase(Locale.ROOT);
        Matcher head = WORDS.matcher(body);
        if (!head.find()) {
            return false;
        }
        String directive = head.group(1).replaceFirst("^\\.", "");
        return List.of("incbin", "binary", "insert").contains(directive)
                && (head.group(1).length() == body.length() || body.endsWith(".."));
    }

    private static String removeLabel(String source) {
        Matcher label = LABEL.matcher(source);
        return label.find() ? source.substring(label.end()) : source;
    }

    private static void add(List<SourceStatement> result, Deque<SourceStatement> blocks, SourceStatement statement) {
        if (statement.source.isBlank()) {
            return;
        }
        if (statement.kind.closes != null) {
            for (SourceStatement block : blocks) {
                if (block.kind == statement.kind.closes) {
                    while (blocks.pop() != block) {
                        // A missing inner terminator is reported only if its header executes.
                    }
                    block.closing = statement;
                    return;
                }
            }
        }
        (blocks.isEmpty() ? result : blocks.peek().body).add(statement);
        if (statement.kind.terminator != null) {
            blocks.push(statement);
        }
    }

    public enum Kind {
        STATEMENT,
        IF("endif"),
        REPEAT("edup"),
        MACRO("endm"),
        END,
        ENDIF(IF),
        ENDREPEAT(REPEAT),
        ENDM(MACRO);

        final String terminator;
        final Kind closes;

        Kind() {
            this.terminator = null;
            this.closes = null;
        }

        Kind(String terminator) {
            this.terminator = terminator;
            this.closes = null;
        }

        Kind(Kind closes) {
            this.terminator = null;
            this.closes = closes;
        }

        static Kind identify(String source) {
            Matcher words = WORDS.matcher(removeLabel(source));
            if (!words.find()) {
                return STATEMENT;
            }
            switch (words.group(1).toLowerCase(Locale.ROOT)) {
                case "if":
                    return IF;
                case "dup":
                case ".dup":
                case "rept":
                case ".rept":
                    return REPEAT;
                case "endif":
                    return ENDIF;
                case "edup":
                case ".edup":
                case "endr":
                case ".endr":
                    return ENDREPEAT;
                case "endm":
                    return ENDM;
                case "end":
                    return END;
                default:
                    return "macro".equalsIgnoreCase(words.group(2)) ? MACRO : STATEMENT;
            }
        }
    }

    public static final class SourceStatement {
        public final Kind kind;
        public final SourceCodePosition position;
        private final String source;
        private final List<SourceStatement> body = new ArrayList<>();
        private SourceStatement closing;
        private Node parsed;

        private SourceStatement(String file, int line, int column, String source) {
            this.kind = Kind.identify(source);
            this.position = SourceCodePosition.of(line, column, file);
            this.source = source;
        }

        public List<SourceStatement> body() {
            return body;
        }

        private void allowRegisterNamesOutsideInstructions(CommonTokenStream tokens) {
            tokens.fill();
            int first = tokens.LT(1).getType() == As8080Lexer.ID_LABEL ? 2 : 1;
            int firstType = tokens.LT(first).getType();
            if (isOpcode(firstType) || (firstType == As8080Lexer.PREP_DB
                    && tokens.getTokens().stream().anyMatch(token -> isOpcode(token.getType())))) {
                return;
            }
            for (Token token : tokens.getTokens()) {
                String name = As8080Lexer.VOCABULARY.getSymbolicName(token.getType());
                if (name != null && name.startsWith("REG_")) {
                    ((WritableToken) token).setType(As8080Lexer.ID_IDENTIFIER);
                }
            }
        }

        private boolean isOpcode(int type) {
            String name = As8080Lexer.VOCABULARY.getSymbolicName(type);
            return name != null && name.startsWith("OPCODE_");
        }

        public Node parse() {
            if (parsed == null) {
                if (kind.terminator != null && closing == null) {
                    throw new CompileException(position, "Missing " + kind.terminator.toUpperCase(Locale.ROOT));
                }
                if (closing != null && !removeLabel(closing.source).strip().matches("(?i)\\.?(" +
                        (kind == Kind.REPEAT ? "edup|endr" : kind.terminator) + ")")) {
                    throw new CompileException(closing.position, "Unexpected text after block terminator");
                }
                String line = kind.terminator == null ? source : source + "\n " + kind.terminator;
                ParserErrorListener listener = new ParserErrorListener(position.fileName);
                As8080Lexer lexer = new As8080Lexer(CharStreams.fromString(line, position.fileName));
                lexer.setLine(position.line);
                lexer.setCharPositionInLine(position.column);
                lexer.removeErrorListeners();
                lexer.addErrorListener(listener);
                CommonTokenStream tokens = new CommonTokenStream(lexer);
                allowRegisterNamesOutsideInstructions(tokens);
                As8080Parser parser = new As8080Parser(tokens);
                parser.removeErrorListeners();
                parser.addErrorListener(listener);
                if (kind == Kind.END) {
                    var end = parser.rSingleEnd();
                    if (end.label != null) {
                        parsed = new PseudoLabel(position.fileName, end.label);
                    }
                } else {
                    Program parsedLine = new Program(position.fileName);
                    new CreateProgramVisitor(parsedLine).visit(parser.rSingleLine());
                    parsed = parsedLine.getChildrenCount() == 0 ? null : parsedLine.getChild(0);
                }
            }
            return parsed == null ? null : parsed.copy();
        }
    }
}
