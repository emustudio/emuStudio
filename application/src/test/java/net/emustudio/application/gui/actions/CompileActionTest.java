/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.actions;

import net.emustudio.application.TestCompilation;

import net.emustudio.application.TestCpu;
import net.emustudio.application.compilation.CompilerSession;
import net.emustudio.application.compilation.ProgramLoadTarget;
import net.emustudio.application.compilation.PublishedProgram;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.gui.editor.CompilerOutputPanel;
import net.emustudio.application.gui.editor.Editor;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.emulib.plugin.compiler.CompilerContext.CompiledProgramListener;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.payload.Artifact;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.memory.Memory;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.KeyEvent;
import java.beans.PropertyChangeListener;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class CompileActionTest {
    private static final Path SOURCE = Path.of("program.asm");
    private static final FileType HEX = new FileType("Intel HEX", "hex");

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private CompilerSession compilation;
    private EmulationController emulation;
    private Dialogs dialogs;
    private Editor editor;
    private Compiler compiler;
    private CompilerOutputPanel compilerOutput;
    private AtomicInteger titleUpdates;
    private final AtomicReference<PublishedProgram> publishedBuild = new AtomicReference<>();

    @Before
    public void setUp() throws Exception {
        dialogs = mock(Dialogs.class);
        editor = mock(Editor.class);
        compiler = mock(Compiler.class);
        compilation = TestCompilation.compilationWithCompiler(compiler);
        emulation = mock(EmulationController.class);
        compilerOutput = onEdt(() -> new CompilerOutputPanel(new EmuStudioGui(), editor::setPosition));
        titleUpdates = new AtomicInteger();

        doAnswer(call -> TestCompilation.compile(call)
                .thenApply(ignored -> Optional.ofNullable(publishedBuild.getAndSet(null))))
                .when(compilation).compileAsync(any(), any(), any());
        when(editor.saveFile()).thenReturn(true);
        when(editor.getCurrentFile()).thenReturn(Optional.of(SOURCE.toFile()));
    }

    @Test
    public void actionIsDisabledAndShowsErrorWhenCompilerIsMissing() throws Exception {
        compilation = TestCompilation.compilationWithCompiler(null);
        CompileAction action = newAction();

        onEdt(() -> action.actionPerformed(null));

        assertFalse(onEdt(action::isEnabled));
        verify(dialogs).showError("Compiler is not set", "Compile");
    }

    @Test
    public void diagnosticsKeepTheirPositionsAndOnlyNavigateOnActivation() throws Exception {
        SourceCodePosition position = SourceCodePosition.of(1, 2, "include.asm");
        AtomicReference<CompilerListener> listener = new AtomicReference<>();
        doAnswer(call -> {
            listener.set(call.getArgument(0));
            return null;
        }).when(compiler).addCompilerListener(any());
        doAnswer(call -> {
            var compiled = TestCompilation.compile(call);
            // Queue diagnostics while the EDT is still attaching the completion callback.
            compiled.handle((program, failure) -> null).get(5, TimeUnit.SECONDS);
            return compiled;
        }).when(compilation).compileAsync(any(), any(), any());
        doAnswer(call -> {
            listener.get().onMessage(new CompilerMessage(CompilerMessage.Type.ERROR, "First error", position));
            listener.get().onMessage(new CompilerMessage(CompilerMessage.Type.ERROR, "Second error",
                    SourceCodePosition.of(4, 0, "program.asm")));
            listener.get().onMessage(new CompilerMessage(CompilerMessage.Type.ERROR, "No source location", null));
            throw new CompileException(SourceCodePosition.of(1, 0, SOURCE.toString()), "Build failed");
        }).when(compiler).compile(SOURCE, Optional.empty());
        CompileAction action = newAction();

        compileAndWait(action);

        assertTrue(outputText().contains("ERROR  include.asm:1:3  First error"));
        assertFalse(outputText().contains("Build failed"));
        assertTrue(labels().contains("Compilation failed"));
        verify(editor, never()).setPosition(any());

        onEdt(() -> {
            JTextArea log = components(compilerOutput, JTextArea.class).get(0);
            Object enter = log.getInputMap().get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
            log.setCaretPosition(log.getText().indexOf("First error"));
            log.getActionMap().get(enter).actionPerformed(null);
            log.setCaretPosition(log.getText().indexOf("No source location"));
            log.getActionMap().get(enter).actionPerformed(null);
        });

        verify(editor).setPosition(position);
        verify(editor, times(1)).setPosition(any());
    }

    @Test
    public void loadsTheDisplayedSnapshotAndKeepsItAvailableAfterAnError() throws Exception {
        Path output = folder.newFile("program.hex").toPath();
        Path export = folder.newFile("tape.tap").toPath();
        CompiledProgram<?> snapshot = program(0x03E8, List.of(new Artifact(output, HEX),
                new Artifact(export, new FileType("Spectrum tape", "tap"))));
        var target = memoryTarget(snapshot);
        var publication = new PublishedProgram(snapshot, List.of(target));
        publishedBuild.set(publication);
        CompletableFuture<Void> firstLoad = new CompletableFuture<>();
        when(emulation.loadProgram(same(target), isNull())).thenReturn(firstLoad)
                .thenReturn(CompletableFuture.completedFuture(null));
        DebuggerSession debugger = mock(DebuggerSession.class);
        when(debugger.isSourceSteppingUnavailable()).thenReturn(true);
        when(emulation.getDebugger()).thenReturn(Optional.of(debugger));
        CompileAction action = newAction();
        AtomicInteger completedLoads = new AtomicInteger();
        onEdt(() -> action.setProgramLoaded(completedLoads::incrementAndGet));

        compileAndWait(action);

        assertTrue(labels().contains("Compiled"));
        assertTrue(labels().stream().anyMatch(text -> text.contains("program.hex") && text.contains("0x03E8")));
        assertTrue(outputText().contains("Output  " + output + " (Intel HEX)"));
        assertTrue(outputText().contains("Export  " + export + " (Spectrum tape)"));
        assertEquals(EmuStudioGui.FONT_MONOSPACED,
                onEdt(() -> components(compilerOutput, JTextArea.class).get(0).getFont()));
        assertTrue(loadIsAvailable());
        verify(emulation, never()).loadProgram(any(ProgramLoadTarget.class), any());

        Files.delete(output);
        Files.writeString(export, "changed");
        onEdt(() -> loadButton().doClick(0));

        assertTrue(labels().contains("Loading…"));
        assertFalse(loadIsAvailable());

        firstLoad.completeExceptionally(new IllegalStateException("Write failed"));

        assertTrue(labels().contains("Load failed"));
        assertTrue(outputText().contains("Could not load to memory. Write failed"));
        assertTrue(loadIsAvailable());
        assertEquals(0, completedLoads.get());

        onEdt(() -> loadButton().doClick(0));

        assertTrue(labels().contains("Loaded to memory"));
        assertTrue(outputText().contains("You can still step by instruction."));
        assertEquals(1, completedLoads.get());
        verify(emulation, times(2)).loadProgram(same(target), isNull());
    }

    @Test
    public void startingAnotherBuildWithdrawsThePreviousLoadAction() throws Exception {
        CompiledProgram<?> snapshot = program(0x0200, List.of());
        CountDownLatch finishRebuild = new CountDownLatch(1);
        publishedBuild.set(new PublishedProgram(snapshot, List.of(memoryTarget(snapshot))));
        doNothing().doAnswer(call -> {
            assertTrue(finishRebuild.await(5, TimeUnit.SECONDS));
            throw new CompileException(SourceCodePosition.of(1, 0, SOURCE.toString()), "Build failed");
        }).when(compiler).compile(SOURCE, Optional.empty());
        CompileAction action = newAction();
        compileAndWait(action);
        assertTrue(loadIsAvailable());

        CountDownLatch rebuilt = new CountDownLatch(1);
        PropertyChangeListener completion = enabledListener(rebuilt);
        try {
            onEdt(() -> {
                action.addPropertyChangeListener(completion);
                action.actionPerformed(null);
            });

            assertTrue(labels().contains("Compiling…"));
            assertFalse(loadIsAvailable());
        } finally {
            finishRebuild.countDown();
        }

        assertTrue(rebuilt.await(5, TimeUnit.SECONDS));
        onEdt(() -> action.removePropertyChangeListener(completion));
        assertTrue(labels().contains("Compilation failed"));
        assertFalse(loadIsAvailable());
    }

    @Test
    public void displaysEachNamedTargetAndInvokesOnlyTheSelectedListener() throws Exception {
        CompiledProgram<ByteCode> displayed = program(0x0100, List.of());
        @SuppressWarnings("unchecked")
        CompiledProgramListener<ByteCode> disk = mock(CompiledProgramListener.class);
        when(disk.canLoadProgram(displayed)).thenReturn(true);
        @SuppressWarnings("unchecked")
        CompiledProgramListener<ByteCode> tape = mock(CompiledProgramListener.class);
        var unavailable = new ProgramLoadTarget<>("tape", displayed, tape, false);
        var diskTarget = new ProgramLoadTarget<>("88-DCDD", displayed, disk, false);
        CompletableFuture<Void> diskLoad = new CompletableFuture<>();
        when(emulation.loadProgram(same(diskTarget), isNull())).thenAnswer(call -> {
            diskTarget.load();
            return diskLoad;
        });
        publishedBuild.set(new PublishedProgram(displayed,
                List.of(memoryTarget(displayed), diskTarget, unavailable)));
        CompileAction action = newAction();

        compileAndWait(action);

        assertTrue(loadIsAvailable());
        assertTrue(onEdt(() -> targetButton("Load to 88-DCDD").isEnabled()));
        assertFalse(onEdt(() -> targetButton("Load to tape").isEnabled()));
        verify(disk, never()).loadProgram(any());

        onEdt(() -> targetButton("Load to 88-DCDD").doClick(0));

        verify(disk).loadProgram(same(displayed));
        assertFalse(onEdt(() -> targetButton("Load to 88-DCDD").isEnabled()));

        diskLoad.cancel(false);

        assertTrue(labels().contains("Load canceled"));
        assertTrue(onEdt(() -> targetButton("Load to 88-DCDD").isEnabled()));

        doThrow(new IllegalStateException("Build failed")).when(compiler).compile(SOURCE, Optional.empty());
        compileAndWait(action);

        assertFalse(loadIsAvailable());
        assertFalse(onEdt(() -> components(compilerOutput, JButton.class).stream()
                .anyMatch(button -> button.getText().startsWith("Load to "))));
    }

    private static <C> ProgramLoadTarget<C> memoryTarget(CompiledProgram<C> program) {
        return new ProgramLoadTarget<>("memory", program, new CompiledProgramListener<>() {
            @Override public boolean canLoadProgram(CompiledProgram<C> build) { return true; }
            @Override public void loadProgram(CompiledProgram<C> build) { }
        }, true);
    }

    @Test
    public void successfulBuildDoesNotOfferLoadWithoutCompatibleMemory() throws Exception {
        CompiledProgram<?> snapshot = program(0, List.of());
        publishedBuild.set(new PublishedProgram(snapshot, List.of()));
        CompileAction action = newAction();

        compileAndWait(action);

        assertTrue(labels().contains("Compiled"));
        assertFalse(loadIsAvailable());
    }

    @Test
    public void actionDoesNotCompileWhenSaveFails() throws Exception {
        when(editor.saveFile()).thenReturn(false);
        CompileAction action = newAction();

        onEdt(() -> action.actionPerformed(null));

        assertEquals(0, titleUpdates.get());
        verify(compiler, never()).compile(any(), any());
    }

    @Test
    public void compilesTheCurrentFileWhileCpuKeepsRunning() throws Exception {
        Memory memory = mock(Memory.class);
        CPU cpu = TestCpu.mockCpu();
        CountDownLatch finishRunning = new CountDownLatch(1);
        when(cpu.execute()).thenAnswer(call -> {
            assertTrue(finishRunning.await(5, TimeUnit.SECONDS));
            return CPU.RunState.STATE_STOPPED_BREAK;
        });

        try (EmulationController execution = new EmulationController(cpu, TestCpu.context(cpu), memory, List.of())) {
            emulation = execution;
            CompileAction action = newAction();
            try {
                assertEquals(CPU.RunState.STATE_RUNNING, execution.start().get(5, TimeUnit.SECONDS));

                compileAndWait(action);

                assertTrue(labels().contains("Compiled"));
                assertEquals(1, titleUpdates.get());
                assertEquals(CPU.RunState.STATE_RUNNING, execution.getRunState());
                verify(compiler).compile(SOURCE, Optional.empty());
                verify(memory, never()).reset();
                verify(cpu, never()).reset();
                verify(cpu, never()).reset(anyInt());
            } finally {
                finishRunning.countDown();
            }
        }
    }

    @Test
    public void actionAppendsUnexpectedCompilationFailureToOutput() throws Exception {
        doThrow(new IllegalStateException("compile failed")).when(compiler).compile(SOURCE, Optional.empty());
        CompileAction action = newAction();

        compileAndWait(action);

        assertTrue(labels().contains("Compilation failed"));
        assertTrue(outputText().contains("ERROR  compile failed"));
        assertFalse(loadIsAvailable());
    }

    private CompileAction newAction() throws Exception {
        return onEdt(() -> new CompileAction(compilation, emulation, dialogs, editor, compilerOutput, titleUpdates::incrementAndGet));
    }

    private void compileAndWait(CompileAction action) throws Exception {
        CountDownLatch completed = new CountDownLatch(1);
        PropertyChangeListener listener = enabledListener(completed);
        try {
            onEdt(() -> {
                action.addPropertyChangeListener(listener);
                action.actionPerformed(null);
            });
            assertTrue("Compile action did not complete", completed.await(5, TimeUnit.SECONDS));
        } finally {
            onEdt(() -> action.removePropertyChangeListener(listener));
        }
    }

    private static PropertyChangeListener enabledListener(CountDownLatch completed) {
        return change -> {
            if ("enabled".equals(change.getPropertyName()) && Boolean.TRUE.equals(change.getNewValue())) {
                completed.countDown();
            }
        };
    }

    private static CompiledProgram<ByteCode> program(int entryPoint, List<Artifact> artifacts) {
        return new CompiledProgram<>(new ByteCode(entryPoint, new byte[]{42}), OptionalInt.of(entryPoint),
                List.of(), Map.of(), artifacts);
    }

    private JButton loadButton() {
        return targetButton("Load to memory");
    }

    private JButton targetButton(String name) {
        return components(compilerOutput, JButton.class).stream()
                .filter(button -> name.equals(button.getText())).findFirst().orElseThrow();
    }

    private boolean loadIsAvailable() throws Exception {
        return onEdt(() -> components(compilerOutput, JButton.class).stream()
                .anyMatch(button -> "Load to memory".equals(button.getText()) && button.isEnabled()));
    }

    private List<String> labels() throws Exception {
        return onEdt(() -> {
            List<String> labels = new ArrayList<>();
            components(compilerOutput, JLabel.class).forEach(label -> labels.add(label.getText()));
            return labels;
        });
    }

    private String outputText() throws Exception {
        return onEdt(() -> components(compilerOutput, JTextArea.class).get(0).getText());
    }

    private static <T extends Component> List<T> components(Container parent, Class<T> type) {
        List<T> matches = new ArrayList<>();
        for (Component component : parent.getComponents()) {
            if (type.isInstance(component)) matches.add(type.cast(component));
            if (component instanceof Container) matches.addAll(components((Container) component, type));
        }
        return matches;
    }

    private static void onEdt(Runnable task) throws Exception {
        SwingUtilities.invokeAndWait(task);
    }

    private static <T> T onEdt(Callable<T> task) throws Exception {
        FutureTask<T> result = new FutureTask<>(task);
        SwingUtilities.invokeAndWait(result);
        return result.get();
    }
}
