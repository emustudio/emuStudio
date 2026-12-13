/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext.CompiledProgramListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** A registered target bound to the exact publication from its compiler context. */
public final class ProgramLoadTarget<C> {
    private static final Logger LOGGER = LoggerFactory.getLogger(ProgramLoadTarget.class);

    public final String name;
    public final CompiledProgram<C> program;
    public final boolean enabled;
    private final CompiledProgramListener<C> listener;

    public ProgramLoadTarget(String name, CompiledProgram<C> program, CompiledProgramListener<C> listener) {
        this.name = name;
        this.program = program;
        this.listener = listener;
        this.enabled = program != null && canLoad();
    }

    private boolean canLoad() {
        try {
            return listener.canLoadProgram(program);
        } catch (VirtualMachineError | ThreadDeath fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            LOGGER.warn("Could not check compiler load target {}", name, failure);
            return false;
        }
    }

    public boolean preparesExecution() {
        return listener.preparesExecution();
    }

    public void load() {
        listener.loadProgram(program);
    }
}
