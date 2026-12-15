/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.zilogZ80.gui.StatusPanel;
import org.junit.Test;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import java.util.Arrays;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;

public class StatusPanelTest {
    @Test
    public void frequencyControlStartsAtConfiguredClockAndChangesItWhileStopped() throws Exception {
        ContextZ80Impl context = new ContextZ80Impl(3547);
        MemoryContext<Byte> memory = createNiceMock(MemoryContext.class);
        expect(memory.getCellTypeClass()).andReturn(Byte.class).anyTimes();
        replay(memory);
        EmulatorEngine engine = new EmulatorEngine(memory, context);
        CpuImpl cpu = createMock(CpuImpl.class);
        expect(cpu.getEngine()).andReturn(engine).anyTimes();
        replay(cpu);

        SwingUtilities.invokeAndWait(() -> {
            JPanel runPanel = new JPanel();
            GUI gui = createMock(GUI.class);
            expect(gui.panel(anyString(), anyString(), anyString())).andAnswer(JPanel::new).anyTimes();
            expect(gui.section(eq("Run control"), anyString(), anyString(), anyString())).andReturn(runPanel);
            expect(gui.label(anyString())).andAnswer(JLabel::new).anyTimes();
            expect(gui.labelBold(anyString())).andAnswer(JLabel::new).anyTimes();
            replay(gui);

            new StatusPanel(cpu, context, context::setCPUFrequency, gui);
            JSpinner frequency = Arrays.stream(runPanel.getComponents())
                    .filter(JSpinner.class::isInstance)
                    .map(JSpinner.class::cast)
                    .findFirst().orElseThrow();
            assertEquals(3547, frequency.getValue());
            frequency.setValue(3600);
            assertEquals(3600, context.getCPUFrequency());
        });
    }
}
