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
package net.emustudio.plugins.compiler.brainduck.ast;

import net.emustudio.plugins.compiler.brainduck.BraincParser;
import net.emustudio.plugins.compiler.brainduck.BraincParserBaseVisitor;

public class ProgramParser extends BraincParserBaseVisitor<Program> {
    private final Program program = new Program();

    public Program getProgram() {
        return program;
    }

    @Override
    public Program visitStatement(BraincParser.StatementContext ctx) {
        if (ctx.instr != null) {
            program.add(new Instruction(ctx.instr.getType(), ctx.instr.getLine(), ctx.instr.getCharPositionInLine()));
        }
        return program;
    }
}
