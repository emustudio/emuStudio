/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080;

import net.emustudio.emulib.number.Numbers;
import org.antlr.v4.runtime.Token;

import java.util.Locale;
import java.util.Optional;

public class ParsingUtils {

    public static String parseLitString(Token token) {
        // LIT_STRING_1: '\'' ~[']* '\'';
        // LIT_STRING_2: '"' ~["]* '"';
        String text = token.getText();
        return text.substring(1, text.length() - 1);
    }

    /**
     * Parses a number literal: LIT_NUMBER, LIT_HEXNUMBER_1, LIT_HEXNUMBER_2, LIT_OCTNUMBER or LIT_BINNUMBER.
     *
     * @param token number token
     * @return value of the number
     * @throws NumberFormatException if the number does not fit in 32 bits
     */
    public static int parseLitNumber(Token token) {
        return Numbers.parseInt(token.getText());
    }

    /**
     * Parses a comment at the end of a line.
     *
     * @param ctx comment of the line, or null
     * @return comment text without the comment marks; empty if there is no comment, or it is blank
     */
    public static Optional<String> parseComment(As8080Parser.CommentContext ctx) {
        if (ctx == null) {
            return Optional.empty();
        }
        String text;
        if (ctx.COMMENT() != null) {
            text = ctx.COMMENT().getText();
            text = text.substring((text.startsWith("//") || text.startsWith("--")) ? 2 : 1);
        } else if (ctx.COMMENT2() != null) {
            text = ctx.COMMENT2().getText();
            text = text.substring(2, text.length() - 2);
        } else {
            return Optional.empty();
        }
        text = text.strip().replaceAll("\\s+", " ");
        return text.isEmpty() ? Optional.empty() : Optional.of(text);
    }

    public static String parseLabel(Token token) {
        String rawText = token.getText();
        return rawText.substring(0, rawText.length() - 1);
    }

    public static String normalizeId(String id) {
        return id.toLowerCase(Locale.ENGLISH);
    }
}
