/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080;

import net.emustudio.emulib.plugin.compiler.SourceToken;
import net.emustudio.emulib.plugin.compiler.Token;
import org.antlr.v4.runtime.*;
import org.antlr.v4.runtime.tree.*;
import java.util.*;

/** Source analysis shared by the two assembler grammars. */
public final class SourceAnalysis {
    private SourceAnalysis() { }

    public static List<Token> analyze(Parser parser, ParserRuleContext root, int[] tokenMap) {
        if (parser.getNumberOfSyntaxErrors() > 0) throw new IllegalArgumentException("Fix source syntax errors before analysis");
        Map<Integer, Token> metadata = new HashMap<>();
        walk(parser, root, metadata);
        CommonTokenStream stream = (CommonTokenStream) parser.getInputStream(); stream.fill();
        List<Token> result = new ArrayList<>();
        for (org.antlr.v4.runtime.Token token : stream.getTokens()) {
            int type = token.getType() == org.antlr.v4.runtime.Token.EOF ? Token.EOF : tokenMap[token.getType()];
            result.add(metadata.getOrDefault(token.getStartIndex(), new SourceToken(type, token.getStartIndex(), token.getText())));
        }
        return result;
    }

    private static void walk(Parser parser, ParseTree tree, Map<Integer, Token> result) {
        String context = tree.getClass().getSimpleName();
        if (context.equals("PseudoMacroDefContext")) {
            org.antlr.v4.runtime.Token name = firstIdentifier(parser, tree);
            if (name == null) return;
            putDefinition(result, name);
            for (int i = 1; i < tree.getChildCount(); i++) {
                ParseTree child = tree.getChild(i);
                if (child.getClass().getSimpleName().equals("RMacroParametersContext")) {
                    parameters(parser, child, result);
                } else walk(parser, child, result);
            }
            return;
        }
        if (context.equals("PseudoIncludeContext")) {
            for (int i = 0; i < tree.getChildCount(); i++) {
                ParseTree child = tree.getChild(i);
                if (child instanceof TerminalNode) {
                    org.antlr.v4.runtime.Token token = ((TerminalNode) child).getSymbol();
                    String kind = parser.getVocabulary().getSymbolicName(token.getType());
                    if (kind != null && kind.startsWith("LIT_STRING")) {
                        String text = token.getText();
                        result.put(token.getStartIndex(), new SourceToken(Token.INCLUDE_PATH, token.getStartIndex(), text,
                                null, text.substring(1, text.length() - 1)));
                    }
                }
            }
            return;
        }
        if (context.equals("PseudoEquContext") || context.equals("PseudoVarContext")) {
            org.antlr.v4.runtime.Token declared = firstIdentifier(parser, tree);
            if (declared != null) putDefinition(result, declared);
        }
        for (int i = 0; i < tree.getChildCount(); i++) {
            ParseTree child = tree.getChild(i);
            if (child instanceof TerminalNode) {
                org.antlr.v4.runtime.Token token = ((TerminalNode) child).getSymbol();
                if ("ID_LABEL".equals(parser.getVocabulary().getSymbolicName(token.getType()))) {
                    putDefinition(result, token);
                }
            } else walk(parser, child, result);
        }
    }
    private static void parameters(Parser parser, ParseTree tree, Map<Integer, Token> result) {
        for (int i = 0; i < tree.getChildCount(); i++) {
            ParseTree child = tree.getChild(i);
            if (child instanceof TerminalNode) {
                org.antlr.v4.runtime.Token token = ((TerminalNode) child).getSymbol();
                if ("ID_IDENTIFIER".equals(parser.getVocabulary().getSymbolicName(token.getType()))) putDefinition(result, token);
            }
        }
    }
    private static org.antlr.v4.runtime.Token firstIdentifier(Parser parser, ParseTree tree) {
        for (int i = 0; i < tree.getChildCount(); i++) {
            if (tree.getChild(i) instanceof TerminalNode) {
                org.antlr.v4.runtime.Token token = ((TerminalNode) tree.getChild(i)).getSymbol();
                if ("ID_IDENTIFIER".equals(parser.getVocabulary().getSymbolicName(token.getType()))) return token;
            }
        }
        return null;
    }
    private static void putDefinition(Map<Integer, Token> result, org.antlr.v4.runtime.Token token) {
        String name = token.getText();
        if (name.endsWith(":")) name = name.substring(0, name.length() - 1);
        result.put(token.getStartIndex(), new SourceToken(Token.SYMBOL_DEFINITION, token.getStartIndex(), token.getText(), name, null));
    }
}
