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
package net.emustudio.plugins.cpu.brainduck;

import net.emustudio.emulib.plugin.cpu.CPU.RunState;
import net.emustudio.emulib.plugin.cpu.StepObserver;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;

public class CpuImplTest {
    private static final String HELLO_WORLD = "++++++++[>++++[>++>+++>+++>+<<<<-]>+>+>->>+[<]<-]>>.>---.+++++++..+++.>>.<-.<.+++."
            + "------.--------.>>+.>++.";
    private static final String MULTIPLY = "[>>>+>+<<<<-]>>>>[<<<<+>>>>-]<[<<[>>>+>+<<<<-]>>>>[<<<<+>>>>-]<[<<+>>-]<-]";
    private static final String SELF_PRINT = "+++++[>+++++++++<-],[[>--.++>+<<-]>+.->[<.>-]<<,]";

    private final CpuFixture fixture;
    private final CpuImpl cpu;

    public CpuImplTest() throws Exception {
        fixture = new CpuFixture();
        cpu = fixture.cpu;
    }

    @After
    public void tearDown() {
        cpu.destroy();
    }

    @Test
    public void testVersionIsFromTheBuild() {
        assertFalse(cpu.getDescriptor().getVersion().contains("@"));
    }

    @Test
    public void testDataStartAfterTheProgram() {
        fixture.load("[-]");
        assertEquals(4, cpu.getP());
        assertEquals(0, fixture.context.getInstructionLocation());
    }

    @Test
    public void testResetClearsData() {
        int data = fixture.load("+++>++") + 1;
        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(3, fixture.data(data));

        cpu.reset(0);
        assertEquals(0, fixture.data(data));
        assertEquals(0, fixture.data(data + 1));
        assertEquals(data, cpu.getP());
    }

    @Test(timeout = 3000)
    public void testClearCell() {
        int data = fixture.load("[-]") + 1;
        fixture.setData(data, 2);

        assertEquals(RunState.STATE_STOPPED_BREAK, cpu.step());
        assertEquals(RunState.STATE_STOPPED_BREAK, cpu.step());
        assertEquals(1, fixture.data(data));

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(0, fixture.data(data));
        assertEquals(4, fixture.context.getInstructionLocation());
    }

    @Test(timeout = 3000)
    public void testSimpleOutput() {
        fixture.load("+[,.--]");
        fixture.terminal.input.addAll(List.of((byte) 4, (byte) 3, (byte) 2));

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(List.of((byte) 4, (byte) 3, (byte) 2), fixture.terminal.output);
        assertTrue(fixture.terminal.input.isEmpty());
    }

    @Test(timeout = 3000)
    public void testMoveCell() {
        int data = fixture.load("[->+<]") + 1;
        fixture.setData(data, 4);

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(data, cpu.getP());
        assertEquals(0, fixture.data(data));
        assertEquals(4, fixture.data(data + 1));
    }

    @Test(timeout = 3000)
    public void testCopyCell() {
        int data = fixture.load("[->+>+<<]") + 1;
        fixture.setData(data, 4);

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(data, cpu.getP());
        assertEquals(0, fixture.data(data));
        assertEquals(4, fixture.data(data + 1));
        assertEquals(4, fixture.data(data + 2));
    }

    @Test(timeout = 3000)
    public void testCopyCellAndMoveItBack() {
        int data = fixture.load("[->+>+<<]>>[-<<+>>]") + 1;
        fixture.setData(data, 4);

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(data + 2, cpu.getP());
        assertEquals(4, fixture.data(data));
        assertEquals(4, fixture.data(data + 1));
        assertEquals(0, fixture.data(data + 2));
    }

    @Test(timeout = 3000)
    public void testAddition() {
        int data = fixture.load(",>++++++[<-------->-],[<+>-],<.>.") + 1;
        fixture.terminal.type("44\n");

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(data + 1, cpu.getP());
        assertEquals('8', fixture.data(data));
        assertEquals('\n', fixture.data(data + 1));
        assertEquals("8\n", fixture.terminal.printed());
    }

    @Test(timeout = 3000)
    public void testMoreAddition() {
        int data = fixture.load(",>++++++[<-------->-],[<+>-],<.>.") + 1;
        fixture.terminal.type("88a");

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(data + 1, cpu.getP());
        assertEquals('0' + 16, fixture.data(data));
        assertEquals('a', fixture.data(data + 1));
        assertEquals("@a", fixture.terminal.printed());
    }

    @Test(timeout = 3000)
    public void testMultiplyThreeTimesFive() {
        int data = fixture.load("+++[>+++++<-]") + 1;

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(data, cpu.getP());
        assertEquals(0, fixture.data(data));
        assertEquals(15, fixture.data(data + 1));
    }

    @Test(timeout = 3000)
    public void testMultiply() {
        int data = fixture.load(MULTIPLY) + 1;
        fixture.setData(data, 20, 5);

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(data + 3, cpu.getP());
        assertEquals(20, fixture.data(data));
        assertEquals(5, fixture.data(data + 1));
        assertEquals(100, fixture.data(data + 2));
    }

    @Test(timeout = 3000)
    public void testDecrementZeroGives255() {
        int data = fixture.load("-") + 1;

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(255, fixture.data(data));
    }

    @Test(timeout = 3000)
    public void testTwoLoopsInLoop() {
        fixture.load("+[[-]+[-]]");

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(11, fixture.context.getInstructionLocation());
    }

    @Test(timeout = 3000)
    public void testMinusPlusGivesZero() {
        int data = fixture.load("-+") + 1;

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(0, fixture.data(data));
    }

    @Test(timeout = 3000)
    public void testSelfPrint() {
        int data = fixture.load(SELF_PRINT) + 1;
        fixture.terminal.input.addAll(List.of((byte) 1, (byte) 0));
        fixture.annotations.setBreakpoint(19);

        assertEquals(RunState.STATE_STOPPED_BREAK, cpu.run());
        assertEquals(19, fixture.context.getInstructionLocation());
        assertEquals(45, fixture.data(cpu.getP() + 1));

        cpu.step(); // ,
        assertEquals(1, fixture.data(cpu.getP()));

        cpu.step(); // [
        cpu.step(); // [
        cpu.step(); // >
        assertEquals(data + 1, cpu.getP());
        assertEquals(45, fixture.data(cpu.getP()));

        cpu.step(); // -
        cpu.step(); // -
        assertEquals(43, fixture.data(cpu.getP()));

        cpu.step(); // .
        cpu.step(); // +
        cpu.step(); // +
        assertEquals(45, fixture.data(cpu.getP()));

        cpu.step(); // >
        assertEquals(data + 2, cpu.getP());
        assertEquals(0, fixture.data(cpu.getP()));
        assertEquals(29, fixture.context.getInstructionLocation());
        assertEquals(CpuImpl.INCREMENT, fixture.memory.read(29).byteValue());

        cpu.step(); // +
        assertEquals(1, fixture.data(cpu.getP()));

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(3, fixture.terminal.output.size());
        assertTrue(fixture.terminal.input.isEmpty());
    }

    @Test
    public void testStepWritesThroughMemoryContext() {
        int data = fixture.load("+>-") + 1;
        List<int[]> changes = new ArrayList<>();
        fixture.memory.addMemoryListener((from, to) -> changes.add(new int[]{from, to}));

        cpu.step();
        cpu.step();
        cpu.step();

        assertEquals(2, changes.size());
        assertArrayEquals(new int[]{data, data}, changes.get(0));
        assertArrayEquals(new int[]{data + 1, data + 1}, changes.get(1));
    }

    @Test
    public void testRunNotifiesAboutChangedCells() {
        int data = fixture.load("+++>>++") + 1;
        List<int[]> changes = new ArrayList<>();
        fixture.memory.addMemoryListener((from, to) -> changes.add(new int[]{from, to}));

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());

        assertEquals(1, changes.size());
        assertArrayEquals(new int[]{data, data + 2}, changes.get(0));
    }

    @Test
    public void testRunCountsCycles() {
        AtomicLong cycles = new AtomicLong();
        fixture.context.addPassedCyclesListener(cycles::addAndGet);
        int data = fixture.load("+++[>++<-]") + 1;

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());

        assertEquals(6, fixture.data(data + 1));
        assertEquals(3 + 1 + 3 * 6 + 1, cycles.get());
    }

    @Test
    public void testInputAndOutputAreReportedForRecording() {
        fixture.load(",.>,+.");
        fixture.terminal.type("ab");
        Recorder recorder = new Recorder();
        cpu.setStepObserver(recorder);

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());

        assertEquals(List.of("in terminal:0=97", "out terminal:0=97", "in terminal:0=98", "out terminal:0=99"),
                recorder.io);
        assertEquals(7, recorder.steps);
        assertEquals("ac", fixture.terminal.printed());
    }

    @Test
    public void testStepWaitsForInputWithoutMovingIP() {
        int data = fixture.load(",") + 1;

        assertEquals(RunState.STATE_STOPPED_BREAK, cpu.step());
        assertEquals(0, fixture.context.getInstructionLocation());

        fixture.terminal.type("x");
        assertEquals(RunState.STATE_STOPPED_BREAK, cpu.step());
        assertEquals(1, fixture.context.getInstructionLocation());
        assertEquals('x', fixture.data(data));
    }

    @Test(timeout = 3000)
    public void testEndedInputGivesZero() {
        int data = fixture.load(",>,") + 1;
        fixture.setData(data, 7, 7);
        fixture.terminal.ended = true;

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(0, fixture.data(data));
        assertEquals(0, fixture.data(data + 1));
    }

    @Test(timeout = 5000)
    public void testRunWaitsForInput() throws Exception {
        fixture.load(",.");
        CompletableFuture<RunState> run = CompletableFuture.supplyAsync(cpu::run);

        Thread.sleep(100);
        assertFalse(run.isDone());
        fixture.terminal.type("q");

        assertEquals(RunState.STATE_STOPPED_NORMAL, run.get(3, TimeUnit.SECONDS));
        assertEquals("q", fixture.terminal.printed());
    }

    @Test(timeout = 5000)
    public void testPauseWhileWaitingForInput() throws Exception {
        fixture.load("+,.");
        CompletableFuture<RunState> run = CompletableFuture.supplyAsync(cpu::run);

        Thread.sleep(100);
        cpu.pause();

        assertEquals(RunState.STATE_STOPPED_BREAK, run.get(3, TimeUnit.SECONDS));
        assertEquals(1, fixture.context.getInstructionLocation());
        assertEquals(1, fixture.data(cpu.getP()));
    }

    @Test(timeout = 3000)
    public void testWithoutTerminal() throws Exception {
        CpuFixture alone = new CpuFixture(false);
        int data = alone.load("+,+.") + 1;

        assertEquals(RunState.STATE_STOPPED_NORMAL, alone.cpu.run());
        assertEquals(1, alone.data(data));
    }

    @Test(timeout = 3000)
    public void testBreakpointAddedAfterResetStopsOptimizedLoop() {
        int data = fixture.load("+++[-]") + 1;
        fixture.annotations.setBreakpoint(4);

        assertEquals(RunState.STATE_STOPPED_BREAK, cpu.run());
        assertEquals(4, fixture.context.getInstructionLocation());
        assertEquals(3, fixture.data(data));

        assertEquals(RunState.STATE_STOPPED_BREAK, cpu.run());
        assertEquals(4, fixture.context.getInstructionLocation());
        assertEquals(2, fixture.data(data));
    }

    @Test(timeout = 3000)
    public void testChangedProgramIsProfiledAgain() {
        int data = fixture.load("++[-]") + 1;
        fixture.memory.write(3, CpuImpl.NEXT);

        assertEquals(RunState.STATE_STOPPED_NORMAL, cpu.run());
        assertEquals(data + 1, cpu.getP());
        assertEquals(2, fixture.data(data));
    }

    @Test(timeout = 3000)
    public void testUnmatchedBracketsAreBadInstructions() {
        fixture.load("+-[+");
        assertEquals(RunState.STATE_STOPPED_BAD_INSTR, cpu.run());
        assertEquals(2, fixture.context.getInstructionLocation());

        fixture.load("+]");
        assertEquals(RunState.STATE_STOPPED_BAD_INSTR, cpu.run());
        assertEquals(1, fixture.context.getInstructionLocation());
    }

    @Test(timeout = 3000)
    public void testScanFallsOutOfMemory() {
        int data = fixture.load("[>]") + 1;
        Byte[] ones = new Byte[fixture.memory.getSize() - data];
        Arrays.fill(ones, (byte) 1);
        fixture.memory.write(data, ones);

        assertEquals(RunState.STATE_STOPPED_ADDR_FALLOUT, cpu.run());
        assertEquals(fixture.memory.getSize() - 1, cpu.getP());
        assertEquals(1, fixture.context.getInstructionLocation());
    }

    @Test
    public void testDecoder() throws Exception {
        fixture.load("[-]");
        assertEquals("[ (loop)", fixture.context.getDecoder().decode(0).getText());
        assertEquals("- (*P--)", fixture.context.getDecoder().decode(1).getText());
        assertEquals("halt", fixture.context.getDecoder().decode(3).getText());
    }

    @Test(timeout = 20000)
    public void testRunGivesTheSameResultAsRecordedSteps() throws Exception {
        assertSameResults(HELLO_WORLD, "", new int[0]);
        assertSameResults(MULTIPLY, "", new int[0], 20, 5);
        assertSameResults(MULTIPLY, "", new int[]{36}, 20, 5);
        assertSameResults(SELF_PRINT, "ab\u0000", new int[]{19, 40});
        assertSameResults(",[.,]", "Hello", new int[0]);
        assertSameResults("+>+>+>>+>+[<]<<<[->+++>---<<]>[>]", "", new int[0]);
        assertSameResults("+>>>>>++[-<<<<<+>>>>]+++[>[-]<-]", "", new int[]{12});
        assertSameResults("<<<<<+++++", "", new int[0]);
        assertSameResults("<<<<<<<<<<+++[-]", "", new int[0]);
        assertSameResults("+[>+]", "", new int[0]);
        assertSameResults("+[<<+]", "", new int[0]);
        assertSameResults("++[-<+>]", "", new int[0]);
    }

    private static void assertSameResults(String program, String input, int[] breakpoints, int... data) throws Exception {
        Result optimized = execute(program, input, breakpoints, data, false);
        Result recorded = execute(program, input, breakpoints, data, true);

        assertEquals(program, recorded.state, optimized.state);
        assertEquals(program, recorded.ip, optimized.ip);
        assertEquals(program, recorded.p, optimized.p);
        assertEquals(program, recorded.output, optimized.output);
        assertEquals(program, recorded.cycles, optimized.cycles);
        assertArrayEquals(program, recorded.memory, optimized.memory);
    }

    private static Result execute(String program, String input, int[] breakpoints, int[] data, boolean record)
            throws Exception {
        CpuFixture fixture = new CpuFixture();
        int start = fixture.load(program) + 1;
        fixture.setData(start, data);
        fixture.terminal.type(input);
        fixture.terminal.ended = true;
        for (int breakpoint : breakpoints) {
            fixture.annotations.setBreakpoint(breakpoint);
        }
        AtomicLong cycles = new AtomicLong();
        fixture.context.addPassedCyclesListener(cycles::addAndGet);
        if (record) {
            fixture.cpu.setStepObserver(new Recorder());
        }

        Result result = new Result();
        do {
            result.state = fixture.cpu.run();
        } while (result.state == RunState.STATE_STOPPED_BREAK);
        result.ip = fixture.context.getInstructionLocation();
        result.p = fixture.cpu.getP();
        result.output = fixture.terminal.printed();
        result.cycles = cycles.get();
        result.memory = fixture.memory.getRawBank(0).clone();
        fixture.cpu.destroy();
        return result;
    }

    private static final class Result {
        RunState state;
        int ip;
        int p;
        String output;
        long cycles;
        byte[] memory;
    }

    private static final class Recorder implements StepObserver {
        final List<String> io = new ArrayList<>();
        int steps;

        @Override
        public void beforeStep(int address) {
            steps++;
        }

        @Override
        public void input(String source, int address, Object value) {
            io.add("in " + source + ":" + address + "=" + value);
        }

        @Override
        public void output(String source, int address, Object value) {
            io.add("out " + source + ":" + address + "=" + value);
        }

        @Override
        public void interrupt(String description) {
        }

        @Override
        public void afterStep(int nextAddress, long cycles, RunState state) {
        }
    }
}
