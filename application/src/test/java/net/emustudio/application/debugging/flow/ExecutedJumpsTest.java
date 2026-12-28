/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging.flow;

import net.emustudio.application.emulation.StepObservers;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPU.RunState;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.StepObserver;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

public class ExecutedJumpsTest {
    private static final int MEMORY_SIZE = 100;

    private final byte[] lengths = new byte[MEMORY_SIZE];
    private final AtomicReference<StepObserver> observer = new AtomicReference<>();
    private StepObservers observers;
    private ExecutedJumps jumps;

    @Before
    public void setUp() {
        Arrays.fill(lengths, (byte) 2);
        CPU cpu = mock(CPU.class);
        doAnswer(call -> {
            observer.set(call.getArgument(0));
            return null;
        }).when(cpu).setStepObserver(any());
        observers = new StepObservers(cpu);
        jumps = new ExecutedJumps(observers, address -> new DecodedInstruction(
                address, lengths[address], "instruction", new byte[]{lengths[address]}
        ), () -> MEMORY_SIZE);
        jumps.observe();
    }

    @Test
    public void testOnlyJumpsAreRemembered() {
        step(10, 12);
        step(12, 40);
        step(12, 14);
        step(12, 60);
        step(20, 20);
        step(98, 0);

        assertEquals(Set.of(new Jump(12, 40), new Jump(12, 60), new Jump(20, 20)), at(10, 12, 20, 98));
        assertEquals(Set.of(new Jump(12, 60)), at(60));
    }

    @Test
    public void testInterruptAndStopAreNotJumps() {
        observer.get().beforeStep(10);
        observer.get().interrupt("RST 38");
        observer.get().afterStep(56, 1, RunState.STATE_RUNNING);
        observer.get().beforeStep(20);
        observer.get().afterStep(20, 1, RunState.STATE_STOPPED_NORMAL);

        assertEquals(Set.of(), at(10, 20));
    }

    @Test
    public void testJumpOfOverwrittenInstructionIsForgotten() {
        step(10, 40);
        lengths[10] = 3;
        assertEquals(Set.of(), at(10));
        lengths[10] = 2;
        assertEquals(Set.of(), at(10));

        step(10, 40);
        step(12, 40);
        jumps.forget(11, 12);
        assertEquals(Set.of(new Jump(10, 40)), at(40));
    }

    @Test
    public void testObservingEndsAndCanStartAgain() {
        for (int i = 0; i < ExecutedJumps.OBSERVED_INSTRUCTIONS; i++) {
            assertNotNull(observer.get());
            step(10, 12);
        }
        assertNull(observer.get());

        jumps.observe();
        step(10, 40);

        assertEquals(Set.of(new Jump(10, 40)), at(10));
    }

    @Test
    public void testOtherObserverStaysWhenObservingEnds() {
        StepObserver other = mock(StepObserver.class);
        observers.add(other);

        for (int i = 0; i < ExecutedJumps.OBSERVED_INSTRUCTIONS; i++) {
            step(10, 12);
        }

        assertNotNull(observer.get());
        observers.remove(other);
        assertNull(observer.get());
    }

    private void step(int address, int next) {
        observer.get().beforeStep(address);
        observer.get().afterStep(next, 1, RunState.STATE_RUNNING);
    }

    private Set<Jump> at(Integer... addresses) {
        List<Jump> found = jumps.getJumps(Set.of(addresses)::contains);
        assertEquals(found.size(), Set.copyOf(found).size());
        return Set.copyOf(found);
    }
}
