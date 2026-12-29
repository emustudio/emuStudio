/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.visitors;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.AsmParserBaseVisitor;
import net.emustudio.plugins.compiler.asm.ast.Node;
import net.emustudio.plugins.compiler.asm.ast.expr.*;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;
import java.util.Objects;

import static net.emustudio.plugins.compiler.asm.AsmParser.*;

public class CreateExprVisitor extends AsmParserBaseVisitor<Node> {
    private final Path sourceFileName;

    public CreateExprVisitor(Path sourceFileName) {
        this.sourceFileName = Objects.requireNonNull(sourceFileName);
    }

    @Override
    public Node visitExprOct(ExprOctContext ctx) {
        return new ExprNumber(sourceFileName, ctx.num);
    }

    @Override
    public Node visitExprHex1(ExprHex1Context ctx) {
        return new ExprNumber(sourceFileName, ctx.num);
    }

    @Override
    public Node visitExprHex2(ExprHex2Context ctx) {
        return new ExprNumber(sourceFileName, ctx.num);
    }

    @Override
    public Node visitExprDec(ExprDecContext ctx) {
        return new ExprNumber(sourceFileName, ctx.num);
    }

    @Override
    public Node visitExprBin(ExprBinContext ctx) {
        return new ExprNumber(sourceFileName, ctx.num);
    }

    @Override
    public Node visitExprId(ExprIdContext ctx) {
        return new ExprId(sourceFileName, ctx.id);
    }

    @Override
    public Node visitExprString(ExprStringContext ctx) {
        return new ExprString(sourceFileName, ctx.str);
    }

    @Override
    public Node visitExprUnary(ExprUnaryContext ctx) {
        Token token = ctx.unaryop;
        ExprUnary unary = new ExprUnary(
                new SourceCodePosition(sourceFileName, token.getLine(), token.getCharPositionInLine()),
                unaryOperator(token.getType())
        );
        unary.addChild(visit(ctx.expr));
        return unary;
    }

    @Override
    public Node visitExprInfix(ExprInfixContext ctx) {
        Token token = ctx.op;
        ExprInfix infix = new ExprInfix(
                new SourceCodePosition(sourceFileName, token.getLine(), token.getCharPositionInLine()),
                infixOperator(token.getType())
        );
        infix.addChild(visit(ctx.expr1));
        infix.addChild(visit(ctx.expr2));
        return infix;
    }

    @Override
    public Node visitExprParens(ExprParensContext ctx) {
        return visit(ctx.expr);
    }

    @Override
    public Node visitExprCurrentAddress(ExprCurrentAddressContext ctx) {
        Token start = ctx.getStart();
        return new ExprCurrentAddress(new SourceCodePosition(sourceFileName, start.getLine(), start.getCharPositionInLine()));
    }

    private UnaryOperator unaryOperator(int tokenType) {
        switch (tokenType) {
            case OP_ADD:
                return UnaryOperator.ADD;
            case OP_SUBTRACT:
                return UnaryOperator.SUBTRACT;
            case OP_NOT:
            case OP_NOT_2:
                return UnaryOperator.NOT;
            default:
                throw new IllegalArgumentException("Unknown unary operation: " + tokenType);
        }
    }

    private InfixOperator infixOperator(int tokenType) {
        switch (tokenType) {
            case OP_ADD:
                return InfixOperator.ADD;
            case OP_SUBTRACT:
                return InfixOperator.SUBTRACT;
            case OP_DIVIDE:
                return InfixOperator.DIVIDE;
            case OP_MULTIPLY:
                return InfixOperator.MULTIPLY;
            case OP_MOD:
            case OP_MOD_2:
                return InfixOperator.MOD;
            case OP_AND:
            case OP_AND_2:
                return InfixOperator.AND;
            case OP_OR:
            case OP_OR_2:
                return InfixOperator.OR;
            case OP_XOR:
            case OP_XOR_2:
                return InfixOperator.XOR;
            case OP_SHL:
            case OP_SHL_2:
                return InfixOperator.SHL;
            case OP_SHR:
            case OP_SHR_2:
                return InfixOperator.SHR;
            case OP_NOT_EQUAL:
                return InfixOperator.NOT_EQUAL;
            case OP_EQUAL_2:
            case OP_EQUAL:
                return InfixOperator.EQUAL;
            case OP_LT:
                return InfixOperator.LT;
            case OP_LTE:
                return InfixOperator.LTE;
            case OP_GT:
                return InfixOperator.GT;
            case OP_GTE:
                return InfixOperator.GTE;
            default:
                throw new IllegalArgumentException("Unknown infix operation: " + tokenType);
        }
    }
}
