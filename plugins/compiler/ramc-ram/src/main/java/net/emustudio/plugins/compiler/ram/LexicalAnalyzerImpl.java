/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.ram;

import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.compiler.antlr.AntlrLexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.antlr.CharArrayCharStream;

import static net.emustudio.plugins.compiler.ram.RAMLexer.*;

public class LexicalAnalyzerImpl extends AntlrLexicalAnalyzer {
    public static final int[] tokenMap = new int[ERROR + 1];

    static {
        tokenMap[COMMENT] = Token.COMMENT;
        tokenMap[COMMENT2] = Token.COMMENT;
        tokenMap[EOL] = Token.WHITESPACE;
        tokenMap[WS] = Token.WHITESPACE;
        tokenMap[OPCODE_READ] = Token.RESERVED;
        tokenMap[OPCODE_WRITE] = Token.RESERVED;
        tokenMap[OPCODE_LOAD] = Token.RESERVED;
        tokenMap[OPCODE_STORE] = Token.RESERVED;
        tokenMap[OPCODE_ADD] = Token.RESERVED;
        tokenMap[OPCODE_HALT] = Token.RESERVED;
        tokenMap[OPCODE_DIV] = Token.RESERVED;
        tokenMap[OPCODE_MUL] = Token.RESERVED;
        tokenMap[OPCODE_SUB] = Token.RESERVED;
        tokenMap[OPCODE_JMP] = Token.RESERVED;
        tokenMap[OPCODE_JGTZ] = Token.RESERVED;
        tokenMap[OPCODE_JZ] = Token.RESERVED;

        tokenMap[PREP_INPUT] = Token.PREPROCESSOR;

        tokenMap[OP_CONSTANT] = Token.OPERATOR;
        tokenMap[OP_INDIRECT] = Token.OPERATOR;

        tokenMap[LIT_NUMBER] = Token.LITERAL;
        tokenMap[LIT_HEXNUMBER_1] = Token.LITERAL;
        tokenMap[LIT_HEXNUMBER_2] = Token.LITERAL;
        tokenMap[LIT_OCTNUMBER] = Token.LITERAL;
        tokenMap[LIT_BINNUMBER] = Token.LITERAL;
        tokenMap[LIT_STRING_1] = Token.LITERAL;
        tokenMap[LIT_STRING_2] = Token.LITERAL;

        tokenMap[ID_IDENTIFIER] = Token.IDENTIFIER;
        tokenMap[ID_LABEL] = Token.LABEL;

        tokenMap[ERROR] = Token.ERROR;
    }

    public LexicalAnalyzerImpl(RAMLexer lexer) {
        super(lexer, tokenMap, ";");
    }

    @Override
    public java.util.List<Token> analyze(String source) {
        char[] sourceChars = source.toCharArray();
        RAMLexer editingLexer = new RAMLexer(new CharArrayCharStream(sourceChars, 0, sourceChars.length));
        editingLexer.removeErrorListeners();
        RAMParser parser = new RAMParser(new org.antlr.v4.runtime.CommonTokenStream(editingLexer));
        parser.removeErrorListeners(); parser.rStart();
        if (parser.getNumberOfSyntaxErrors() > 0) throw new IllegalArgumentException("Fix source syntax errors before analysis");
        reset(sourceChars, 0, sourceChars.length);
        java.util.List<Token> result = new java.util.ArrayList<>();
        while (hasNext()) {
            Token token = next();
            if (token.getType() == Token.LABEL) {
                String text = token.getText();
                result.add(new net.emustudio.emulib.plugin.compiler.SourceToken(Token.SYMBOL_DEFINITION,
                        token.getOffset(), text, text.substring(0, text.length() - 1), null));
            } else {
                result.add(new net.emustudio.emulib.plugin.compiler.SourceToken(token.getType(), token.getOffset(), token.getText()));
            }
        }
        return result;
    }
}
