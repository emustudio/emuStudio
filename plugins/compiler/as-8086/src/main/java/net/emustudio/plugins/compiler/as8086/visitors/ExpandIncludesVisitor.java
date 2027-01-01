/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.visitors;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.IncludeResolver;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.antlr.SyntaxErrorListener;
import net.emustudio.plugins.compiler.as8086.As8086BaseVisitor;
import net.emustudio.plugins.compiler.as8086.As8086Lexer;
import net.emustudio.plugins.compiler.as8086.As8086Parser;
import net.emustudio.plugins.compiler.as8086.As8086Parser.IncludeDirectiveContext;
import net.emustudio.plugins.compiler.as8086.As8086Parser.LineContext;
import net.emustudio.plugins.compiler.as8086.As8086Parser.ProgramContext;
import net.emustudio.plugins.compiler.as8086.As8086Parser.TopLevelContext;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static net.emustudio.plugins.compiler.as8086.visitors.CreateExprVisitor.position;
import static net.emustudio.plugins.compiler.as8086.visitors.CreateExprVisitor.unquote;

/**
 * Reads included files at their directive while retaining each file's tokens and source positions.
 * <p>
 * All syntax errors of a file are reported. The expansion stops after the first file which has some.
 */
public final class ExpandIncludesVisitor extends As8086BaseVisitor<Void> {
    private final Consumer<CompilerMessage> messages;
    private final IncludeResolver includes;
    private final Set<Path> activeFiles = new HashSet<>();
    private final List<SourceItem> items = new ArrayList<>();
    private CommonTokenStream tokens;
    private boolean ended;

    /**
     * Creates the visitor.
     *
     * @param messages receives syntax errors
     * @param includes finds included files
     */
    public ExpandIncludesVisitor(Consumer<CompilerMessage> messages, IncludeResolver includes) {
        this.messages = messages;
        this.includes = includes;
    }

    private static String includeFilename(Token token) {
        String text = token.getText();
        boolean quoted = text.startsWith("'") || text.startsWith("\"");
        return quoted ? unquote(text) : text;
    }

    private static Path resolveInclude(Path sourceFile, String filename) {
        Path target = Path.of(filename);
        if (target.isAbsolute()) {
            return target;
        }
        String relative = filename.replace('\\', File.separatorChar).replace('/', File.separatorChar);
        return sourceFile.toAbsolutePath().resolveSibling(relative).normalize();
    }

    static boolean isEnd(LineContext line) {
        return line != null && line.statement() != null && line.statement().END() != null;
    }

    public SourceProgram expand(Path input) throws IOException {
        activeFiles.add(input.toRealPath());
        Token firstToken = expandFile(input);
        return new SourceProgram(firstToken, List.copyOf(items));
    }

    @Override
    public Void visitProgram(ProgramContext program) {
        for (TopLevelContext item : program.topLevel()) {
            LineContext line = item.line();
            IncludeDirectiveContext include = line == null ? null : line.includeDirective();
            if (include == null || !line.label().isEmpty()) {
                items.add(new SourceItem(item, tokens));
            }
            if (include != null) {
                visit(include);
            }
            if (ended || isEnd(line)) {
                ended = true;
                break;
            }
        }
        return null;
    }

    @Override
    public Void visitIncludeDirective(IncludeDirectiveContext include) {
        SourceCodePosition directive = position(include.start);
        String filename = includeFilename(include.filename);
        try {
            // If the file is not found, reading the one beside the directive reports the error
            Path file = includes.find(directive.getFile(), filename)
                    .orElseGet(() -> resolveInclude(directive.getFile(), filename));
            Path identity = file.toRealPath();
            if (!activeFiles.add(identity)) {
                throw new CompileException("Include cycle involving " + filename, directive);
            }
            try {
                expandFile(file);
            } finally {
                activeFiles.remove(identity);
            }
        } catch (IOException | InvalidPathException e) {
            throw new CompileException("Could not read include file " + filename + ": " + e, directive, e);
        }
        return null;
    }

    private Token expandFile(Path file) throws IOException {
        SyntaxErrorListener errors = new SyntaxErrorListener(file, messages);
        As8086Lexer lexer = new As8086Lexer(CharStreams.fromPath(file, StandardCharsets.UTF_8));
        lexer.removeErrorListeners();
        lexer.addErrorListener(errors);
        CommonTokenStream parentTokens = tokens;
        tokens = new CommonTokenStream(lexer);
        try {
            As8086Parser parser = new As8086Parser(tokens);
            parser.removeErrorListeners();
            parser.addErrorListener(errors);
            ProgramContext program = parser.program();
            if (parser.getNumberOfSyntaxErrors() == 0) {
                visit(program);
            } else {
                ended = true;
            }
            return program.start;
        } finally {
            tokens = parentTokens;
        }
    }

    public static final class SourceProgram {
        public final Token firstToken;
        final List<SourceItem> items;

        private SourceProgram(Token firstToken, List<SourceItem> items) {
            this.firstToken = firstToken;
            this.items = items;
        }
    }

    static final class SourceItem {
        final TopLevelContext tree;
        final CommonTokenStream tokens;

        private SourceItem(TopLevelContext tree, CommonTokenStream tokens) {
            this.tree = tree;
            this.tokens = tokens;
        }
    }
}
