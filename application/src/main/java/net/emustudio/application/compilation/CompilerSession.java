/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.compilation;

import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.memory.Memory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Runs compilations one at a time, independently of the CPU, and collects what each one published.
 * Closing waits for the running compilation, so the compiler stays alive until it finishes.
 */
public class CompilerSession implements AutoCloseable {
    private final Compiler compiler;
    private final Memory memory;
    private final List<CompilerContext<?>> contexts;
    private CompletableFuture<Void> finished = CompletableFuture.completedFuture(null);
    private boolean closed;

    public CompilerSession(Compiler compiler, Memory memory, List<CompilerContext<?>> contexts) {
        this.compiler = compiler;
        this.memory = memory;
        this.contexts = List.copyOf(contexts);
    }

    /** Creates the session for an initialized virtual computer. */
    public static CompilerSession create(VirtualComputer computer, ContextPoolImpl contexts) {
        Compiler compiler = computer.getCompiler().orElse(null);
        List<CompilerContext<?>> published = compiler == null ? List.of() : contexts
                .ownedContexts(computer.pluginId(compiler), CompilerContext.class)
                .<CompilerContext<?>>map(context -> context)
                .collect(Collectors.toUnmodifiableList());
        return new CompilerSession(compiler, computer.getMemory().orElse(null), published);
    }

    public Optional<Compiler> getCompiler() {
        return Optional.ofNullable(compiler);
    }

    public synchronized CompletableFuture<Optional<PublishedProgram>> compileAsync(
            Path source, Optional<Path> output, CompilerListener listener) {
        if (closed) return CompletableFuture.failedFuture(new IllegalStateException("Compiler session is closed"));
        if (compiler == null) return CompletableFuture.failedFuture(new IllegalStateException("Compiler is not set"));
        CompletableFuture<Optional<PublishedProgram>> result = finished.thenApplyAsync(
                ignored -> compile(source, output, listener));
        finished = result.handle((outcome, failure) -> null);
        return result.copy();
    }

    private Optional<PublishedProgram> compile(Path source, Optional<Path> output, CompilerListener listener) {
        Map<CompilerContext<?>, CompiledProgram<?>> previousPrograms = new IdentityHashMap<>();
        contexts.forEach(context -> context.getCompiledProgram()
                .ifPresent(program -> previousPrograms.put(context, program)));
        compiler.addCompilerListener(listener);
        try {
            compiler.compile(source, output);
        } finally {
            compiler.removeCompilerListener(listener);
        }

        List<ProgramLoadTarget<?>> targets = new ArrayList<>();
        CompiledProgram<?> firstProgram = null;
        for (CompilerContext<?> context : contexts) {
            CompiledProgram<?> program = collectProgram(context, previousPrograms.get(context), targets);
            if (firstProgram == null) firstProgram = program;
        }
        if (firstProgram == null && targets.isEmpty()) return Optional.empty();
        return Optional.of(new PublishedProgram(firstProgram, targets));
    }

    private <C> CompiledProgram<C> collectProgram(CompilerContext<C> context, CompiledProgram<?> previous,
                                                  List<ProgramLoadTarget<?>> targets) {
        CompiledProgram<C> program = context.getCompiledProgram().filter(current -> current != previous).orElse(null);
        context.getCompiledProgramListeners().forEach((listener, name) ->
                targets.add(new ProgramLoadTarget<>(name, program, listener, listener == memory)));
        return program;
    }

    /** Rejects new compilations and waits for the running one. */
    @Override
    public void close() {
        CompletableFuture<Void> pending;
        synchronized (this) {
            closed = true;
            pending = finished;
        }
        pending.join();
    }
}
