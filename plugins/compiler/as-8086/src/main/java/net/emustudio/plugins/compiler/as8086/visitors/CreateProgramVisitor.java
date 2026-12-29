/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.visitors;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8086.As8086BaseVisitor;
import net.emustudio.plugins.compiler.as8086.ast.*;
import net.emustudio.plugins.compiler.as8086.ast.Instruction.Distance;
import net.emustudio.plugins.compiler.as8086.ast.Instruction.Operand;
import net.emustudio.plugins.compiler.as8086.ast.Instruction.Register;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static net.emustudio.plugins.compiler.as8086.As8086Parser.*;
import static net.emustudio.plugins.compiler.as8086.visitors.CreateExprVisitor.position;
import static net.emustudio.plugins.compiler.as8086.visitors.CreateExprVisitor.upper;

/**
 * Converts ANTLR statements into the assembler AST. Declarations and emitted statements become
 * separate nodes in source order. Grammar-only directives such as {@code .8086} and
 * {@code .MODEL TINY} select the assembler's fixed target and add no nodes.
 */
public final class CreateProgramVisitor extends As8086BaseVisitor<Program> {
    private final CreateExprVisitor expressions = new CreateExprVisitor();
    private Program program;

    private static Register register(String name) {
        return Register.valueOf(upper(name));
    }

    private static int width(String name) {
        switch (upper(name)) {
            case "DB":
            case "BYTE":
                return 1;
            case "DW":
            case "WORD":
                return 2;
            case "DD":
            case "DWORD":
                return 4;
            default:
                throw new IllegalStateException("Unknown data width " + name);
        }
    }

    /**
     * Builds a translation unit from the expanded source lines through the first {@code END} directive.
     * A label on a line is visited before the statement on that line.
     *
     * @param firstToken first token of the source file
     * @param lines      parsed lines after macro expansion
     * @return the completed program AST
     */
    public Program createProgram(Token firstToken, List<LineContext> lines) {
        program = new Program(position(firstToken));
        for (LineContext line : lines) {
            for (LabelContext label : line.label()) {
                visit(label);
            }
            if (line.statement() != null) {
                visit(line.statement());
                if (line.statement().END() != null) {
                    break;
                }
            }
        }
        return program;
    }

    /**
     * Appends an untyped declaration at the current statement boundary.
     *
     * @param context parsed colon label
     * @return the program under construction
     */
    @Override
    public Program visitLabel(LabelContext context) {
        declare(context.ID(), 0, null);
        return program;
    }

    /**
     * Appends the AST nodes for a directive or dispatches to the instruction visitor.
     * A named data declaration introduces a symbol with its element width before its data node.
     *
     * @param context parsed statement
     * @return the program under construction
     */
    @Override
    public Program visitStatement(StatementContext context) {
        SourceCodePosition position = position(context.start);
        if (context.ORG() != null) {
            program.statements.add(new Directive.Origin(position, expressions.visit(context.expression())));
        } else if (context.EQU() != null) {
            declare(context.ID(), 0, expressions.visit(context.expression()));
        } else if (context.END() != null) {
            Expression entry = context.expression() == null ? null : expressions.visit(context.expression());
            program.statements.add(new Directive.End(position, entry));
        } else if (context.CODE() != null || context.DATA() != null) {
            program.statements.add(new Directive.Section(position, context.CODE() != null));
        } else if (context.EVEN() != null) {
            program.statements.add(new Directive.Even(position));
        } else if (context.ERRNZ() != null) {
            program.statements.add(new Directive.AssertZero(position, expressions.visit(context.expression())));
        } else if (context.dataWidth() != null) {
            int width = width(context.dataWidth().getText());
            if (context.ID() != null) {
                declare(context.ID(), width, null);
            }
            program.statements.add(new Directive.Data(position, width,
                    context.initializer().stream().map(this::initializer).collect(Collectors.toList())));
        } else if (context.instruction() != null) {
            visit(context.instruction());
        }
        return program;
    }

    /**
     * Captures a mnemonic, prefixes, and operands. Expressions remain symbolic until code generation.
     *
     * @param context parsed instruction
     * @return the program under construction
     */
    @Override
    public Program visitInstruction(InstructionContext context) {
        List<String> prefixes = context.prefix().stream()
                .map(prefix -> upper(prefix.start.getText())).collect(Collectors.toList());
        program.statements.add(new Instruction(position(context.start), upper(context.mnemonic().getText()),
                prefixes, context.operand().stream().map(this::operand).collect(Collectors.toList())));
        return program;
    }

    private void declare(TerminalNode name, int width, Expression constant) {
        program.statements.add(new Declaration(position(name.getSymbol()), name.getText(), width, constant));
    }

    private Directive.Initializer initializer(InitializerContext context) {
        Expression value = context.expression() == null ? null : expressions.visit(context.expression());
        return new Directive.Initializer(value,
                context.initializer().stream().map(this::initializer).collect(Collectors.toList()));
    }

    private Operand operand(OperandContext context) {
        int width = context.size() == null ? 0 : width(context.size().getText());
        Distance distance = context.distance() == null ? Distance.DEFAULT : Distance.valueOf(upper(context.distance().getText()));
        Register segment = context.SEGREG() == null ? null : register(context.SEGREG().getText());
        if (context.register() != null) {
            if (width != 0 || segment != null) {
                throw new CompileException("Register cannot have a size or segment override", position(context.start));
            }
            return new Operand(width, distance, null, register(context.register().getText()), null, null, null);
        }
        if (context.memory() != null) {
            return memory(context.memory(), width, distance, segment);
        }
        Expression expression = expressions.visit(context.expression(0));
        Expression farOffset = context.expression().size() == 2 ? expressions.visit(context.expression(1)) : null;
        if (farOffset != null && (width != 0 || segment != null)) {
            throw expression.error("Invalid segment:offset operand");
        }
        return new Operand(width, distance, segment, null, expression, farOffset, null);
    }

    private Operand memory(MemoryContext context, int width, Distance distance, Register segment) {
        List<Register> registers = new ArrayList<>();
        Expression displacement = context.expression() == null ? null : expressions.visit(context.expression());
        String operator = "+";
        for (int i = 0; i < context.address().getChildCount(); i++) {
            ParseTree child = context.address().getChild(i);
            if (child instanceof TerminalNode) {
                operator = child.getText();
            } else {
                AddressTermContext term = (AddressTermContext) child;
                SourceCodePosition position = position(term.start);
                if (term.register() != null) {
                    if (operator.equals("-")) {
                        throw new CompileException("Cannot subtract an address register", position);
                    }
                    registers.add(register(term.register().getText()));
                } else {
                    Expression value = expressions.visit(term.product());
                    if (displacement == null) {
                        displacement = operator.equals("-") ? new Expression.Unary(position, operator, value) : value;
                    } else {
                        displacement = new Expression.Binary(position, operator, displacement, value);
                    }
                }
            }
        }
        if (displacement == null) {
            displacement = new Expression.NumberLiteral(position(context.start), 0);
        }
        registers.sort(Register::compareTo);
        return new Operand(width, distance, segment, null, displacement, null, registers);
    }
}
