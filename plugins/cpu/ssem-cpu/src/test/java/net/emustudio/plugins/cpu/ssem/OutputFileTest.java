/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.ssem;

import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.RunStateListener;
import net.emustudio.emulib.plugin.cpu.CPU.RunState;
import org.easymock.Capture;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class OutputFileTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final Capture<RunStateListener> listener = newCapture();
    private final MachineControl control = createNiceMock(MachineControl.class);

    private CpuFixture fixture(RunMode runMode, Path file) throws Exception {
        control.addRunStateListener(capture(listener));
        expectLastCall().anyTimes();
        replay(control);
        return new CpuFixture(runMode, control, file);
    }

    @Test
    public void testStateIsWrittenAfterAutomationRan() throws Exception {
        Path file = folder.getRoot().toPath().resolve("ssem.out");
        CpuFixture fixture = fixture(RunMode.CLI_AUTO, file);
        fixture.setLine(0, CpuFixture.instruction(7, 1));
        fixture.setLine(31, 1 << 31);
        fixture.cpu.setAccumulator(-2);
        listener.getValue().runStateChanged(RunState.STATE_RUNNING);
        listener.getValue().runStateChanged(RunState.STATE_STOPPED_NORMAL);

        fixture.cpu.destroy();

        List<String> lines = Files.readAllLines(file);
        assertEquals(36, lines.size());
        assertEquals("ACC=0xfffffffe", lines.get(0));
        assertEquals("CI=0x1f", lines.get(1));
        assertEquals("   L L L L L 5 6 7 8 9 0 1 2 I I I 6 7 8 9 0 1 2 3 4 5 6 7 8 9 0 1", lines.get(3));
        assertEquals("00 *                         * * *", lines.get(4).stripTrailing());
        assertEquals("01", lines.get(5).stripTrailing());
        assertEquals("31 " + "  ".repeat(31) + "*", lines.get(35).stripTrailing());
    }

    @Test
    public void testEmptySettingMeansNoFile() throws Exception {
        CpuFixture fixture = fixture(RunMode.CLI_AUTO, Path.of(""));
        listener.getValue().runStateChanged(RunState.STATE_RUNNING);

        fixture.cpu.destroy();

        assertFalse(Files.exists(Path.of("ssem.out")));
    }

    @Test
    public void testNothingIsWrittenIfProgramDidNotRunOrWithoutAutomation() throws Exception {
        Path file = folder.getRoot().toPath().resolve("ssem.out");
        fixture(RunMode.CLI_AUTO, file).cpu.destroy();
        assertFalse(Files.exists(file));

        new CpuFixture(RunMode.GUI, control, file).cpu.destroy();
        assertFalse(Files.exists(file));
    }
}
