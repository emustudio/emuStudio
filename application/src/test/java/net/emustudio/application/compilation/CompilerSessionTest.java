/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.compilation;

import net.emustudio.application.ApplicationApiImpl;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.application.virtualcomputer.TestComputer;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;
import net.emustudio.emulib.plugin.compiler.AbstractCompilerContext;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.memory.Memory;
import org.junit.Test;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

import static net.emustudio.application.TestCpu.context;
import static net.emustudio.application.TestCpu.mockCpu;
import static net.emustudio.application.virtualcomputer.TestComputer.plugin;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class CompilerSessionTest {

    @Test
    public void closeWaitsForTheRunningCompilationAndRejectsNewOnes() throws Exception {
        Compiler compiler = mock(Compiler.class);
        CountDownLatch buildStarted = new CountDownLatch(1);
        CountDownLatch finishBuild = new CountDownLatch(1);
        CountDownLatch closeStarted = new CountDownLatch(1);
        CompilerSession session = new CompilerSession(compiler, null, List.of());

        Path source = Path.of("source.asm");
        CompilerListener listener = mock(CompilerListener.class);
        doAnswer(call -> {
            buildStarted.countDown();
            try {
                if (!finishBuild.await(2, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting to finish the build");
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(stopped);
            }
            return null;
        }).when(compiler).compile(source, Optional.empty());
        CompletableFuture<Optional<PublishedProgram>> compilation =
                session.compileAsync(source, Optional.empty(), listener);
        try {
            assertTrue(buildStarted.await(2, TimeUnit.SECONDS));
            CompletableFuture<Void> closed = CompletableFuture.runAsync(() -> {
                closeStarted.countDown();
                session.close();
            });
            assertTrue(closeStarted.await(2, TimeUnit.SECONDS));

            assertThrows(TimeoutException.class, () -> closed.get(100, TimeUnit.MILLISECONDS));

            finishBuild.countDown();
            assertTrue(compilation.get(2, TimeUnit.SECONDS).isEmpty());
            closed.get(2, TimeUnit.SECONDS);
            var lifecycle = inOrder(compiler);
            lifecycle.verify(compiler).addCompilerListener(listener);
            lifecycle.verify(compiler).compile(source, Optional.empty());
            lifecycle.verify(compiler).removeCompilerListener(listener);
            verify(compiler, never()).destroy();
            assertTrue(session.compileAsync(source, Optional.empty(), listener).isCompletedExceptionally());
        } finally {
            finishBuild.countDown();
            session.close();
        }
    }

    @Test
    public void compilingWithoutCompilerFails() {
        CompletableFuture<Optional<PublishedProgram>> compilation = new CompilerSession(null, null, List.of())
                .compileAsync(Path.of("source.asm"), Optional.empty(), message -> {});

        assertTrue(compilation.isCompletedExceptionally());
    }

    @Test
    public void queuedLoadUsesTheOriginallyAcceptedSnapshotAfterAnotherBuild() throws Exception {
        CompiledProgram<ByteCode> original = compiledProgramAt(0x10);
        CompiledProgram<ByteCode> next = compiledProgramAt(0x20);
        PublishingCompiler publisher = new PublishingCompiler();
        Compiler compiler = mock(Compiler.class, org.mockito.AdditionalAnswers.delegatesTo(publisher));
        Path source = Path.of("source.asm");
        Path unchanged = Path.of("unchanged.asm");
        Optional<Path> output = Optional.of(Path.of("program.hex"));
        CompilerListener listener = message -> {};
        doNothing().when(compiler).compile(unchanged, output);
        CPU cpu = mockCpu();
        CountDownLatch resetStarted = new CountDownLatch(1);
        CountDownLatch finishReset = new CountDownLatch(1);
        doAnswer(call -> {
            resetStarted.countDown();
            assertTrue(finishReset.await(2, TimeUnit.SECONDS));
            return null;
        }).when(cpu).reset(0x10);
        AbstractCompilerContext<ByteCode> compilerOutput = new AbstractCompilerContext<>() {
            @Override
            public Class<ByteCode> getPayloadClass() {
                return ByteCode.class;
            }

            @Override
            public String getName() {
                return "Compiler program";
            }

        };
        List<CompiledProgram<ByteCode>> loaded = new ArrayList<>();
        ProgramMemory memory = mock(ProgramMemory.class);
        when(memory.canLoadProgram(any())).thenReturn(true);
        doAnswer(call -> {
            loaded.add(call.getArgument(0));
            return null;
        }).when(memory).loadProgram(any());
        compilerOutput.addCompiledProgramListener("RAM", memory);
        AbstractCompilerContext<String> textOutput = new AbstractCompilerContext<>() {
            @Override
            public Class<String> getPayloadClass() {
                return String.class;
            }

            @Override
            public String getName() {
                return "Text program";
            }
        };
        textOutput.addCompiledProgramListener("listing", new CompilerContext.CompiledProgramListener<>() {
            @Override
            public boolean canLoadProgram(CompiledProgram<String> program) {
                return "Listing".equals(program.getPayload());
            }

            @Override
            public void loadProgram(CompiledProgram<String> program) {
                fail("An execution load must only write the selected execution target");
            }
        });
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.register(1, "listing", textOutput, CompilerContext.class);
        contexts.register(1, compilerOutput, CompilerContext.class);
        contexts.register(2, context(cpu), CPUContext.class);

        try (VirtualComputer computer = TestComputer.of(mock(ComputerConfig.class),
                plugin("compiler", compiler), plugin("cpu", cpu), plugin("memory", memory))) {
            computer.initialize(contexts);
            try (EmulationController emulation = EmulationController.create(computer, contexts,
                    new ApplicationApiImpl(contexts, mock(Dialogs.class), null));
                 CompilerSession compilation = CompilerSession.create(computer, contexts)) {
                publisher.buildAction = () -> {
                    publisher.publish(textOutput, new CompiledProgram<>("Listing", OptionalInt.empty(), List.of(),
                            Map.of(), List.of()));
                    publisher.publish(compilerOutput, original);
                };
                PublishedProgram build = compilation.compileAsync(source, output, listener)
                        .get(2, TimeUnit.SECONDS).orElseThrow();
                assertSame(original, build.getProgram().orElseThrow());
                assertTrue(build.isLoadable());
                assertEquals(Set.of("RAM", "listing"), build.getTargets().stream().filter(target -> target.enabled)
                        .map(target -> target.name).collect(Collectors.toSet()));
                var unchangedPublication = compilation.compileAsync(unchanged, output, listener)
                        .get(2, TimeUnit.SECONDS).orElseThrow();
                assertTrue(unchangedPublication.getProgram().isEmpty());
                assertTrue(unchangedPublication.getTargets().stream().noneMatch(target -> target.enabled));
                publisher.buildAction = () -> {};
                var noPublication = compilation.compileAsync(source, output, listener)
                        .get(2, TimeUnit.SECONDS).orElseThrow();
                assertTrue(noPublication.getProgram().isEmpty());
                assertTrue(noPublication.getTargets().stream().noneMatch(target -> target.enabled));
                var firstLoad = emulation.loadProgram(build, null);
                try {
                    assertTrue(resetStarted.await(2, TimeUnit.SECONDS));

                    var queuedLoad = emulation.loadProgram(build, null);
                    publisher.buildAction = () -> publisher.publish(compilerOutput, next);
                    PublishedProgram nextBuild = compilation.compileAsync(source, output, listener)
                            .get(2, TimeUnit.SECONDS).orElseThrow();
                    finishReset.countDown();
                    firstLoad.get(2, TimeUnit.SECONDS);
                    queuedLoad.get(2, TimeUnit.SECONDS);

                    assertEquals(List.of(original, original), loaded);
                    assertSame(next, nextBuild.getProgram().orElseThrow());
                    assertTrue(nextBuild.isLoadable());
                    assertEquals(List.of("RAM"), nextBuild.getTargets().stream().filter(target -> target.enabled)
                            .map(target -> target.name).collect(Collectors.toList()));
                } finally {
                    finishReset.countDown();
                }
            }
        }
    }

    private interface ProgramMemory extends Memory, CompilerContext.CompiledProgramListener<ByteCode> {
    }

    private static CompiledProgram<ByteCode> compiledProgramAt(int address) {
        return new CompiledProgram<>(new ByteCode(address, new byte[] {0x76}), OptionalInt.of(address),
                List.of(), Map.of(), List.of());
    }

    private static final class PublishingCompiler extends AbstractCompiler {
        private Runnable buildAction;

        private PublishingCompiler() {
            super(1L, ApplicationApi.UNAVAILABLE, PluginSettings.UNAVAILABLE);
        }

        private <C> void publish(AbstractCompilerContext<C> context, CompiledProgram<C> program) {
            publishProgram(context, program);
        }

        @Override protected void compile(Path inputPath, Path outputPath) {
            buildAction.run();
        }
        @Override public LexicalAnalyzer createLexer() { return null; }
        @Override public List<FileType> getSourceFileTypes() { return List.of(); }
        @Override public List<FileType> getOutputFileTypes() { return List.of(); }
    }
}
