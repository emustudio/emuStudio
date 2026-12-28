/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.compiler.rasp.ast;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.rasp.RASPParser;
import net.emustudio.plugins.compiler.rasp.RASPParserBaseVisitor;
import net.emustudio.plugins.memory.rasp.api.RaspInstruction;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Builds the program from the parse tree.
 */
public class ProgramParser extends RASPParserBaseVisitor<Program> {
    private static final Map<Integer, RaspInstruction> REGISTER_OPS = new HashMap<>();
    private static final Map<Integer, RaspInstruction> CONSTANT_OPS = new HashMap<>();
    private static final Map<Integer, RaspInstruction> JUMP_OPS = new HashMap<>();

    static {
        REGISTER_OPS.put(RASPParser.OPCODE_READ, RaspInstruction.READ);
        REGISTER_OPS.put(RASPParser.OPCODE_WRITE, RaspInstruction.WRITE);
        REGISTER_OPS.put(RASPParser.OPCODE_LOAD, RaspInstruction.LOAD);
        REGISTER_OPS.put(RASPParser.OPCODE_STORE, RaspInstruction.STORE);
        REGISTER_OPS.put(RASPParser.OPCODE_ADD, RaspInstruction.ADD);
        REGISTER_OPS.put(RASPParser.OPCODE_SUB, RaspInstruction.SUB);
        REGISTER_OPS.put(RASPParser.OPCODE_MUL, RaspInstruction.MUL);
        REGISTER_OPS.put(RASPParser.OPCODE_DIV, RaspInstruction.DIV);

        CONSTANT_OPS.put(RASPParser.OPCODE_WRITE, RaspInstruction.WRITE_CONSTANT);
        CONSTANT_OPS.put(RASPParser.OPCODE_LOAD, RaspInstruction.LOAD_CONSTANT);
        CONSTANT_OPS.put(RASPParser.OPCODE_ADD, RaspInstruction.ADD_CONSTANT);
        CONSTANT_OPS.put(RASPParser.OPCODE_SUB, RaspInstruction.SUB_CONSTANT);
        CONSTANT_OPS.put(RASPParser.OPCODE_MUL, RaspInstruction.MUL_CONSTANT);
        CONSTANT_OPS.put(RASPParser.OPCODE_DIV, RaspInstruction.DIV_CONSTANT);

        JUMP_OPS.put(RASPParser.OPCODE_JMP, RaspInstruction.JMP);
        JUMP_OPS.put(RASPParser.OPCODE_JZ, RaspInstruction.JZ);
        JUMP_OPS.put(RASPParser.OPCODE_JGTZ, RaspInstruction.JGTZ);
    }

    private final Program program = new Program();
    private final Path source;

    /**
     * Creates the parser.
     *
     * @param source source file, used in positions of errors
     */
    public ProgramParser(Path source) {
        this.source = Objects.requireNonNull(source);
    }

    public Program getProgram() {
        return program;
    }

    @Override
    public Program visitRLine(RASPParser.RLineContext ctx) {
        if (ctx.label != null) {
            String text = ctx.label.getText();
            program.addLabel(text.substring(0, text.length() - 1), position(ctx.label));
        }
        if (ctx.statement != null) {
            visitRStatement(ctx.statement);
        }
        return program;
    }

    @Override
    public Program visitROrg(RASPParser.ROrgContext ctx) {
        program.setOrigin(parseNumber(ctx.n.n), position(ctx.n.n));
        return program;
    }

    @Override
    public Program visitInstrRegister(RASPParser.InstrRegisterContext ctx) {
        Token token = ctx.n.n;
        int register = parseNumber(token);
        if (register < 0 || register >= RaspMemoryContext.SIZE) {
            throw new CompileException("Register number must be between 0 and " + (RaspMemoryContext.SIZE - 1) + ": "
                    + register, position(token));
        }
        add(REGISTER_OPS.get(ctx.op.getType()), register, ctx.op);
        return program;
    }

    @Override
    public Program visitInstrConstant(RASPParser.InstrConstantContext ctx) {
        add(CONSTANT_OPS.get(ctx.op.getType()), parseNumber(ctx.n.n), ctx.op);
        return program;
    }

    @Override
    public Program visitInstrJump(RASPParser.InstrJumpContext ctx) {
        program.add(Instruction.jump(
                JUMP_OPS.get(ctx.op.getType()), program.getAddress(), ctx.id.getText(), position(ctx.op), position(ctx.id)
        ));
        return program;
    }

    @Override
    public Program visitInstrNoOperand(RASPParser.InstrNoOperandContext ctx) {
        add(RaspInstruction.HALT, 0, ctx.op);
        return program;
    }

    @Override
    public Program visitRInput(RASPParser.RInputContext ctx) {
        for (RASPParser.RNumberContext number : ctx.rNumber()) {
            program.addInput(parseNumber(number.n));
        }
        return program;
    }

    private void add(RaspInstruction instruction, int operand, Token op) {
        program.add(Instruction.of(instruction, program.getAddress(), operand, position(op)));
    }

    private int parseNumber(Token token) {
        try {
            return Numbers.parseInt(token.getText());
        } catch (NumberFormatException e) {
            throw new CompileException("Could not parse number: " + token.getText(), position(token));
        }
    }

    private SourceCodePosition position(Token token) {
        return new SourceCodePosition(source, token.getLine(), token.getCharPositionInLine());
    }
}
