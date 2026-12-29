/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.plugins.compiler.asm.AssemblerCompiler;
import net.emustudio.plugins.compiler.asm.Dialect;

/**
 * Zilog Z80 assembler.
 */
public class AssemblerZ80 extends AssemblerCompiler {

    public AssemblerZ80(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings, Dialect.Z80);
    }
}
