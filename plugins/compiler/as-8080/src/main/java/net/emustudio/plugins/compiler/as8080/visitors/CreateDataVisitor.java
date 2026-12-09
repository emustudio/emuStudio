/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.visitors;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.As8080Parser;
import net.emustudio.plugins.compiler.as8080.As8080Parser.*;
import net.emustudio.plugins.compiler.as8080.As8080ParserBaseVisitor;
import net.emustudio.plugins.compiler.as8080.ast.Node;
import net.emustudio.plugins.compiler.as8080.ast.expr.ExprNumber;
import net.emustudio.plugins.compiler.as8080.ast.expr.ExprString;
import net.emustudio.plugins.compiler.as8080.ast.data.DataAlign;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDB;
import net.emustudio.plugins.compiler.as8080.ast.data.DataIncbin;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDS;
import net.emustudio.plugins.compiler.as8080.ast.data.DataDW;
import org.antlr.v4.runtime.Token;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

public class CreateDataVisitor extends As8080ParserBaseVisitor<Node> {
    private final String sourceFileName;

    public CreateDataVisitor(String sourceFileName) {
        this.sourceFileName = Objects.requireNonNull(sourceFileName);
    }

    @Override
    public Node visitDataDB(DataDBContext ctx) {
        Token start = ctx.getStart();
        DataDB db = new DataDB(new SourceCodePosition(start.getLine(), start.getCharPositionInLine(), sourceFileName));

        for (RDBdataContext next : ctx.rDBdata()) {
            if (next.expr != null) {
                db.addChild(exprVisitor().visit(next.expr));
            } else if (next.instr != null) {
                db.addChild(instrVisitor().visit(next.instr));
            }
        }
        return db;
    }

    @Override
    public Node visitDataDW(DataDWContext ctx) {
        Token start = ctx.getStart();
        DataDW dw = new DataDW(new SourceCodePosition(start.getLine(), start.getCharPositionInLine(), sourceFileName));

        for (RDWdataContext next : ctx.rDWdata()) {
            if (next.expr != null) {
                dw.addChild(exprVisitor().visit(next.expr));
            }
        }

        return dw;
    }

    @Override
    public Node visitDataDS(DataDSContext ctx) {
        Token start = ctx.getStart();
        DataDS ds = new DataDS(new SourceCodePosition(start.getLine(), start.getCharPositionInLine(), sourceFileName));
        ds.addChild(exprVisitor().visit(ctx.data));
        for (RDSInitializerContext operand : ctx.rDSInitializer()) {
            if (operand.expr == null) {
                for (RDSStringContext string : operand.rDSString()) {
                    ds.addChild(storageString(ds, string));
                }
            } else {
                ds.addChild(exprVisitor().visit(operand.expr));
            }
        }
        return ds;
    }

    @Override
    public Node visitDataAlign(DataAlignContext ctx) {
        DataAlign align = new DataAlign(Node.positionFromToken(sourceFileName, ctx.getStart()));
        align.addChild(ctx.boundary == null ? new ExprNumber(align.position, 4) : exprVisitor().visit(ctx.boundary));
        if (ctx.fill != null) {
            align.addChild(exprVisitor().visit(ctx.fill));
        }
        return align;
    }

    @Override
    public Node visitDataIncbin(DataIncbinContext ctx) {
        Token last = ctx.filename;
        StringBuilder filename = new StringBuilder(binaryPathPart(last));
        for (Token part : ctx.filenameParts) {
            filename.append(binaryPathPart(part));
            last = part;
        }
        DataIncbin include = new DataIncbin(Node.positionFromToken(sourceFileName, ctx.getStart()),
                filename.toString(), last.getType() == As8080Parser.BINARY_ANGLE);
        include.addChild(ctx.offset == null ? new ExprNumber(include.position, 0) : exprVisitor().visit(ctx.offset));
        if (ctx.length != null) {
            include.addChild(exprVisitor().visit(ctx.length));
        }
        return include;
    }

    private static String binaryPathPart(Token token) {
        return token.getType() == As8080Parser.BINARY_BARE ? token.getText() : stripDelimiters(token);
    }

    private ExprString storageString(DataDS storage, RDSStringContext operand) {
        SourceCodePosition position = Node.positionFromToken(sourceFileName, operand.text);
        int type = operand.text.getType();
        boolean hasSuffix = type == As8080Parser.LIT_DS_STRING_1 || type == As8080Parser.LIT_DS_STRING_2;
        String token = operand.text.getText();
        int end = token.length() - 1;
        String raw = token.substring(1, hasSuffix ? end - 1 : end);
        String binaryText = new String(raw.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
        StringBuilder bytes = new StringBuilder();
        if (type == As8080Parser.LIT_STRING_1 || type == As8080Parser.LIT_DS_STRING_1) {
            bytes.append(binaryText.replace("''", "'"));
        } else {
            for (int index = 0; index < binaryText.length(); index++) {
                char next = binaryText.charAt(index);
                if (next == '\\' && index + 1 < binaryText.length()) {
                    int escaped = escapedByte(binaryText.charAt(index + 1));
                    if (escaped >= 0) {
                        next = (char) escaped;
                        index++;
                    } else {
                        storage.addUnknownEscape(position);
                    }
                }
                bytes.append(next);
            }
        }
        if (hasSuffix) {
            char suffix = Character.toUpperCase(token.charAt(end));
            if (suffix != 'Z' && suffix != 'C') {
                throw new CompileException(position, "Invalid BLOCK string suffix");
            }
            if (suffix == 'Z') {
                bytes.append('\0');
            } else if (bytes.length() == 0) {
                throw new CompileException(position, "C suffix cannot patch an empty string");
            } else {
                int last = bytes.length() - 1;
                bytes.setCharAt(last, (char) (bytes.charAt(last) | 0x80));
            }
        }
        return new ExprString(position, bytes.toString());
    }

    private static int escapedByte(char value) {
        switch (Character.toLowerCase(value)) {
            case '\\': case '\'': case '"': case '?': return value;
            case '0': return 0;
            case 'a': return 7;
            case 'b': return 8;
            case 't': return 9;
            case 'n': return 10;
            case 'v': return 11;
            case 'f': return 12;
            case 'r': return 13;
            case 'e': return 27;
            case 'd': return 127;
            default: return -1;
        }
    }

    private static String stripDelimiters(Token token) {
        String text = token.getText();
        return text.substring(1, text.length() - 1);
    }

    private CreateExprVisitor exprVisitor() {
        return CreateVisitors.expr(sourceFileName);
    }
    private CreateInstrVisitor instrVisitor() {
        return CreateVisitors.instr(sourceFileName);
    }
}
