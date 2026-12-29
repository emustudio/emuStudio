/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080;

import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.ast.Instruction;

/**
 * Instruction with one byte before the operand.
 */
abstract class Instruction8080 extends Instruction {

    Instruction8080(SourceCodePosition position, int opcode) {
        super(position, opcode);
    }

    @Override
    public final int getFixedBytes() {
        return 1;
    }
}
