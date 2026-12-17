/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.compilation;

import net.emustudio.application.ApplicationApiImpl;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.application.virtualcomputer.TestComputer;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.compiler.AbstractCompilerContext;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.CompilerContext.CompiledProgramListener;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.memory.Memory;
import org.junit.Before;
import org.junit.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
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
    private static final Path SOURCE = Path.of("source.asm");
    private static final Optional<Path> OUTPUT = Optional.of(Path.of("program.hex"));
    private static final CompilerListener IGNORE_MESSAGES = message -> {};

    private final CompiledProgram<String> listing = programOf("Listing");
    private final CompiledProgram<ByteCode> original = programAt(0x10);
    private final CompiledProgram<ByteCode> newer = programAt(0x20);

    private final Compiler compiler = mock(Compiler.class);
    private final ProgramMemory memory = mock(ProgramMemory.class);
    private final List<CompiledProgram<ByteCode>> loaded = new ArrayList<>();
    private final ProgramContext<String> listingOutput = new ProgramContext<>(String.class);
    private final ProgramContext<ByteCode> binaryOutput = new ProgramContext<>(ByteCode.class);

    @Before
    public void setUp() {
        when(memory.canLoadProgram(any())).thenReturn(true);
        doAnswer(call -> loaded.add(call.getArgument(0))).when(memory).loadProgram(any());
        binaryOutput.addCompiledProgramListener("RAM", memory);
        listingOutput.addCompiledProgramListener("listing", new CompiledProgramListener<>() {
            @Override
            public boolean canLoadProgram(CompiledProgram<String> program) {
                return "Listing".equals(program.getPayload());
            }

            @Override
            public void loadProgram(CompiledProgram<String> program) {
                fail("Loading for execution must write only the memory");
            }
        });
    }

    @Test(timeout = 5000)
    public void closeWaitsForTheRunningCompilationThenRejectsNewOnes() throws Exception {
        CountDownLatch building = new CountDownLatch(1);
        CountDownLatch finishBuild = new CountDownLatch(1);
        doAnswer(call -> {
            building.countDown();
            assertTrue(finishBuild.await(2, TimeUnit.SECONDS));
            return null;
        }).when(compiler).compile(SOURCE, OUTPUT);
        CompilerSession session = new CompilerSession(compiler, null, List.of());
        CompletableFuture<Optional<PublishedProgram>> build = session.compileAsync(SOURCE, OUTPUT, IGNORE_MESSAGES);

        assertTrue(building.await(2, TimeUnit.SECONDS));
        CompletableFuture<Void> closed = CompletableFuture.runAsync(session::close);
        assertThrows(TimeoutException.class, () -> closed.get(100, TimeUnit.MILLISECONDS));
        finishBuild.countDown();

        assertEquals(Optional.empty(), build.get(2, TimeUnit.SECONDS));
        closed.get(2, TimeUnit.SECONDS);
        assertTrue(session.compileAsync(SOURCE, OUTPUT, IGNORE_MESSAGES).isCompletedExceptionally());
        var lifecycle = inOrder(compiler);
        lifecycle.verify(compiler).addCompilerListener(IGNORE_MESSAGES);
        lifecycle.verify(compiler).compile(SOURCE, OUTPUT);
        lifecycle.verify(compiler).removeCompilerListener(IGNORE_MESSAGES);
        verify(compiler, never()).destroy();
    }

    @Test
    public void compilingWithoutCompilerFails() {
        CompilerSession session = new CompilerSession(null, null, List.of());

        assertTrue(session.compileAsync(SOURCE, OUTPUT, IGNORE_MESSAGES).isCompletedExceptionally());
    }

    @Test
    public void buildOffersOnlyProgramsPublishedDuringIt() throws Exception {
        CompilerSession session = new CompilerSession(compiler, memory, List.of(listingOutput, binaryOutput));
        compilerPublishes(listing, original);

        PublishedProgram first = session.compileAsync(SOURCE, OUTPUT, IGNORE_MESSAGES).get(2, TimeUnit.SECONDS).orElseThrow();
        doNothing().when(compiler).compile(SOURCE, OUTPUT);
        PublishedProgram unchanged = session.compileAsync(SOURCE, OUTPUT, IGNORE_MESSAGES).get(2, TimeUnit.SECONDS).orElseThrow();

        assertSame(original, first.getProgram().orElseThrow());
        assertTrue(first.isLoadable());
        assertEquals(Set.of("RAM", "listing"), enabledTargets(first));
        assertEquals(Optional.empty(), unchanged.getProgram());
        assertEquals(Set.of(), enabledTargets(unchanged));
    }

    @Test(timeout = 5000)
    public void queuedLoadWritesTheBuildItWasGivenEvenAfterANewerBuild() throws Exception {
        CPU cpu = mockCpu();
        CountDownLatch resetting = new CountDownLatch(1);
        CountDownLatch finishReset = new CountDownLatch(1);
        doAnswer(call -> {
            resetting.countDown();
            assertTrue(finishReset.await(2, TimeUnit.SECONDS));
            return null;
        }).when(cpu).reset(0x10);
        ContextPoolImpl contexts = new ContextPoolImpl(0);
        contexts.register(1, "listing", listingOutput, CompilerContext.class);
        contexts.register(1, binaryOutput, CompilerContext.class);
        contexts.register(2, context(cpu), CPUContext.class);
        compilerPublishes(listing, original);

        try (VirtualComputer computer = TestComputer.of(mock(ComputerConfig.class),
                plugin("compiler", compiler), plugin("cpu", cpu), plugin("memory", memory))) {
            computer.initialize(contexts);
            try (EmulationController emulation = EmulationController.create(computer, contexts,
                    new ApplicationApiImpl(contexts, mock(Dialogs.class), null));
                 CompilerSession compilation = CompilerSession.create(computer, contexts)) {
                PublishedProgram build = compilation.compileAsync(SOURCE, OUTPUT, IGNORE_MESSAGES)
                        .get(2, TimeUnit.SECONDS).orElseThrow();
                CompletableFuture<Void> firstLoad = emulation.loadProgram(build, null);
                assertTrue(resetting.await(2, TimeUnit.SECONDS));
                CompletableFuture<Void> queuedLoad = emulation.loadProgram(build, null);

                compilerPublishes(null, newer);
                PublishedProgram newerBuild = compilation.compileAsync(SOURCE, OUTPUT, IGNORE_MESSAGES)
                        .get(2, TimeUnit.SECONDS).orElseThrow();
                finishReset.countDown();
                firstLoad.get(2, TimeUnit.SECONDS);
                queuedLoad.get(2, TimeUnit.SECONDS);

                assertEquals(List.of(original, original), loaded);
                assertSame(newer, newerBuild.getProgram().orElseThrow());
                assertEquals(Set.of("RAM"), enabledTargets(newerBuild));
            }
        }
    }

    /** Each build publishes the listing (if any) and then the binary program. */
    private void compilerPublishes(CompiledProgram<String> listingProgram, CompiledProgram<ByteCode> binaryProgram)
            throws Exception {
        doAnswer(call -> {
            if (listingProgram != null) listingOutput.publish(listingProgram);
            binaryOutput.publish(binaryProgram);
            return null;
        }).when(compiler).compile(SOURCE, OUTPUT);
    }

    private static Set<String> enabledTargets(PublishedProgram build) {
        return build.getTargets().stream().filter(target -> target.enabled).map(target -> target.name)
                .collect(Collectors.toSet());
    }

    private static CompiledProgram<String> programOf(String text) {
        return new CompiledProgram<>(text, OptionalInt.empty(), List.of(), Map.of(), List.of());
    }

    private static CompiledProgram<ByteCode> programAt(int address) {
        return new CompiledProgram<>(new ByteCode(address, new byte[] {0x76}), OptionalInt.of(address),
                List.of(), Map.of(), List.of());
    }

    private interface ProgramMemory extends Memory, CompiledProgramListener<ByteCode> {
    }

    /** Compiler context that keeps whatever the test publishes; unlike a real compiler, a build never clears it. */
    private static final class ProgramContext<C> extends AbstractCompilerContext<C> {
        private final Class<C> payload;

        ProgramContext(Class<C> payload) {
            this.payload = payload;
        }

        void publish(CompiledProgram<C> program) {
            setCompiledProgram(program);
        }

        @Override
        public Class<C> getPayloadClass() {
            return payload;
        }

        @Override
        public String getName() {
            return payload.getSimpleName() + " program";
        }
    }
}
