/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086;

import net.emustudio.emulib.plugin.compiler.Compiler.IncludeReference;
import net.emustudio.emulib.plugin.compiler.IncludePaths;
import net.emustudio.emulib.plugin.compiler.SourceToken;
import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.compiler.antlr.CharArrayCharStream;
import org.antlr.v4.runtime.CommonTokenStream;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static net.emustudio.plugins.compiler.as8086.visitors.ExpandIncludesVisitor.includeFilename;

/**
 * Marks declarations and include paths for source navigation. Editor offsets use UTF-16 indices, while compile
 * diagnostics use code-point columns. A colon-terminated label forms one editor token for debugger navigation.
 */
final class SourceAnalysis extends As8086BaseVisitor<Void> {
    private final Map<Integer, Integer> declarations = new HashMap<>();
    private final Map<Integer, Token> includes = new LinkedHashMap<>();

    /**
     * Parses a source snapshot and classifies its tokens, including whitespace and comments.
     * @param source editor snapshot
     * @param types mapping from grammar tokens to editor token types
     * @return immutable tokens in source order
     * @throws IllegalArgumentException if the syntax is incomplete or invalid
     */
    static List<Token> analyze(String source, int[] types) {
        As8086Parser parser = createParser(source);
        CommonTokenStream stream = (CommonTokenStream) parser.getInputStream();
        As8086Parser.ProgramContext program = parser.program();
        if (parser.getNumberOfSyntaxErrors() != 0) throw new IllegalArgumentException("Fix source syntax errors before analysis");

        SourceAnalysis analysis = new SourceAnalysis();
        analysis.visit(program);
        List<Token> tokens = new ArrayList<>();
        for (int i = 0; i < stream.size(); i++) {
            org.antlr.v4.runtime.Token token = stream.get(i);
            int offset = token.getStartIndex();
            Integer end = analysis.declarations.get(i);
            Token include = analysis.includes.get(i);
            if (end != null) {
                String text = source.substring(offset, stream.get(end).getStopIndex() + 1);
                tokens.add(new SourceToken(Token.SYMBOL_DEFINITION, offset, text, token.getText(), null));
                i = end;
            } else if (include != null) {
                tokens.add(include);
            } else {
                int type = token.getType() == As8086Lexer.EOF ? Token.EOF : types[token.getType()];
                tokens.add(new SourceToken(type, offset, token.getText()));
            }
        }
        return List.copyOf(tokens);
    }

    static List<IncludeReference> findIncludes(Path sourceFile, String source) {
        SourceAnalysis analysis = new SourceAnalysis();
        analysis.visit(createParser(source).program());
        List<IncludeReference> references = new ArrayList<>();
        for (Token token : analysis.includes.values()) {
            String filename = token.getReferencedFile();
            if (filename.isEmpty()) continue;
            String text = token.getText();
            int quoteWidth = text.charAt(0) == '\'' || text.charAt(0) == '"' ? 1 : 0;
            try {
                references.add(new IncludeReference(token.getOffset() + quoteWidth,
                        token.getOffset() + text.length() - quoteWidth, IncludePaths.resolve(sourceFile, filename)));
            } catch (InvalidPathException ignored) {
                // In-progress edits can contain a filename that the filesystem cannot represent.
            }
        }
        return List.copyOf(references);
    }

    private static As8086Parser createParser(String source) {
        char[] characters = source.toCharArray();
        As8086Lexer lexer = new As8086Lexer(new CharArrayCharStream(characters, 0, characters.length));
        lexer.removeErrorListeners();
        As8086Parser parser = new As8086Parser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        return parser;
    }

    @Override
    public Void visitIncludeDirective(As8086Parser.IncludeDirectiveContext context) {
        org.antlr.v4.runtime.Token filename = context.filename;
        if (filename != null && filename.getTokenIndex() >= 0) {
            includes.put(filename.getTokenIndex(), new SourceToken(Token.INCLUDE_PATH, filename.getStartIndex(),
                    filename.getText(), null, includeFilename(filename)));
        }
        return null;
    }

    /**
     * Records the label's name and colon as one declaration span.
     * @param context parsed label
     * @return no result
     */
    @Override
    public Void visitLabel(As8086Parser.LabelContext context) {
        declarations.put(context.ID().getSymbol().getTokenIndex(), context.COLON().getSymbol().getTokenIndex());
        return null;
    }

    /**
     * Marks a macro's name and parameters as declarations in the editor.
     * @param context parsed macro definition
     * @return no result
     */
    @Override
    public Void visitMacroDefinition(As8086Parser.MacroDefinitionContext context) {
        define(context.ID());
        if (context.macroNames() != null) context.macroNames().ID().forEach(this::define);
        return null;
    }

    /**
     * Records the identifier introduced by a data declaration or {@code EQU}.
     * @param context parsed statement
     * @return no result
     */
    @Override
    public Void visitStatement(As8086Parser.StatementContext context) {
        if (context.ID() != null) define(context.ID());
        return null;
    }

    private void define(org.antlr.v4.runtime.tree.TerminalNode name) {
        int token = name.getSymbol().getTokenIndex();
        declarations.put(token, token);
    }
}
