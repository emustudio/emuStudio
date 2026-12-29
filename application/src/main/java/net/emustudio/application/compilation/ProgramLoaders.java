/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.compilation;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.ProgramLoader;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.CompletionException;
import java.util.stream.Collectors;

/**
 * Program loaders, which plugins add to the compiler context. The user chooses one after a compilation; automation uses
 * those of the memory.
 * <p>
 * Plugins add loaders while they are initialized. The loaders which appear while a plugin is initialized belong to it.
 */
@ThreadSafe
public final class ProgramLoaders {
    private static final Logger LOGGER = LoggerFactory.getLogger(ProgramLoaders.class);

    private final EmulationController controller;
    private final Object lock = new Object();
    @GuardedBy("lock")
    private final Map<ProgramLoader<Object>, Plugin> owners = new HashMap<>();
    @GuardedBy("lock")
    private CompilerContext<Object> context;
    @GuardedBy("lock")
    private Plugin memory;
    @GuardedBy("lock")
    private Set<ProgramLoader<Object>> known = Set.of();

    /**
     * @param controller pauses the CPU while the memory takes a program
     */
    public ProgramLoaders(EmulationController controller) {
        this.controller = Objects.requireNonNull(controller);
    }

    /**
     * Finds the compiler context of the computer. Call it before the computer is initialized.
     *
     * @param computer the computer
     */
    @SuppressWarnings("unchecked")
    public void attach(VirtualComputer computer) {
        synchronized (lock) {
            context = computer.getCompiler()
                    .flatMap(compiler -> computer.findContext(compiler, CompilerContext.class))
                    .map(found -> (CompilerContext<Object>) found)
                    .orElse(null);
            memory = computer.getMemory().orElse(null);
            owners.clear();
            known = loaders().keySet();
        }
    }

    /**
     * Remembers the loaders which the plugin added while it was initialized.
     *
     * @param plugin the plugin which has just been initialized
     */
    public void initialized(Plugin plugin) {
        synchronized (lock) {
            Set<ProgramLoader<Object>> now = loaders().keySet();
            for (ProgramLoader<Object> loader : now) {
                if (!known.contains(loader)) {
                    owners.put(loader, plugin);
                }
            }
            known = now;
        }
    }

    /**
     * @return targets which can take the last compiled program now, in the order in which the loaders were added. It is
     * empty if nothing is compiled, or if the last compilation failed.
     */
    public List<Target> getTargets() {
        CompilerContext<Object> context;
        synchronized (lock) {
            context = this.context;
        }
        if (context == null) {
            return List.of();
        }
        Optional<CompiledProgram<Object>> program;
        try {
            program = context.getCompiledProgram();
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("Could not get the compiled program", e);
            return List.of();
        }
        if (program.isEmpty()) {
            return List.of();
        }
        List<Target> targets = new ArrayList<>();
        for (Map.Entry<ProgramLoader<Object>, String> entry : loaders().entrySet()) {
            if (canLoad(entry.getKey(), entry.getValue(), program.get())) {
                targets.add(new Target(entry.getValue(), entry.getKey(), program.get(), isMemory(entry.getKey())));
            }
        }
        return List.copyOf(targets);
    }

    /**
     * Loads the last compiled program with each loader of the memory which can take it. It is for automation.
     *
     * @return false if no loader of the memory took the program
     * @throws IOException if a loader failed; the message is for the user
     */
    public boolean loadToMemory() throws IOException {
        List<Target> targets = getTargets().stream().filter(Target::isMemory).collect(Collectors.toList());
        for (Target target : targets) {
            target.load();
        }
        return !targets.isEmpty();
    }

    private boolean isMemory(ProgramLoader<Object> loader) {
        synchronized (lock) {
            return memory != null && owners.get(loader) == memory;
        }
    }

    private Map<ProgramLoader<Object>, String> loaders() {
        CompilerContext<Object> context;
        synchronized (lock) {
            context = this.context;
        }
        if (context == null) {
            return Map.of();
        }
        try {
            return context.getProgramLoaders();
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("Could not get program loaders", e);
            return Map.of();
        }
    }

    private static boolean canLoad(ProgramLoader<Object> loader, String label, CompiledProgram<Object> program) {
        try {
            return loader.canLoad(program);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("Program loader \"{}\" failed", label, e);
            return false;
        }
    }

    /**
     * A compiled program and a loader which can take it.
     */
    public final class Target {
        private final String label;
        private final ProgramLoader<Object> loader;
        private final CompiledProgram<Object> program;
        private final boolean memory;

        private Target(String label, ProgramLoader<Object> loader, CompiledProgram<Object> program, boolean memory) {
            this.label = label;
            this.loader = loader;
            this.program = program;
            this.memory = memory;
        }

        /**
         * @return where the program goes, for example "memory"
         */
        public String getLabel() {
            return label;
        }

        /**
         * @return true if the memory of the computer added the loader
         */
        public boolean isMemory() {
            return memory;
        }

        public CompiledProgram<Object> getProgram() {
            return program;
        }

        /**
         * Loads the program. It does not reset the computer. If the memory takes the program, a running CPU is paused
         * first and stays paused, and the next reset starts it at the entry point of the program, or at 0 if it has none.
         * <p>
         * Other loaders do not pause the CPU: they can wait for the user, and the program does not go to the memory.
         *
         * @throws IOException if the program could not be loaded; the message is for the user
         */
        public void load() throws IOException {
            if (!memory) {
                callLoader();
                return;
            }
            try {
                controller.changePaused(() -> {
                    callLoader();
                    controller.setProgramStart(program.getEntryPoint().orElse(0));
                    return null;
                }).join();
            } catch (CompletionException e) {
                Throwable cause = e.getCause();
                throw cause instanceof IOException ? (IOException) cause : new IOException(cause.getMessage(), cause);
            }
        }

        private void callLoader() throws IOException {
            try {
                loader.load(program);
            } catch (RuntimeException | LinkageError e) {
                LOGGER.error("Program loader \"{}\" failed", label, e);
                throw new IOException("Unexpected error: " + e, e);
            }
        }
    }
}
