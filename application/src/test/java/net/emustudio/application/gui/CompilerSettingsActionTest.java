/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.compiler.Compiler;
import org.junit.Test;

import javax.swing.Action;
import javax.swing.JFrame;
import java.util.Optional;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class CompilerSettingsActionTest {
    private final JFrame parent = mock(JFrame.class);

    @Test
    public void opensSettingsOfCompilerThatSupportsThem() {
        Compiler compiler = compiler(true);
        Action action = StudioFrame.compilerSettingsAction(parent, computerWith(compiler));

        action.actionPerformed(null);

        assertTrue(action.isEnabled());
        verify(compiler).showSettings(parent);
    }

    @Test
    public void isDisabledWithoutCompilerSettings() {
        Compiler compiler = compiler(false);
        Action unsupported = StudioFrame.compilerSettingsAction(parent, computerWith(compiler));
        Action missing = StudioFrame.compilerSettingsAction(parent, computerWith(null));

        unsupported.actionPerformed(null);
        missing.actionPerformed(null);

        assertFalse(unsupported.isEnabled());
        assertFalse(missing.isEnabled());
        verify(compiler, never()).showSettings(any());
    }

    private static Compiler compiler(boolean settingsSupported) {
        Compiler compiler = mock(Compiler.class);
        when(compiler.isShowSettingsSupported()).thenReturn(settingsSupported);
        return compiler;
    }

    private static VirtualComputer computerWith(Compiler compiler) {
        VirtualComputer computer = mock(VirtualComputer.class);
        when(computer.getCompiler()).thenReturn(Optional.ofNullable(compiler));
        return computer;
    }
}
