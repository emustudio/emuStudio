/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.debugger.StepView;
import net.emustudio.plugins.cpu.intel8086.api.Context8086;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DebuggingTest {

    private static CpuImpl cpu(TestMemory memory, String model) throws Exception {
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.getMemory(0L, Byte.class)).andReturn(memory);
        expect(pool.get(0L, Context8086.Bus.class)).andReturn(new Context8086.Bus() {
        });
        ApplicationApi api = createNiceMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        PluginSettings settings = createNiceMock(PluginSettings.class);
        expect(settings.getString("model")).andReturn(Optional.of(model));
        expect(settings.getInt("frequency_khz")).andReturn(Optional.empty());
        replay(pool, api, settings);
        CpuImpl cpu = new CpuImpl(0L, api, settings);
        cpu.initialize();
        return cpu;
    }

    // CALL BX at 0x100 pushes its return address over the prefetched INC AX at 0x200.
    private static CpuImpl callOverPrefetchedTarget(TestMemory memory, String model) throws Exception {
        memory.load(0x100, 0xff, 0xd3); // CALL BX
        memory.load(0x200, 0x40, 0x90); // INC AX, NOP
        CpuImpl cpu = cpu(memory, model);
        EmulatorEngine engine = cpu.getEngine();
        engine.segments[1] = 0;
        engine.goTo(0x100);
        engine.general[3] = 0x200;
        engine.general[4] = 0x202;
        return cpu;
    }

    @Test
    public void traceDescribesThePrefetchedInstructionAfterMemoryChanges() throws Exception {
        for (String model : new String[]{"8088", "8086"}) {
            TestMemory memory = new TestMemory();
            CpuImpl cpu = callOverPrefetchedTarget(memory, model);
            List<DecodedInstruction> traced = new ArrayList<>();

            try (AutoCloseable ignored = cpu.observe(new Debugging.Observer() {
                @Override
                public boolean beforeStep() {
                    return false;
                }

                @Override
                public boolean afterStep(Debugging.Step step) {
                    traced.add(step.instruction().orElseThrow());
                    return false;
                }
            }, Debugging.Capture.INSTRUCTION)) {
                cpu.step();
                cpu.step();
            }

            assertEquals(model + " overwrites the target opcode", 0x02, memory.read(0x200) & 0xff);
            assertEquals(model, "CALL BX", traced.get(0).mnemonic());
            assertEquals(model, 0x100, traced.get(0).address());
            assertEquals(model, "INC AX", traced.get(1).mnemonic());
            assertEquals(model, "40", traced.get(1).encoding());
            assertEquals(model, 0x200, traced.get(1).address());
        }
    }

    @Test
    public void fullCaptureRecordsRegistersAndStackWrites() throws Exception {
        TestMemory memory = new TestMemory();
        CpuImpl cpu = callOverPrefetchedTarget(memory, "8086");
        List<StepView> steps = new ArrayList<>();
        var wroteStack = cpu.compile("write[0x200] && IP == 0x200 && PC == 0x200 && mem16[0x200] == 0x102");

        try (AutoCloseable ignored = cpu.observe(new Debugging.Observer() {
            @Override
            public boolean beforeStep() {
                return false;
            }

            @Override
            public boolean afterStep(Debugging.Step step) {
                steps.add(step.capture().orElseThrow());
                assertTrue(wroteStack.test());
                return false;
            }
        }, Debugging.Capture.FULL)) {
            cpu.step();
        }

        StepView step = steps.get(0);
        assertTrue(step.rows.stream().anyMatch(row -> row.label.equals("SP") && row.changed));
        assertTrue(step.rows.stream().anyMatch(row -> row.label.equals("Write @0200") && row.write));
    }

    @Test
    public void helpKeepsTheRegisterSummary() throws Exception {
        String help = cpu(new TestMemory(), "8088").getExpressionsHelp();
        assertTrue(help.startsWith("AX CX DX BX SP BP SI DI ES CS SS DS IP FLAGS PC\n"
                + "PC is the physical address of the next instruction.\n"));
        assertTrue(help.contains("write[address]"));
    }
}
