/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080;

import net.emustudio.plugins.compiler.asm.AsmParser;
import net.emustudio.plugins.compiler.asm.AsmParserBaseVisitor;
import net.emustudio.plugins.compiler.asm.ast.Node;
import net.emustudio.plugins.compiler.asm.visitors.CreateExprVisitor;

import java.nio.file.Path;
import java.util.Objects;

public class CreateInstrVisitor extends AsmParserBaseVisitor<Node> {
    private final Path sourceFileName;
    private final CreateExprVisitor expressions;

    public CreateInstrVisitor(Path sourceFileName) {
        this.sourceFileName = Objects.requireNonNull(sourceFileName);
        this.expressions = new CreateExprVisitor(sourceFileName);
    }

    @Override
    public Node visitInstrNoArgs(AsmParser.InstrNoArgsContext ctx) {
        return new InstrNoArgs(sourceFileName, ctx.opcode);
    }

    @Override
    public Node visitInstrReg(AsmParser.InstrRegContext ctx) {
        return new InstrReg(sourceFileName, ctx.opcode, ctx.reg.getStart());
    }

    @Override
    public Node visitInstrRegReg(AsmParser.InstrRegRegContext ctx) {
        return new InstrRegReg(sourceFileName, ctx.opcode, ctx.dst.getStart(), ctx.src.getStart());
    }

    @Override
    public Node visitInstrRegPair(AsmParser.InstrRegPairContext ctx) {
        return new InstrRegPair(sourceFileName, ctx.opcode, ctx.regpair);
    }

    @Override
    public Node visitInstrRegPairExpr(AsmParser.InstrRegPairExprContext ctx) {
        InstrRegPairExpr instr = new InstrRegPairExpr(sourceFileName, ctx.opcode, ctx.regpair);
        instr.addChild(expressions.visit(ctx.expr));
        return instr;
    }

    @Override
    public Node visitInstrRegExpr(AsmParser.InstrRegExprContext ctx) {
        InstrRegExpr instr = new InstrRegExpr(sourceFileName, ctx.opcode, ctx.reg.getStart());
        instr.addChild(expressions.visit(ctx.expr));
        return instr;
    }

    @Override
    public Node visitInstrExpr(AsmParser.InstrExprContext ctx) {
        InstrExpr instr = new InstrExpr(sourceFileName, ctx.opcode);
        instr.addChild(expressions.visit(ctx.expr));
        return instr;
    }

    @Override
    public Node visitInstr8bitExpr(AsmParser.Instr8bitExprContext ctx) {
        InstrExpr instr = new InstrExpr(sourceFileName, ctx.opcode);
        instr.addChild(expressions.visit(ctx.expr));
        return instr;
    }}
