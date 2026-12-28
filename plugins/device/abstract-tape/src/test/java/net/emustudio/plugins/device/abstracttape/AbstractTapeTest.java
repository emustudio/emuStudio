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
package net.emustudio.plugins.device.abstracttape;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.Console;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.RunStateListener;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext;
import net.emustudio.plugins.device.abstracttape.api.TapeSymbol;
import org.easymock.Capture;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class AbstractTapeTest {
    private final SettingsStub settings = new SettingsStub();

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private ApplicationApi createApi(RunMode runMode, MachineControl control, Console console, Dialogs dialogs) {
        ContextPool pool = createMock(ContextPool.class);
        pool.register(eq(AbstractTapeContext.class), anyObject(AbstractTapeContext.class));
        expectLastCall().once();
        replay(pool);

        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        expect(api.getRunMode()).andReturn(runMode).anyTimes();
        expect(api.getMachineControl()).andReturn(control).anyTimes();
        expect(api.getConsole()).andReturn(console).anyTimes();
        expect(api.getDialogs()).andReturn(dialogs).anyTimes();
        replay(api);
        return api;
    }

    @Test
    public void testRegistersContextAndHasDescriptor() {
        ApplicationApi api = createApi(RunMode.GUI, null, null, null);
        AbstractTape tape = new AbstractTape(0L, api, settings);
        verify(api.getContextPool());
        assertEquals("Abstract tape", tape.getContext().getTitle());
        assertFalse(tape.getDescriptor().getVersion().contains("@"));
    }

    @Test
    public void testResetLoadsInputFile() throws Exception {
        Path input = folder.getRoot().toPath().resolve("input.txt");
        Files.write(input, List.of("5", "", "x"), StandardCharsets.UTF_8);
        settings.set(AbstractTape.SETTING_INPUT_FILE, input);

        AbstractTape tape = new AbstractTape(0L, createApi(RunMode.GUI, null, null, null), settings);
        tape.getContext().moveRight();
        tape.reset();

        assertEquals(TapeSymbol.fromInt(5), tape.getContext().read(0));
        assertEquals(List.of("5", "", "x"), tape.getContext().toLines());
    }

    @Test
    public void testResetWithoutInputFileClearsTheTape() {
        AbstractTape tape = new AbstractTape(0L, createApi(RunMode.GUI, null, null, null), settings);
        tape.getContext().write(0, TapeSymbol.fromInt(1));
        tape.reset();
        assertTrue(tape.getContext().isEmpty());
    }

    @Test
    public void testBadInputFileIsReported() {
        settings.set(AbstractTape.SETTING_INPUT_FILE, folder.getRoot().toPath().resolve("missing.txt"));
        Dialogs dialogs = createMock(Dialogs.class);
        dialogs.showError(anyString(), anyString());
        expectLastCall().once();
        replay(dialogs);

        new AbstractTape(0L, createApi(RunMode.GUI, null, null, dialogs), settings).reset();
        verify(dialogs);
    }

    @Test
    public void testAutomationPrintsAndSavesTheTapeWhenStopped() throws Exception {
        Path output = folder.getRoot().toPath().resolve("output.txt");
        settings.set(AbstractTape.SETTING_OUTPUT_FILE, output);
        Capture<RunStateListener> listener = newCapture();
        MachineControl control = createMock(MachineControl.class);
        control.addRunStateListener(capture(listener));
        expectLastCall().once();
        replay(control);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Console console = createMock(Console.class);
        expect(console.out()).andReturn(out).anyTimes();
        replay(console);

        AbstractTape tape = new AbstractTape(0L, createApi(RunMode.CLI_AUTO, control, console, null), settings);
        tape.initialize();
        tape.getContext().setTitle("Output tape");
        tape.getContext().setSymbolAt(0, TapeSymbol.fromInt(120));
        tape.getContext().setSymbolAt(2, TapeSymbol.fromString("a"));

        listener.getValue().runStateChanged(CPU.RunState.STATE_STOPPED_BREAK);
        assertEquals("", out.toString(StandardCharsets.UTF_8));

        listener.getValue().runStateChanged(CPU.RunState.STATE_RUNNING);
        listener.getValue().runStateChanged(CPU.RunState.STATE_STOPPED_NORMAL);
        tape.destroy();

        assertEquals("Output tape: 120 _ a" + System.lineSeparator(), out.toString(StandardCharsets.UTF_8));
        assertEquals(List.of("120", "", "a"), Files.readAllLines(output, StandardCharsets.UTF_8));
    }

    @Test
    public void testGuiWithoutOutputFileDoesNotListen() {
        MachineControl control = createMock(MachineControl.class);
        replay(control);

        new AbstractTape(0L, createApi(RunMode.GUI, control, null, null), settings).initialize();
        verify(control);
    }
}
