/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.debugger.StepView;
import net.emustudio.plugins.cpu.intel8086.api.Context8086;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MachineDebuggingTest {

    private static void step(EmulatorEngine cpu, MachineDebugging debugging) {
        assertTrue(debugging.begin());
        cpu.dispatch();
        debugging.end(true);
    }

    @Test
    public void traceDescribesThePrefetchedInstructionAfterMemoryChanges() throws Exception {
        for (boolean eightBitBus : new boolean[]{true, false}) {
            TestMemory memory = new TestMemory();
            memory.load(0x100, 0xff, 0xd3); // CALL BX
            memory.load(0x200, 0x40, 0x90); // INC AX, NOP
            EmulatorEngine cpu = new EmulatorEngine(eightBitBus, memory, new Context8086.Bus() {
            });
            cpu.reset();
            cpu.segments[1] = 0;
            cpu.goTo(0x100);
            cpu.general[3] = 0x200;
            cpu.general[4] = 0x202; // The return address overwrites the prefetched INC AX.
            MachineDebugging debugging = new MachineDebugging(cpu, memory, "8088");
            cpu.debugger = debugging;
            List<DecodedInstruction> traced = new ArrayList<>();

            try (AutoCloseable ignored = debugging.observe(new Debugging.Observer() {
                @Override
                public boolean beforeStep() {
                    return false;
                }

                @Override
                public boolean afterStep(boolean completed, Optional<DecodedInstruction> instruction,
                                         OptionalInt nextAddress, Optional<StepView> capture) {
                    traced.add(instruction.orElseThrow());
                    return false;
                }
            }, Debugging.Capture.INSTRUCTION)) {
                step(cpu, debugging);
                step(cpu, debugging);
            }

            String model = eightBitBus ? "8088" : "8086";
            assertEquals(model + " overwrites the target opcode", 0x02, memory.read(0x200) & 0xff);
            assertEquals(model, "CALL BX", traced.get(0).mnemonic());
            assertEquals(model, "INC AX", traced.get(1).mnemonic());
            assertEquals(model, "40", traced.get(1).encoding());
            assertEquals(model, 0x200, traced.get(1).address());
        }
    }
}
