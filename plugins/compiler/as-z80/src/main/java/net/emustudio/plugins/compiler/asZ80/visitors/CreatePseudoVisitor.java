/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.visitors;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asZ80.AsZ80Parser.*;
import net.emustudio.plugins.compiler.asZ80.AsZ80ParserBaseVisitor;
import net.emustudio.plugins.compiler.asZ80.ast.Node;
import net.emustudio.plugins.compiler.asZ80.ast.expr.ExprId;
import net.emustudio.plugins.compiler.asZ80.ast.expr.ExprString;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.*;
import net.emustudio.plugins.compiler.asm.SaveRequest;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.misc.Interval;
import org.antlr.v4.runtime.tree.TerminalNode;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static net.emustudio.plugins.compiler.asZ80.AsZ80Parser.PREP_DISP;

public class CreatePseudoVisitor extends AsZ80ParserBaseVisitor<Node> {
    private final Path sourceFileName;

    public CreatePseudoVisitor(Path sourceFileName) {
        this.sourceFileName = Objects.requireNonNull(sourceFileName);
    }

    @Override
    public Node visitPseudoOrg(PseudoOrgContext ctx) {
        Token start = ctx.getStart();
        SourceCodePosition position = Node.positionFromToken(sourceFileName, start);
        PseudoOrg.Kind kind = start.getType() == PREP_DISP ? PseudoOrg.Kind.DISP : PseudoOrg.Kind.ORG;
        Node pseudo = new PseudoOrg(position, kind).setSizeBytes(2);
        pseudo.addChild(exprVisitor().visit(ctx.expr).setSizeBytes(2));
        return pseudo;
    }

    @Override
    public Node visitPseudoEnt(PseudoEntContext ctx) {
        return new PseudoOrg(Node.positionFromToken(sourceFileName, ctx.getStart()), PseudoOrg.Kind.ENT);
    }

    @Override
    public Node visitPseudoEqu(PseudoEquContext ctx) {
        PseudoEqu pseudo = new PseudoEqu(sourceFileName, ctx.id);
        pseudo.addChild(exprVisitor().visit(ctx.expr));
        return pseudo;
    }

    @Override
    public Node visitPseudoVar(PseudoVarContext ctx) {
        PseudoVar pseudo = new PseudoVar(sourceFileName, ctx.id);
        pseudo.addChild(exprVisitor().visit(ctx.expr));
        return pseudo;
    }

    @Override
    public Node visitPseudoIf(PseudoIfContext ctx) {
        Token start = ctx.getStart();

        PseudoIf pseudo = new PseudoIf(new SourceCodePosition(sourceFileName, start.getLine(), start.getCharPositionInLine()));
        Node expr = exprVisitor().visit(ctx.expr);
        PseudoIfExpression ifExpr = new PseudoIfExpression(expr.position);
        ifExpr.addChild(expr);
        pseudo.addChild(ifExpr);
        for (RLineContext line : ctx.rLine()) {
            Node lineNode = lineVisitor().visitRLine(line);
            if (lineNode != null) {
                pseudo.addChild(lineNode);
            }
        }
        return pseudo;
    }

    @Override
    public Node visitPseudoMacroDef(PseudoMacroDefContext ctx) {
        PseudoMacroDef pseudo = new PseudoMacroDef(sourceFileName, ctx.id);

        if (ctx.params != null) {
            for (TerminalNode next : ctx.params.ID_IDENTIFIER()) {
                Token symbol = next.getSymbol();
                PseudoMacroParameter parameter = new PseudoMacroParameter(new SourceCodePosition(sourceFileName, symbol.getLine(), symbol.getCharPositionInLine()));
                parameter.addChild(new ExprId(sourceFileName, next.getSymbol()));
                pseudo.addChild(parameter);
            }
        }
        for (RLineContext line : ctx.rLine()) {
            Node lineNode = lineVisitor().visitRLine(line);
            if (lineNode != null) {
                pseudo.addChild(lineNode);
            }
        }
        return pseudo;
    }

    @Override
    public Node visitPseudoMacroCall(PseudoMacroCallContext ctx) {
        PseudoMacroCall pseudo = new PseudoMacroCall(sourceFileName, ctx.id);

        if (ctx.args != null) {
            for (RExpressionContext next : ctx.args.rExpression()) {
                Token start = next.getStart();
                PseudoMacroArgument argument = new PseudoMacroArgument(new SourceCodePosition(sourceFileName, start.getLine(), start.getCharPositionInLine()));
                pseudo.addChild(argument.addChild(exprVisitor().visit(next)));
            }
        }
        return pseudo;
    }

    @Override
    public Node visitPseudoInclude(PseudoIncludeContext ctx) {
        return new PseudoInclude(sourceFileName, ctx.filename);
    }

    @Override
    public Node visitPseudoSave(PseudoSaveContext ctx) {
        SourceCodePosition position = Node.positionFromToken(sourceFileName, ctx.getStart());
        String filename = new ExprString(sourceFileName, ctx.filename).string;
        List<Node> operands = new ArrayList<>();
        CreateExprVisitor expressions = exprVisitor();
        ctx.rExpression().forEach(expression -> operands.add(expressions.visit(expression)));
        String format = ctx.format.getText();
        String block = null;
        if ("tap".equalsIgnoreCase(format)) {
            Node type = operands.remove(0);
            if (!(type instanceof ExprId)) {
                throw new CompileException("Expected a SAVE TAP block type", type.position);
            }
            block = ((ExprId) type).id;
        }
        SaveRequest.Kind kind = SaveRequest.Kind.parse(format, block, position);
        String tapeName = null;
        if (kind.hasHeader()) {
            if (operands.isEmpty() || !(operands.get(0) instanceof ExprString)) {
                throw new CompileException("Expected a quoted tape header name", position);
            }
            tapeName = ((ExprString) operands.remove(0)).string;
        }
        kind.checkOperandCount(operands.size(), position);
        Node save = new PseudoSave(position, kind, filename, tapeName);
        operands.forEach(save::addChild);
        return save;
    }

    @Override
    public Node visitPseudoAssert(PseudoAssertContext ctx) {
        String message = "Assertion failed";
        if (ctx.comma != null) {
            String detail = ctx.comma.getInputStream().getText(
                    Interval.of(ctx.comma.getStopIndex() + 1, ctx.getStop().getStopIndex())).strip();
            if (!detail.isEmpty()) {
                message += ": " + detail;
            }
        }
        return new PseudoAssert(Node.positionFromToken(sourceFileName, ctx.getStart()), message)
                .addChild(exprVisitor().visit(ctx.expr));
    }

    @Override
    public Node visitPseudoRepeat(PseudoRepeatContext ctx) {
        PseudoRepeat repeat = new PseudoRepeat(Node.positionFromToken(sourceFileName, ctx.getStart()),
                ctx.counter == null ? null : ctx.counter.getText());
        repeat.addChild(exprVisitor().visit(ctx.count));
        CreateLineVisitor visitor = lineVisitor();
        for (RLineContext line : ctx.rLine()) {
            Node statement = visitor.visitRLine(line);
            if (statement != null) {
                repeat.addChild(statement);
            }
        }
        return repeat;
    }

    private CreateExprVisitor exprVisitor() {
        return CreateVisitors.expr(sourceFileName);
    }

    private CreateLineVisitor lineVisitor() {
        return CreateVisitors.line(sourceFileName);
    }
}
