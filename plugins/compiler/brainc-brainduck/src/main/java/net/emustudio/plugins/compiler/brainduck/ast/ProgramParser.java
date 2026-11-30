/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.brainduck.ast;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.brainduck.BraincParser;
import net.emustudio.plugins.compiler.brainduck.BraincParserBaseVisitor;
import org.antlr.v4.runtime.Token;

public class ProgramParser extends BraincParserBaseVisitor<Program> {
    private final Program program = new Program();
    private final String fileName;

    public ProgramParser(String fileName) {
        this.fileName = fileName;
    }

    public Program getProgram() {
        return program;
    }

    @Override
    public Program visitStatement(BraincParser.StatementContext ctx) {
        Token token = ctx.instr;
        if (token != null) {
            SourceCodePosition position = new SourceCodePosition(token.getLine(), token.getCharPositionInLine(), fileName);
            program.add(new Instruction(token.getType(), position));
        }
        return program;
    }
}
