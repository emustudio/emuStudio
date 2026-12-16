/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application;

import net.emustudio.application.compilation.CompilerSession;
import net.emustudio.application.compilation.PublishedProgram;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.compiler.Compiler;
import org.mockito.invocation.InvocationOnMock;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.mockito.Mockito.*;

public final class TestCompilation {
    private TestCompilation() {
    }

    public static VirtualComputer computerWithCompiler(Compiler compiler) {
        VirtualComputer computer = mock(VirtualComputer.class,
                withSettings().useConstructor(mock(ComputerConfig.class), Map.of()));
        when(computer.getCompiler()).thenReturn(Optional.ofNullable(compiler));
        return computer;
    }

    /**
     * A spy whose real compileAsync runs the compiler; tests stub the published result with {@link #compile}.
     */
    public static CompilerSession compilationWithCompiler(Compiler compiler) {
        return spy(new CompilerSession(compiler, null, List.of()));
    }

    @SuppressWarnings("unchecked")
    public static CompletableFuture<Optional<PublishedProgram>> compile(InvocationOnMock call) throws Throwable {
        return (CompletableFuture<Optional<PublishedProgram>>) call.callRealMethod();
    }
}
