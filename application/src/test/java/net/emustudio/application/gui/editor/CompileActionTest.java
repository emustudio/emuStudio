/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.application.TestCompilation;
import net.emustudio.application.TestCpu;
import net.emustudio.application.compilation.CompilerSession;
import net.emustudio.application.compilation.ProgramLoadTarget;
import net.emustudio.application.compilation.PublishedProgram;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerContext.CompiledProgramListener;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class CompileActionTest extends AbstractSwingTest {
    private static final Path SOURCE = Path.of("program.asm");
    private static final SourceCodePosition BUILD_FAILURE_POSITION = SourceCodePosition.of(1, 0, SOURCE.toString());

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final Dialogs dialogs = mock(Dialogs.class);
    private final Editor editor = mock(Editor.class);
    private final Compiler compiler = mock(Compiler.class);
    private final List<SourceCodePosition> navigatedTo = new ArrayList<>();
    private final AtomicInteger titleUpdates = new AtomicInteger();
    private final AtomicReference<PublishedProgram> nextPublication = new AtomicReference<>();
    private final CompilerSession compilation = TestCompilation.compilationWithCompiler(compiler);
    private EmulationController emulation = mock(EmulationController.class);
    private CompilerOutputPanel compilerOutput;

    @Before
    public void setUp() throws Throwable {
        compilerOutput = onEdt(() -> new CompilerOutputPanel(new EmuStudioGui(), navigatedTo::add));
        doAnswer(call -> TestCompilation.compile(call).thenApply(ignored -> Optional.ofNullable(nextPublication.getAndSet(null))))
                .when(compilation).compileAsync(any(), any(), any());
        when(editor.saveFile()).thenReturn(true);
        when(editor.getCurrentFile()).thenReturn(Optional.of(SOURCE.toFile()));
    }

    @Test
    public void compilingNeedsCompilerAndSavedSource() throws Exception {
        CompileAction withoutCompiler = action(TestCompilation.compilationWithCompiler(null));
        CompileAction unsaved = action(compilation);
        when(editor.saveFile()).thenReturn(false);

        runOnEdt(() -> {
            withoutCompiler.actionPerformed(null);
            unsaved.actionPerformed(null);
        });

        assertFalse(onEdt(withoutCompiler::isEnabled));
        verify(dialogs).showError("Compiler is not set", "Compile");
        assertEquals(0, titleUpdates.get());
        verify(compiler, never()).compile(any(), any());
    }

    @Test
    public void compilesCurrentFileWhileCpuKeepsRunning() throws Exception {
        Memory memory = mock(Memory.class);
        CPU cpu = TestCpu.mockCpu();
        CountDownLatch stopCpu = new CountDownLatch(1);
        when(cpu.execute()).thenAnswer(call -> {
            assertTrue(stopCpu.await(5, TimeUnit.SECONDS));
            return CPU.RunState.STATE_STOPPED_BREAK;
        });
        try (EmulationController running = new EmulationController(cpu, TestCpu.context(cpu), memory, List.of())) {
            emulation = running;
            CompileAction action = action(compilation);
            try {
                assertEquals(CPU.RunState.STATE_RUNNING, running.start().get(5, TimeUnit.SECONDS));

                compileAndWait(action);

                assertTrue(labels().contains("Compiled"));
                assertEquals(1, titleUpdates.get());
                assertEquals(CPU.RunState.STATE_RUNNING, running.getRunState());
                verify(compiler).compile(SOURCE, Optional.empty());
                verify(memory, never()).reset();
                verify(cpu, never()).reset();
                verify(cpu, never()).reset(anyInt());
            } finally {
                stopCpu.countDown();
            }
        }
    }

    @Test
    public void diagnosticsKeepTheirPositionsAndNavigateOnlyWhenActivated() throws Exception {
        SourceCodePosition includePosition = SourceCodePosition.of(1, 2, "include.asm");
        AtomicReference<CompilerListener> listener = new AtomicReference<>();
        doAnswer(call -> {
            listener.set(call.getArgument(0));
            return null;
        }).when(compiler).addCompilerListener(any());
        doAnswer(call -> {
            CompletableFuture<?> compiled = TestCompilation.compile(call);
            // Queue diagnostics while the EDT is still attaching the completion callback.
            compiled.handle((program, failure) -> null).get(5, TimeUnit.SECONDS);
            return compiled;
        }).when(compilation).compileAsync(any(), any(), any());
        doAnswer(call -> {
            listener.get().onMessage(new CompilerMessage(CompilerMessage.Type.ERROR, "First error", includePosition));
            listener.get().onMessage(new CompilerMessage(CompilerMessage.Type.ERROR, "Second error", SourceCodePosition.of(4, 0, "program.asm")));
            listener.get().onMessage(new CompilerMessage(CompilerMessage.Type.ERROR, "No source location", null));
            throw new CompileException(BUILD_FAILURE_POSITION, "Build failed");
        }).when(compiler).compile(SOURCE, Optional.empty());

        compileAndWait(action(compilation));
        List<SourceCodePosition> navigatedBeforeActivation = List.copyOf(navigatedTo);
        runOnEdt(() -> {
            activateLogLine("First error");
            activateLogLine("No source location");
        });

        assertTrue(outputText().contains("ERROR  include.asm:1:3  First error"));
        assertFalse(outputText().contains("Build failed"));
        assertTrue(labels().contains("Compilation failed"));
        assertEquals(List.of(), navigatedBeforeActivation);
        assertEquals(List.of(includePosition), navigatedTo);
    }

    @Test
    public void successfulBuildOffersLoadOfDisplayedSnapshotAndRecoversFromFailedLoad() throws Exception {
        Path output = folder.newFile("program.hex").toPath();
        Path export = folder.newFile("tape.tap").toPath();
        CompiledProgram<?> snapshot = program(0x03E8, List.of(new Artifact(output, new FileType("Intel HEX", "hex")),
                new Artifact(export, new FileType("Spectrum tape", "tap"))));
        ProgramLoadTarget<?> memory = memoryTarget(snapshot);
        nextPublication.set(new PublishedProgram(snapshot, List.of(memory)));
        CompletableFuture<Void> firstLoad = new CompletableFuture<>();
        when(emulation.loadProgram(same(memory), isNull())).thenReturn(firstLoad, CompletableFuture.completedFuture(null));
        DebuggerSession debugger = mock(DebuggerSession.class);
        when(debugger.isSourceSteppingUnavailable()).thenReturn(true);
        when(emulation.getDebugger()).thenReturn(Optional.of(debugger));
        CompileAction action = action(compilation);
        AtomicInteger programLoads = new AtomicInteger();
        runOnEdt(() -> action.setProgramLoaded(programLoads::incrementAndGet));

        // A finished build summarizes its artifacts but does not load anything by itself.
        compileAndWait(action);

        assertTrue(labels().contains("Compiled"));
        assertTrue(labels().stream().anyMatch(text -> text.contains("program.hex") && text.contains("0x03E8")));
        assertTrue(outputText().contains("Output  " + output + " (Intel HEX)"));
        assertTrue(outputText().contains("Export  " + export + " (Spectrum tape)"));
        assertEquals(EmuStudioGui.FONT_MONOSPACED, onEdt(() -> log().getFont()));
        assertTrue(loadEnabled("Load to memory"));
        verify(emulation, never()).loadProgram(any(ProgramLoadTarget.class), any());

        // Loading uses the displayed snapshot even after its files changed on disk.
        Files.delete(output);
        Files.writeString(export, "changed");
        triggerButton(loadButton("Load to memory"));

        assertTrue(labels().contains("Loading…"));
        assertFalse(loadEnabled("Load to memory"));

        firstLoad.completeExceptionally(new IllegalStateException("Write failed"));

        assertTrue(labels().contains("Load failed"));
        assertTrue(outputText().contains("Could not load to memory. Write failed"));
        assertTrue(loadEnabled("Load to memory"));
        assertEquals(0, programLoads.get());

        // The snapshot stays available, so a retry can succeed.
        triggerButton(loadButton("Load to memory"));

        assertTrue(labels().contains("Loaded to memory"));
        assertTrue(outputText().contains("You can still step by instruction."));
        assertEquals(1, programLoads.get());
        verify(emulation, times(2)).loadProgram(same(memory), isNull());
    }

    @Test
    public void namedTargetsLoadOnlyThroughTheirOwnListener() throws Exception {
        CompiledProgram<ByteCode> snapshot = program(0x0100, List.of());
        CompiledProgramListener<ByteCode> disk = programListener();
        CompiledProgramListener<ByteCode> tape = programListener();
        when(disk.canLoadProgram(snapshot)).thenReturn(true);
        ProgramLoadTarget<ByteCode> diskTarget = new ProgramLoadTarget<>("88-DCDD", snapshot, disk, false);
        ProgramLoadTarget<ByteCode> tapeTarget = new ProgramLoadTarget<>("tape", snapshot, tape, false);
        CompletableFuture<Void> diskLoad = new CompletableFuture<>();
        when(emulation.loadProgram(same(diskTarget), isNull())).thenAnswer(call -> {
            diskTarget.load();
            return diskLoad;
        });
        nextPublication.set(new PublishedProgram(snapshot, List.of(memoryTarget(snapshot), diskTarget, tapeTarget)));
        CompileAction action = action(compilation);

        compileAndWait(action);

        assertTrue(loadEnabled("Load to memory"));
        assertTrue(loadEnabled("Load to 88-DCDD"));
        assertFalse(loadEnabled("Load to tape"));

        triggerButton(loadButton("Load to 88-DCDD"));

        verify(disk).loadProgram(same(snapshot));
        verify(tape, never()).loadProgram(any());
        assertFalse(loadEnabled("Load to 88-DCDD"));

        diskLoad.cancel(false);

        assertTrue(labels().contains("Load canceled"));
        assertTrue(loadEnabled("Load to 88-DCDD"));
    }

    @Test
    public void loadIsOfferedOnlyForSuccessfulBuildWithLoadTargets() throws Exception {
        nextPublication.set(new PublishedProgram(program(0, List.of()), List.of()));
        CompileAction action = action(compilation);
        compileAndWait(action);
        List<String> labelsWithoutTargets = labels();
        doThrow(new IllegalStateException("compile failed")).when(compiler).compile(SOURCE, Optional.empty());

        compileAndWait(action);

        assertTrue(labelsWithoutTargets.contains("Compiled"));
        assertTrue(labels().contains("Compilation failed"));
        assertTrue(outputText().contains("ERROR  compile failed"));
        assertEquals(List.of(), loadButtonTexts());
    }

    @Test
    public void startingAnotherBuildWithdrawsPreviousLoadButtons() throws Exception {
        CompiledProgram<?> snapshot = program(0x0200, List.of());
        nextPublication.set(new PublishedProgram(snapshot, List.of(memoryTarget(snapshot))));
        CountDownLatch finishRebuild = new CountDownLatch(1);
        doNothing().doAnswer(call -> {
            assertTrue(finishRebuild.await(5, TimeUnit.SECONDS));
            throw new CompileException(BUILD_FAILURE_POSITION, "Build failed");
        }).when(compiler).compile(SOURCE, Optional.empty());
        CompileAction action = action(compilation);
        compileAndWait(action);
        List<String> buttonsAfterFirstBuild = loadButtonTexts();
        CountDownLatch rebuilt = new CountDownLatch(1);
        runOnEdt(() -> action.addPropertyChangeListener(reenabled(rebuilt)));

        runOnEdt(() -> action.actionPerformed(null));
        List<String> labelsWhileRebuilding = labels();
        List<String> buttonsWhileRebuilding = loadButtonTexts();
        finishRebuild.countDown();

        assertEquals(List.of("Load to memory"), buttonsAfterFirstBuild);
        assertTrue(labelsWhileRebuilding.contains("Compiling…"));
        assertEquals(List.of(), buttonsWhileRebuilding);
        assertTrue(rebuilt.await(5, TimeUnit.SECONDS));
        assertTrue(labels().contains("Compilation failed"));
        assertEquals(List.of(), loadButtonTexts());
    }

    private CompileAction action(CompilerSession compilation) {
        return onEdt(() -> new CompileAction(compilation, emulation, dialogs, editor, compilerOutput, titleUpdates::incrementAndGet));
    }

    private void compileAndWait(CompileAction action) throws InterruptedException {
        CountDownLatch completed = new CountDownLatch(1);
        PropertyChangeListener listener = reenabled(completed);
        runOnEdt(() -> {
            action.addPropertyChangeListener(listener);
            action.actionPerformed(null);
        });
        try {
            assertTrue("Compile action did not complete", completed.await(5, TimeUnit.SECONDS));
        } finally {
            runOnEdt(() -> action.removePropertyChangeListener(listener));
        }
    }

    private static PropertyChangeListener reenabled(CountDownLatch latch) {
        return change -> {
            if ("enabled".equals(change.getPropertyName()) && Boolean.TRUE.equals(change.getNewValue())) {
                latch.countDown();
            }
        };
    }

    private static CompiledProgram<ByteCode> program(int entryPoint, List<Artifact> artifacts) {
        return new CompiledProgram<>(new ByteCode(entryPoint, new byte[]{42}), OptionalInt.of(entryPoint),
                List.of(), Map.of(), artifacts);
    }

    private static <C> ProgramLoadTarget<C> memoryTarget(CompiledProgram<C> program) {
        return new ProgramLoadTarget<>("memory", program, new CompiledProgramListener<>() {
            @Override
            public boolean canLoadProgram(CompiledProgram<C> build) {
                return true;
            }

            @Override
            public void loadProgram(CompiledProgram<C> build) {
            }
        }, true);
    }

    @SuppressWarnings("unchecked")
    private static CompiledProgramListener<ByteCode> programListener() {
        return mock(CompiledProgramListener.class);
    }

    private void activateLogLine(String text) {
        JTextArea log = log();
        log.setCaretPosition(log.getText().indexOf(text));
        log.getActionMap().get(log.getInputMap().get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0))).actionPerformed(null);
    }

    private JTextArea log() {
        return findComponent(compilerOutput, JTextArea.class, any -> true);
    }

    private String outputText() {
        return onEdt(() -> log().getText());
    }

    private List<String> labels() {
        return onEdt(() -> components(compilerOutput, JLabel.class).stream().map(JLabel::getText).collect(Collectors.toList()));
    }

    private JButton loadButton(String text) {
        return findButton(compilerOutput, text);
    }

    private boolean loadEnabled(String text) {
        return onEdt(() -> loadButton(text).isEnabled());
    }

    private List<String> loadButtonTexts() {
        return onEdt(() -> components(compilerOutput, JButton.class).stream()
                .map(JButton::getText)
                .filter(text -> text.startsWith("Load to "))
                .collect(Collectors.toList()));
    }

    private static <T extends Component> List<T> components(Container parent, Class<T> type) {
        List<T> matches = new ArrayList<>();
        for (Component component : parent.getComponents()) {
            if (type.isInstance(component)) matches.add(type.cast(component));
            if (component instanceof Container) matches.addAll(components((Container) component, type));
        }
        return matches;
    }
}
