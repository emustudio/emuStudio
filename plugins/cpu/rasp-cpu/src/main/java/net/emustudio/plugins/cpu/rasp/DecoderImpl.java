/* SPDX-FileCopyrightText: 2016-2017 Michal Šipoš
   SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.rasp;

import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.emustudio.plugins.memory.rasp.api.RaspInstruction;
import net.emustudio.plugins.memory.rasp.api.RaspLabel;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;
import net.jcip.annotations.ThreadSafe;

import java.util.Objects;
import java.util.Optional;

/**
 * Decodes an instruction: the operation code, and the operand in the next cell. A jump shows the label of its target if
 * there is one. The cells hold integers, not bytes, so the opcode is empty.
 */
@ThreadSafe
class DecoderImpl implements Decoder {
    private static final byte[] NO_BYTES = new byte[0];

    private final RaspMemoryContext memory;

    DecoderImpl(RaspMemoryContext memory) {
        this.memory = Objects.requireNonNull(memory);
    }

    @Override
    public DecodedInstruction decode(int address) throws InvalidInstructionException {
        int code = memory.peek(address);
        RaspInstruction instruction = RaspInstruction.fromCode(code).orElseThrow(
                () -> new InvalidInstructionException("No instruction has the code " + code));
        if (instruction.getLength() == 1) {
            return new DecodedInstruction(address, 1, instruction.format(0), NO_BYTES);
        }
        int operand = memory.peek(address + 1);
        String text = instruction.format(operand);
        if (instruction.getKind() == RaspInstruction.Kind.ADDRESS) {
            Optional<RaspLabel> label = memory.getLabel(operand);
            if (label.isPresent()) {
                text = instruction.getMnemonic() + " " + label.get().getName();
            }
        }
        return new DecodedInstruction(address, 2, text, NO_BYTES);
    }
}
