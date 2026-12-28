/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.TokenType;
import net.emustudio.emulib.plugin.compiler.antlr.AntlrLexer;
import net.emustudio.plugins.compiler.asZ80.visitors.SourceAssembler;
import net.emustudio.plugins.compiler.asm.AssemblerCompiler;
import net.emustudio.plugins.compiler.asm.AssemblyResult;
import org.antlr.v4.runtime.Vocabulary;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Zilog Z80 assembler.
 */
public class AssemblerZ80 extends AssemblerCompiler {
    static final Map<Integer, TokenType> TOKEN_TYPES = createTokenTypes();

    public AssemblerZ80(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    protected AssemblyResult assemble(Path source, List<Path> includePaths, boolean prl) throws IOException {
        return new SourceAssembler(includePaths, prl).assemble(source);
    }

    @Override
    public LexicalAnalyzer createLexer() {
        return new AntlrLexer(new AsZ80Lexer(null), TOKEN_TYPES);
    }

    private static Map<Integer, TokenType> createTokenTypes() {
        Map<Integer, TokenType> types = new HashMap<>();
        Vocabulary vocabulary = AsZ80Lexer.VOCABULARY;
        for (int type = 1; type <= vocabulary.getMaxTokenType(); type++) {
            String name = vocabulary.getSymbolicName(type);
            if (name == null) {
                continue;
            }
            if (name.startsWith("OPCODE_") || name.startsWith("COND_") || name.startsWith("IM_")) {
                types.put(type, TokenType.RESERVED);
            } else if (name.startsWith("PREP_")) {
                types.put(type, TokenType.PREPROCESSOR);
            } else if (name.startsWith("REG_")) {
                types.put(type, TokenType.REGISTER);
            } else if (name.startsWith("SEP_")) {
                types.put(type, TokenType.SEPARATOR);
            } else if (name.startsWith("OP_")) {
                types.put(type, TokenType.OPERATOR);
            } else if (name.startsWith("LIT_")) {
                types.put(type, TokenType.LITERAL);
            } else if (name.startsWith("ERROR")) {
                types.put(type, TokenType.ERROR);
            }
        }
        types.put(AsZ80Lexer.COMMENT, TokenType.COMMENT);
        types.put(AsZ80Lexer.COMMENT2, TokenType.COMMENT);
        types.put(AsZ80Lexer.WS, TokenType.WHITESPACE);
        types.put(AsZ80Lexer.EOL, TokenType.WHITESPACE);
        types.put(AsZ80Lexer.COND_WS, TokenType.WHITESPACE);
        types.put(AsZ80Lexer.IM_WS, TokenType.WHITESPACE);
        types.put(AsZ80Lexer.ID_IDENTIFIER, TokenType.IDENTIFIER);
        types.put(AsZ80Lexer.ID_LABEL, TokenType.LABEL);
        types.put(AsZ80Lexer.INCLUDE_PATH, TokenType.INCLUDE_PATH);
        types.put(AsZ80Lexer.BINARY_QUOTED, TokenType.LITERAL);
        types.put(AsZ80Lexer.BINARY_ANGLE, TokenType.LITERAL);
        types.put(AsZ80Lexer.BINARY_BARE, TokenType.LITERAL);
        types.put(AsZ80Lexer.BINARY_WS, TokenType.WHITESPACE);
        return types;
    }
}
