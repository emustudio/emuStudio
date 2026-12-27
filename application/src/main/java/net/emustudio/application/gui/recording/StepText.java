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
package net.emustudio.application.gui.recording;

import net.emustudio.application.recording.RecordingHeader;
import net.emustudio.application.recording.Step;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.cpu.CPU;

import java.util.ArrayList;
import java.util.List;

/**
 * Texts of recorded steps.
 */
final class StepText {

    private StepText() {
    }

    /**
     * @return everything the step changed, in one line
     */
    static String changes(RecordingHeader header, Step step) {
        List<String> parts = new ArrayList<>();
        step.getInterrupt().ifPresent(interrupt -> parts.add("interrupt: " + interrupt));
        Step.RegisterChanges changes = step.getChanges();
        for (int i = 0; i < changes.size(); i++) {
            int register = changes.register(i);
            parts.add(header.getRegisters().get(register).getName() + "=" + header.formatRegister(register, changes.value(i)));
        }
        for (Step.Write write : step.getWrites()) {
            parts.add(location(header, write) + write.getValue().map(value -> "=" + value).orElse(" changed"));
        }
        for (Step.Transfer input : step.getInputs()) {
            parts.add("in " + port(input) + "=" + input.getValue());
        }
        for (Step.Transfer output : step.getOutputs()) {
            parts.add("out " + port(output) + "=" + output.getValue());
        }
        if (step.getState() != CPU.RunState.STATE_RUNNING) {
            parts.add(step.getState().toString());
        }
        return String.join(", ", parts);
    }

    /**
     * @return for example "[0x1000]" or "[0x1000–0x1FFF]"
     */
    static String location(RecordingHeader header, Step.Write write) {
        if (write.getFrom() == write.getTo()) {
            return "[" + header.formatAddress(write.getFrom()) + "]";
        }
        return "[" + header.formatAddress(write.getFrom()) + "–" + header.formatAddress(write.getTo()) + "]";
    }

    /**
     * @return for example "port 0x01"
     */
    static String port(Step.Transfer transfer) {
        int address = transfer.getAddress();
        int bits = Math.max(8, (32 - Integer.numberOfLeadingZeros(address) + 7) / 8 * 8);
        return transfer.getSource() + " " + Numbers.formatHex(address, bits);
    }

    static String range(RecordingHeader header, int from, int to) {
        return from == to ? header.formatAddress(from) : header.formatAddress(from) + "–" + header.formatAddress(to);
    }
}
