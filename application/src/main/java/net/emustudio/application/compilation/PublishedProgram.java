/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.compilation;

import net.emustudio.emulib.plugin.compiler.CompiledProgram;

import java.util.List;
import java.util.Optional;

/**
 * Programs one compilation published, with the targets that can load them.
 */
public final class PublishedProgram {
    private final CompiledProgram<?> program;
    private final List<ProgramLoadTarget<?>> targets;
    private final Optional<ProgramLoadTarget<?>> executionTarget;

    public PublishedProgram(CompiledProgram<?> program, List<ProgramLoadTarget<?>> targets) {
        this.targets = List.copyOf(targets);
        this.executionTarget = this.targets.stream().filter(target -> target.enabled && target.loadsMemory).findFirst();
        this.program = executionTarget.<CompiledProgram<?>>map(target -> target.program).orElse(program);
    }

    public Optional<CompiledProgram<?>> getProgram() {
        return Optional.ofNullable(program);
    }

    /**
     * The first enabled target that loads the configured memory.
     */
    public Optional<ProgramLoadTarget<?>> getExecutionTarget() {
        return executionTarget;
    }

    public boolean isLoadable() {
        return executionTarget.isPresent();
    }

    public List<ProgramLoadTarget<?>> getTargets() {
        return targets;
    }
}
