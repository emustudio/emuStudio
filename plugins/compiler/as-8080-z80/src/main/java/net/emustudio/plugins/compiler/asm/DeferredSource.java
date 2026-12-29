/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.antlr.SyntaxErrorListener;
import net.emustudio.plugins.compiler.asm.ast.Node;
import net.emustudio.plugins.compiler.asm.ast.Program;
import net.emustudio.plugins.compiler.asm.ast.pseudo.PseudoLabel;
import net.emustudio.plugins.compiler.asm.visitors.CreateProgramVisitor;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Lexer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.WritableToken;

import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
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

    public static List<SourceStatement> scan(Path file, String source, Dialect dialect) {
        List<SourceStatement> result = new ArrayList<>();
        Deque<SourceStatement> blocks = new ArrayDeque<>();
        StringBuilder segment = new StringBuilder();
        StringBuilder comment = new StringBuilder();
        StringBuilder blockComment = comment;
        boolean inComment = false;
        boolean assertionTail = false;
        boolean continuesPastCloser = false;
        char quote = 0;
        int statementLine = 1;
        int column = 0;
        String[] lines = source.split("\r\n|\r|\n", -1);
        for (int lineNumber = 0; lineNumber < lines.length; lineNumber++) {
            String line = lines[lineNumber];
            if (quote != 0 && !continuesPastCloser && closesBlock(line, blocks)) {
                continuesPastCloser = hasStringEnd(lines, lineNumber, quote);
                if (!continuesPastCloser) {
                    add(result, blocks, new SourceStatement(dialect, file, statementLine, column, segment.toString(),
                            lines[statementLine - 1].strip(), comment));
                    segment.setLength(0);
                    quote = 0;
                }
            }
            if (quote == 0) {
                statementLine = lineNumber + 1;
                column = 0;
                comment = new StringBuilder();
            }
            blockComment.append(' ');
            for (int offset = 0; offset < line.length(); offset++) {
                char next = line.charAt(offset);
                char following = offset + 1 < line.length() ? line.charAt(offset + 1) : 0;
                if (inComment) {
                    segment.append(' ');
                    if (Character.isSurrogatePair(next, following)) {
                        blockComment.append(next).append(following);
                        offset++;
                    } else if (next == '*' && following == '/') {
                        segment.append(' ');
                        offset++;
                        inComment = false;
                    } else {
                        blockComment.append(next);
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
                    comment.append(' ').append(line, offset + (next == following && next != ';' && next != '#' ? 2 : 1), line.length());
                    break;
                } else if (!assertionTail && next == '/' && following == '*') {
                    // Only the comments after a statement belong to it.
                    blockComment = segment.toString().isBlank() ? new StringBuilder() : comment;
                    blockComment.append(' ');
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
                    add(result, blocks, new SourceStatement(dialect, file, statementLine, column, segment.toString(),
                            lines[statementLine - 1].strip(), comment));
                    statementLine = lineNumber + 1;
                    column = line.codePointCount(0, offset + 1);
                    segment.setLength(0);
                    comment = new StringBuilder();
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
                add(result, blocks, new SourceStatement(dialect, file, statementLine, column, segment.toString(),
                        lines[statementLine - 1].strip(), comment));
                segment.setLength(0);
                quote = 0;
                assertionTail = false;
            }
        }
        if (segment.length() > 0) {
            add(result, blocks, new SourceStatement(dialect, file, statementLine, column, segment.toString(),
                    lines[statementLine - 1].strip(), comment));
        }
        return result;
    }

    private static boolean closesBlock(String line, Deque<SourceStatement> blocks) {
        Kind kind = Kind.identify(line);
        Kind closed = kind == Kind.ELSE ? Kind.IF : kind.closes;
        return closed != null && blocks.stream().anyMatch(statement -> statement.kind == closed);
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
        if (statement.kind == Kind.ELSE && blocks.stream().anyMatch(block -> block.kind == Kind.IF)) {
            while (blocks.peek().kind != Kind.IF) {
                blocks.pop(); // as above, a missing inner terminator is reported only if its header executes
            }
            if (blocks.peek().otherwise == null) {
                blocks.peek().otherwise = statement;
                return;
            }
        }
        (blocks.isEmpty() ? result : blocks.peek().openBody()).add(statement);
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
        ELSE,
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
                case "else":
                    return ELSE;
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
        private final Dialect dialect;
        private final String source;
        private final List<SourceStatement> body = new ArrayList<>();
        private final String text;
        private final StringBuilder comment; // a block comment can continue on the next lines
        private SourceStatement otherwise; // ELSE of an IF block; its body has the statements after it
        private SourceStatement closing;
        private Node parsed;
        private boolean invalid;

        private SourceStatement(Dialect dialect, Path file, int line, int column, String source, String text,
                                StringBuilder comment) {
            this.dialect = dialect;
            this.kind = Kind.identify(source);
            this.position = new SourceCodePosition(file, line, column);
            this.source = source;
            this.text = text;
            this.comment = comment;
        }

        /**
         * Returns the first source line of the statement.
         */
        public String text() {
            return text;
        }

        /**
         * Returns the comment after the statement without the comment marks; empty if there is none.
         */
        public String comment() {
            return comment.toString().strip().replaceAll("\\s+", " ");
        }

        public List<SourceStatement> body() {
            return body;
        }

        /**
         * Returns the statements between ELSE and ENDIF; empty if the block has no ELSE.
         */
        public List<SourceStatement> elseBody() {
            return otherwise == null ? List.of() : otherwise.body;
        }

        private List<SourceStatement> openBody() {
            return otherwise == null ? body : otherwise.body;
        }

        private void allowRegisterNamesOutsideInstructions(CommonTokenStream tokens) {
            tokens.fill();
            int first = tokens.LT(1).getType() == AsmParser.ID_LABEL ? 2 : 1;
            int firstType = tokens.LT(first).getType();
            if (isOpcode(firstType) || (firstType == AsmParser.PREP_DB
                    && tokens.getTokens().stream().anyMatch(token -> isOpcode(token.getType())))) {
                return;
            }
            for (Token token : tokens.getTokens()) {
                String name = AsmParser.VOCABULARY.getSymbolicName(token.getType());
                if (name != null && name.startsWith("REG_")) {
                    ((WritableToken) token).setType(AsmParser.ID_IDENTIFIER);
                }
            }
        }

        private boolean isOpcode(int type) {
            String name = AsmParser.VOCABULARY.getSymbolicName(type);
            return name != null && name.startsWith("OPCODE_");
        }

        /**
         * Parses the statement on the first call. If it is not valid, all its errors are reported only once.
         *
         * @param errors gets errors
         * @return a new copy of the statement; null if it is empty or invalid
         */
        public Node parse(Consumer<CompilerMessage> errors) {
            if (parsed == null && !invalid) {
                List<CompilerMessage> found = new ArrayList<>();
                try {
                    parsed = parseSource(found);
                } catch (CompileException e) {
                    if (found.isEmpty()) {
                        found.add(new CompilerMessage(CompilerMessage.Type.ERROR, e.getMessage(), e.getPosition().orElse(position)));
                    }
                }
                invalid = !found.isEmpty();
                found.forEach(errors);
            }
            return parsed == null ? null : parsed.copy();
        }

        private Node parseSource(List<CompilerMessage> errors) {
            if (kind.terminator != null && closing == null) {
                throw new CompileException("Missing " + kind.terminator.toUpperCase(Locale.ROOT), position);
            }
            if (closing != null && !removeLabel(closing.source).strip().matches("(?i)\\.?(" +
                    (kind == Kind.REPEAT ? "edup|endr" : kind.terminator) + ")")) {
                throw new CompileException("Unexpected text after block terminator", closing.position);
            }
            if (kind == Kind.ELSE) {
                throw new CompileException("ELSE without IF", position);
            }
            if (otherwise != null) {
                if (!otherwise.source.strip().equalsIgnoreCase("else")) {
                    throw new CompileException("ELSE must be a separate statement without a label", otherwise.position);
                }
                for (SourceStatement next : otherwise.body) {
                    if (next.kind == Kind.ELSE) {
                        throw new CompileException("Duplicate ELSE", next.position);
                    }
                }
            }
            String input = kind.terminator == null ? source : source + "\n " + kind.terminator;
            SyntaxErrorListener listener = new SyntaxErrorListener(position.getFile(),
                    errors::add);
            Lexer lexer = dialect.createLexer(CharStreams.fromString(input));
            lexer.setLine(position.getLine());
            lexer.setCharPositionInLine(position.getColumn());
            lexer.removeErrorListeners();
            lexer.addErrorListener(listener);
            CommonTokenStream tokens = new CommonTokenStream(lexer);
            allowRegisterNamesOutsideInstructions(tokens);
            AsmParser parser = new DialectParser(dialect, tokens);
            parser.removeErrorListeners();
            parser.addErrorListener(listener);
            if (kind == Kind.END) {
                AsmParser.RSingleEndContext end = parser.rSingleEnd();
                return end.label == null ? null : new PseudoLabel(position.getFile(), end.label);
            }
            AsmParser.RSingleLineContext line = parser.rSingleLine();
            if (!errors.isEmpty()) {
                return null;
            }
            Program program = new Program(position.getFile());
            new CreateProgramVisitor(program).visit(line);
            return program.getChildrenCount() == 0 ? null : program.getChild(0);
        }
    }
}
