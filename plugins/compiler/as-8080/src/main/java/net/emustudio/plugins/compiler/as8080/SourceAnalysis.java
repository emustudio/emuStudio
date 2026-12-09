/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080;

import net.emustudio.emulib.plugin.compiler.Compiler.IncludeReference;
import net.emustudio.emulib.plugin.compiler.IncludePaths;
import net.emustudio.emulib.plugin.compiler.SourceToken;
import net.emustudio.emulib.plugin.compiler.Token;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.tree.TerminalNode;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static net.emustudio.plugins.compiler.as8080.As8080Parser.*;

/** Source analysis for the 8080 assembler grammar. */
final class SourceAnalysis extends As8080ParserBaseVisitor<Void> {
    private final Map<Integer, Token> metadata = new LinkedHashMap<>();

    private SourceAnalysis() { }

    static List<Token> analyze(As8080Parser parser, int[] tokenMap) {
        RStartContext root = parser.rStart();
        if (parser.getNumberOfSyntaxErrors() > 0) throw new IllegalArgumentException("Fix source syntax errors before analysis");
        SourceAnalysis analysis = new SourceAnalysis();
        analysis.visit(root);

        CommonTokenStream stream = (CommonTokenStream) parser.getInputStream();
        stream.fill();
        List<Token> result = new ArrayList<>();
        for (org.antlr.v4.runtime.Token token : stream.getTokens()) {
            int offset = token.getStartIndex();
            int type = token.getType() == EOF ? Token.EOF : tokenMap[token.getType()];
            result.add(analysis.metadata.getOrDefault(offset, new SourceToken(type, offset, token.getText())));
        }
        return result;
    }

    static List<IncludeReference> findIncludes(As8080Parser parser, Path sourceFile) {
        SourceAnalysis analysis = new SourceAnalysis();
        analysis.visit(parser.rStart());
        List<IncludeReference> references = new ArrayList<>();
        for (Token token : analysis.metadata.values()) {
            String filename = token.getReferencedFile();
            if (filename == null || filename.isEmpty()) continue;
            try {
                int start = token.getOffset() + 1;
                references.add(new IncludeReference(start, start + filename.length(),
                        IncludePaths.resolve(sourceFile, filename)));
            } catch (InvalidPathException ignored) {
                // In-progress edits can contain a filename that the filesystem cannot represent.
            }
        }
        return List.copyOf(references);
    }

    @Override
    public Void visitRLine(RLineContext ctx) {
        if (ctx.label != null) define(ctx.label);
        return visitChildren(ctx);
    }

    @Override
    public Void visitPseudoEqu(PseudoEquContext ctx) {
        define(ctx.id);
        return visitChildren(ctx);
    }

    @Override
    public Void visitPseudoVar(PseudoVarContext ctx) {
        define(ctx.id);
        return visitChildren(ctx);
    }

    @Override
    public Void visitPseudoMacroDef(PseudoMacroDefContext ctx) {
        define(ctx.id);
        if (ctx.params != null) {
            for (TerminalNode param : ctx.params.ID_IDENTIFIER()) define(param.getSymbol());
        }
        return visitChildren(ctx);
    }

    @Override
    public Void visitPseudoRepeat(PseudoRepeatContext ctx) {
        define(ctx.counter);
        return visitChildren(ctx);
    }

    @Override
    public Void visitPseudoInclude(PseudoIncludeContext ctx) {
        if (ctx.filename == null || ctx.filename.getTokenIndex() < 0) return null;
        String text = ctx.filename.getText();
        int offset = ctx.filename.getStartIndex();
        metadata.put(offset, new SourceToken(Token.INCLUDE_PATH, offset, text, null, text.substring(1, text.length() - 1)));
        return null;
    }

    private void define(org.antlr.v4.runtime.Token token) {
        if (token == null || token.getTokenIndex() < 0) return;
        String text = token.getText();
        String name = text.endsWith(":") ? text.substring(0, text.length() - 1) : text;
        metadata.put(token.getStartIndex(), new SourceToken(Token.SYMBOL_DEFINITION, token.getStartIndex(), text, name, null));
    }
}
