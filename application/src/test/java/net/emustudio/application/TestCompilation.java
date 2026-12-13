/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application;

import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.compiler.Compiler;
import org.mockito.invocation.InvocationOnMock;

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

    @SuppressWarnings("unchecked")
    public static CompletableFuture<Optional<VirtualComputer.PublishedProgram>> compile(InvocationOnMock call)
            throws Throwable {
        return (CompletableFuture<Optional<VirtualComputer.PublishedProgram>>) call.callRealMethod();
    }
}
