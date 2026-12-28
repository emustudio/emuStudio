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
package net.emustudio.plugins.compiler.ssem.ast;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.ssem.SSEMParser;
import net.emustudio.plugins.compiler.ssem.SSEMParserBaseVisitor;
import org.antlr.v4.runtime.Token;

import java.nio.file.Path;
import java.util.Objects;

import static net.emustudio.plugins.compiler.ssem.CompilerChecks.checkLineOutOfBounds;

/**
 * Builds the program from the parse tree.
 */
public class ProgramParser extends SSEMParserBaseVisitor<Program> {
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

    @Override
    public Program visitLine(SSEMParser.LineContext ctx) {
        if (ctx.linenumber != null) {
            SourceCodePosition linePosition = position(ctx.linenumber);
            long lineNumber = parseNumber(ctx.linenumber);
            checkLineOutOfBounds(linePosition, lineNumber);
            int line = (int) lineNumber;

            if (ctx.command != null) {
                Token tokenInstr = ctx.command.instr;
                Token tokenOperand = ctx.command.operand;

                long operand = 0;
                if (tokenOperand != null) {
                    if (tokenInstr.getType() == SSEMParser.BNUM) {
                        operand = parseBinary(tokenOperand);
                    } else {
                        operand = parseNumber(tokenOperand);
                    }
                }

                int instrType = tokenInstr.getType();
                if (instrType == SSEMParser.START) {
                    program.setStartLine(line, linePosition);
                } else {
                    program.add(
                            line,
                            new Instruction(instrType, operand, position(tokenInstr), position(tokenOperand)),
                            linePosition
                    );
                }
            }
        }
        return program;
    }

    public Program getProgram() {
        return program;
    }

    private long parseBinary(Token token) {
        return parse(token, "0b" + token.getText());
    }

    private long parseNumber(Token token) {
        return parse(token, token.getText());
    }

    private long parse(Token token, String text) {
        try {
            return Numbers.parseLong(text);
        } catch (NumberFormatException e) {
            throw new CompileException("Could not parse number: " + token.getText(), position(token));
        }
    }

    private SourceCodePosition position(Token token) {
        if (token == null) {
            return null;
        }
        return new SourceCodePosition(source, token.getLine(), token.getCharPositionInLine());
    }
}
