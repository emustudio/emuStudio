/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;

import javax.swing.JFrame;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

public abstract class AssemblerCompiler extends AbstractCompiler {
    protected AssemblerCompiler(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    protected final Optional<OutputFormat> selectOutputFormat(Optional<OutputFormat> requestedFormat) {
        Optional<String> setting = settings.getString(AssemblerOutput.FORMAT_KEY);
        return requestedFormat.or(() -> setting.map(OutputFormat::parse)).or(() -> Optional.of(OutputFormat.HEX));
    }

    @Override
    protected final void compile(Path input, Path output) throws IOException {
        compile(input, output, selectOutputFormat(Optional.empty()).orElseThrow());
    }

    @Override
    protected abstract void compile(Path input, Path output, OutputFormat format) throws IOException;

    @Override
    protected final String getOutputExtension() {
        return OutputFormat.HEX.extension();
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
