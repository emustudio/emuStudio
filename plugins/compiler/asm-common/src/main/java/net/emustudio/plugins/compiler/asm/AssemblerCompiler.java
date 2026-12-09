/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;

import javax.swing.JFrame;
import java.nio.file.Path;
import java.util.List;

public abstract class AssemblerCompiler extends AbstractCompiler {
    protected AssemblerCompiler(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    protected final boolean isPrlOutput(Path output) {
        return OutputFormat.forPath(output) == OutputFormat.PRL;
    }

    @Override
    public final List<FileType> getOutputFileTypes() {
        return OutputFormat.FILE_TYPES;
    }

    @Override
    protected final String getOutputExtension() {
        return OutputFormat.HEX.fileType.getExtensions().get(0);
    }

    @Override
    public final boolean isShowSettingsSupported() {
        return true;
    }

    @Override
    public final void showSettings(JFrame parent) {
        new AssemblerSettingsDialog(parent, applicationApi, settings).setVisible(true);
    }
}
