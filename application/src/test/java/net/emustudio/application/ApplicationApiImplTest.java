/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.cpu.CPU;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

public class ApplicationApiImplTest {

    @Test
    public void machineControlFollowsTheOpenEmulation() throws Exception {
        ContextPoolImpl contextPool = new ContextPoolImpl(0);
        ApplicationApiImpl api = new ApplicationApiImpl(contextPool, mock(Dialogs.class), null);
        MachineControl control = api.getMachineControl();
        Runnable mutation = mock(Runnable.class);

        try (VirtualComputer computer = new VirtualComputer(mock(ComputerConfig.class), Map.of())) {
            assertTrue(control.runWhilePaused(mutation).isCompletedExceptionally());

            computer.initialize(contextPool);
            try (EmulationController ignored = EmulationController.create(computer, contextPool, api)) {
                assertEquals(CPU.RunState.STATE_STOPPED_BREAK, control.getRunState());
                control.runWhilePaused(mutation).join();
                verify(mutation).run();
            }

            assertNull(control.getRunState());
            assertTrue(control.runWhilePaused(mutation).isCompletedExceptionally());
        }
    }
}
