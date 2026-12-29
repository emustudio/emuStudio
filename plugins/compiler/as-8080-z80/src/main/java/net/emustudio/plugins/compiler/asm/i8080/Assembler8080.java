/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.plugins.compiler.asm.AssemblerCompiler;
import net.emustudio.plugins.compiler.asm.Dialect;

/**
 * Intel 8080 assembler.
 */
public class Assembler8080 extends AssemblerCompiler {

    public Assembler8080(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings, Dialect.I8080);
    }
}
