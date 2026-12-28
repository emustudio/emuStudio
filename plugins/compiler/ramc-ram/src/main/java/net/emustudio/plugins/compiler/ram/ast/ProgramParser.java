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
package net.emustudio.plugins.compiler.ram.ast;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.ram.RAMParser;
import net.emustudio.plugins.compiler.ram.RAMParserBaseVisitor;
import net.emustudio.plugins.memory.ram.api.RamInstruction;
import net.emustudio.plugins.memory.ram.api.RamValue;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Builds the program from the parse tree.
 */
public class ProgramParser extends RAMParserBaseVisitor<Program> {
    private static final Map<Integer, RamInstruction.Opcode> OPCODES = createOpcodes();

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
    public Program visitRLine(RAMParser.RLineContext ctx) {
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
    public Program visitRInstruction(RAMParser.RInstructionContext ctx) {
        RamInstruction.Opcode opcode = OPCODES.get(ctx.op.getType());
        SourceCodePosition position = position(ctx.op);
        if (ctx.id != null) {
            program.add(Instruction.jump(opcode, ctx.id.getText(), position, position(ctx.id)));
        } else if (opcode == RamInstruction.Opcode.HALT) {
            program.add(Instruction.of(RamInstruction.halt(), position));
        } else {
            Token operand = (ctx.v != null) ? ctx.v.v : ctx.n.n;
            try {
                program.add(Instruction.of(RamInstruction.of(opcode, direction(ctx.d), parseValue(operand)), position));
            } catch (IllegalArgumentException e) {
                throw new CompileException(e.getMessage(), position(operand));
            }
        }
        return program;
    }

    @Override
    public Program visitRInput(RAMParser.RInputContext ctx) {
        for (RAMParser.RValueContext value : ctx.rValue()) {
            program.addInput(parseValue(value.v));
        }
        return program;
    }

    private RamValue parseValue(Token token) {
        String text = token.getText();
        int type = token.getType();
        if (type == RAMParser.LIT_STRING_1 || type == RAMParser.LIT_STRING_2) {
            return RamValue.string(text.substring(1, text.length() - 1));
        }
        try {
            return RamValue.number(Numbers.parseInt(text));
        } catch (NumberFormatException e) {
            throw new CompileException("Could not parse number: " + text, position(token));
        }
    }

    private static RamInstruction.Direction direction(Token token) {
        if (token == null) {
            return RamInstruction.Direction.DIRECT;
        }
        return (token.getType() == RAMParser.OP_CONSTANT)
                ? RamInstruction.Direction.CONSTANT
                : RamInstruction.Direction.INDIRECT;
    }

    private SourceCodePosition position(Token token) {
        return new SourceCodePosition(source, token.getLine(), token.getCharPositionInLine());
    }

    private static Map<Integer, RamInstruction.Opcode> createOpcodes() {
        Map<Integer, RamInstruction.Opcode> opcodes = new HashMap<>();
        opcodes.put(RAMParser.OPCODE_READ, RamInstruction.Opcode.READ);
        opcodes.put(RAMParser.OPCODE_WRITE, RamInstruction.Opcode.WRITE);
        opcodes.put(RAMParser.OPCODE_LOAD, RamInstruction.Opcode.LOAD);
        opcodes.put(RAMParser.OPCODE_STORE, RamInstruction.Opcode.STORE);
        opcodes.put(RAMParser.OPCODE_ADD, RamInstruction.Opcode.ADD);
        opcodes.put(RAMParser.OPCODE_SUB, RamInstruction.Opcode.SUB);
        opcodes.put(RAMParser.OPCODE_MUL, RamInstruction.Opcode.MUL);
        opcodes.put(RAMParser.OPCODE_DIV, RamInstruction.Opcode.DIV);
        opcodes.put(RAMParser.OPCODE_JMP, RamInstruction.Opcode.JMP);
        opcodes.put(RAMParser.OPCODE_JZ, RamInstruction.Opcode.JZ);
        opcodes.put(RAMParser.OPCODE_JGTZ, RamInstruction.Opcode.JGTZ);
        opcodes.put(RAMParser.OPCODE_HALT, RamInstruction.Opcode.HALT);
        return opcodes;
    }
}
