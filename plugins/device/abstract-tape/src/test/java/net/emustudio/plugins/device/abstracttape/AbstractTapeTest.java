/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.abstracttape;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.Console;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.RunStateListener;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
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
    public void testAutomationDoesNotStartWithBadInputFile() throws Exception {
        Path input = folder.getRoot().toPath().resolve("input.txt");
        settings.set(AbstractTape.SETTING_INPUT_FILE, input);
        assertDoesNotStart("Cannot load tape 'Abstract tape' from " + input + ": the file does not exist");

        Files.write(input, new byte[]{(byte) 0xFF});
        assertDoesNotStart("Cannot load tape 'Abstract tape' from " + input + ": the file is not a text in UTF-8");
    }

    @Test
    public void testAutomationDoesNotStartWithSymbolsWhichTheTapeDoesNotAccept() throws Exception {
        Path input = folder.getRoot().toPath().resolve("input.txt");
        Files.write(input, List.of("5", "x"), StandardCharsets.UTF_8);
        settings.set(AbstractTape.SETTING_INPUT_FILE, input);
        AbstractTape tape = new AbstractTape(0L, createApi(RunMode.CLI_AUTO, null, null, null), settings);
        tape.getContext().setAcceptTypes(TapeSymbol.Type.NUMBER);

        assertThrows(PluginInitializationException.class, tape::initialize);
    }

    @Test
    public void testAutomationDoesNotStartIfOutputFileCannotBeWritten() {
        Path directory = folder.getRoot().toPath();
        settings.set(AbstractTape.SETTING_OUTPUT_FILE, directory);
        assertDoesNotStart("Cannot save tape 'Abstract tape' to " + directory + ": the file cannot be written");

        Path output = directory.resolve("missing").resolve("output.txt");
        settings.set(AbstractTape.SETTING_OUTPUT_FILE, output);
        assertDoesNotStart("Cannot save tape 'Abstract tape' to " + output + ": the file cannot be written");
    }

    private void assertDoesNotStart(String message) {
        AbstractTape tape = new AbstractTape(0L, createApi(RunMode.CLI_AUTO, null, null, null), settings);
        assertEquals(message, assertThrows(PluginInitializationException.class, tape::initialize).getMessage());
    }

    @Test
    public void testSameInputAndOutputFileIsRefused() throws Exception {
        Path input = folder.getRoot().toPath().resolve("tape.txt");
        Files.write(input, List.of("5"), StandardCharsets.UTF_8);
        settings.set(AbstractTape.SETTING_INPUT_FILE, input);
        Path output = folder.getRoot().toPath().resolve(".").resolve("tape.txt");
        settings.set(AbstractTape.SETTING_OUTPUT_FILE, output);
        assertDoesNotStart("Tape 'Abstract tape' cannot have the same input and output file " + output);

        Dialogs dialogs = createMock(Dialogs.class);
        dialogs.showError(anyString(), anyString());
        expectLastCall().once();
        MachineControl control = createMock(MachineControl.class); // the tape is not saved, so it does not listen
        replay(dialogs, control);

        new AbstractTape(0L, createApi(RunMode.GUI, control, null, dialogs), settings).initialize();
        verify(dialogs, control);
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
    public void testGuiWithoutOutputFileDoesNotListen() throws Exception {
        MachineControl control = createMock(MachineControl.class);
        replay(control);

        new AbstractTape(0L, createApi(RunMode.GUI, control, null, null), settings).initialize();
        verify(control);
    }
}
