/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation;

import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.StepObserver;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.*;

public class StepObserversTest {

    @Test
    public void testFailedObserverIsRemovedAndOthersStay() {
        CPU cpu = mock(CPU.class);
        StepObserver failing = mock(StepObserver.class);
        StepObserver working = mock(StepObserver.class);
        doThrow(new IllegalStateException("expected")).when(failing).beforeStep(anyInt());
        StepObservers observers = new StepObservers(cpu);
        observers.add(failing);
        observers.add(working);

        last(cpu).beforeStep(1);
        last(cpu).beforeStep(2);

        verify(failing).beforeStep(1);
        verify(failing, never()).beforeStep(2);
        verify(working).beforeStep(1);
        verify(working).beforeStep(2);
        observers.remove(working);
        assertNull(last(cpu));
    }

    private static StepObserver last(CPU cpu) {
        ArgumentCaptor<StepObserver> captor = ArgumentCaptor.forClass(StepObserver.class);
        verify(cpu, atLeastOnce()).setStepObserver(captor.capture());
        return captor.getValue();
    }
}
