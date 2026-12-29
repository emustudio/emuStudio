/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8086;

import net.emustudio.emulib.plugin.cpu.CPU.RunState;
import net.emustudio.emulib.plugin.cpu.StepObserver;
import net.emustudio.plugins.cpu.intel8086.api.Context8086;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class DebuggingTest {
    private static final int CODE = 0x100;

    private final TestMemory memory = new TestMemory();
    private final List<String> events = new ArrayList<>();
    private final StepObserver observer = new StepObserver() {
        @Override
        public void beforeStep(int address) {
            events.add("before " + Integer.toHexString(address));
        }

        @Override
        public void read(int address, Object value) {
            events.add("read " + Integer.toHexString(address) + " " + value);
        }

        @Override
        public void input(String source, int address, Object value) {
            events.add("in " + source + " " + Integer.toHexString(address) + " " + value);
        }

        @Override
        public void output(String source, int address, Object value) {
            events.add("out " + source + " " + Integer.toHexString(address) + " " + value);
        }

        @Override
        public void interrupt(String description) {
            events.add(description);
        }

        @Override
        public void afterStep(int nextAddress, long cycles, RunState state) {
            assertTrue(cycles > 0);
            events.add("after " + Integer.toHexString(nextAddress));
        }
    };

    private CpuFixture start(Context8086.Bus bus, int... program) throws Exception {
        memory.load(CODE, program);
        CpuFixture fixture = new CpuFixture(memory, "8088", bus);
        fixture.cpu.reset(CODE);
        fixture.cpu.getEngine().segments[1] = 0;
        fixture.cpu.setInstructionLocation(CODE);
        return fixture;
    }

    @Test
    public void portAccessesAreReported() throws Exception {
        CpuFixture fixture = start(new Context8086.Bus() {
            @Override
            public int readPort(int port) {
                return port & 0x7f;
            }
        }, 0xe5, 0x20, 0xe6, 0x43); // IN AX,20h; OUT 43h,AL

        fixture.cpu.setStepObserver(observer);
        fixture.cpu.step();
        fixture.cpu.step();

        assertEquals(List.of("before 100", "in port 20 32", "in port 21 33", "after 102",
                "before 102", "out port 43 32", "after 104"), events);
    }

    @Test
    public void onlyReadsOfDataAreReported() throws Exception {
        memory.load(0x200, 0x05, 0x06);
        CpuFixture fixture = start(null, 0xa1, 0x00, 0x02, 0x40); // MOV AX,[200h]; INC AX

        fixture.cpu.setStepObserver(observer);
        fixture.cpu.step();
        fixture.cpu.step();

        assertEquals(List.of("before 100", "read 200 5", "read 201 6", "after 103", "before 103", "after 104"), events);
    }

    @Test
    public void interruptIsReportedInsteadOfAnInstruction() throws Exception {
        memory.load(0x20 * 4, 0x00, 0x03, 0x00, 0x00); // vector 20h: 0000:0300
        CpuFixture fixture = start(null, 0x90);
        fixture.cpu.getEngine().flags |= 0x200;
        fixture.cpu.getEngine().general[4] = 0x800;
        fixture.context.signalInterrupt(0x20);

        fixture.cpu.setStepObserver(observer);
        fixture.cpu.step();

        assertEquals(List.of("before 100", "read 80 0", "read 81 3", "read 82 0", "read 83 0", "INT 32", "after 300"),
                events);
        assertThrows(IllegalArgumentException.class, () -> fixture.context.signalInterrupt(256));
    }

    @Test
    public void breakpointStopsAnInstructionLoop() throws Exception {
        CpuFixture fixture = start(null, 0x40, 0x40, 0xeb, 0xfc); // INC AX; INC AX; JMP $-2
        fixture.breakpoints.add(CODE + 1);

        assertEquals(RunState.STATE_STOPPED_BREAK, fixture.cpu.run());

        assertEquals(CODE + 1, fixture.cpu.getEngine().address());
        assertEquals(1, fixture.cpu.getEngine().general[0]);
    }

    @Test
    public void breakpointAtRepeatedInstructionStopsOnlyOnce() throws Exception {
        CpuFixture fixture = start(null, 0x90, 0xf3, 0xaa, 0xf4); // NOP; REP STOSB; HLT
        fixture.cpu.getEngine().general[1] = 100;
        fixture.cpu.getEngine().general[7] = 0x1000;
        fixture.breakpoints.add(CODE + 1);

        assertEquals(RunState.STATE_STOPPED_BREAK, fixture.cpu.run());
        assertEquals(100, fixture.cpu.getEngine().general[1]);
        assertEquals(RunState.STATE_STOPPED_NORMAL, fixture.cpu.run());

        assertEquals(0, fixture.cpu.getEngine().general[1]);
    }

    @Test
    public void statusPanelUsesRegisteredSymbols() throws Exception {
        CpuFixture fixture = start(null, 0x90);

        for (String symbol : List.of("ax", "di", "cs", "ss", "ip", "flags", "flag_o", "flag_c", "mem", "mem16", "seg")) {
            assertTrue(symbol, fixture.debugging.symbols.containsKey(symbol));
        }
        assertTrue(fixture.debugging.statusEntries.contains("Registers/AX=ax"));
        assertTrue(fixture.debugging.statusEntries.contains("Flags/C=dec(flag_c)"));
    }
}
