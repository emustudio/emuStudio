/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.payload.Artifact;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;

import javax.swing.JFrame;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;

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

    protected final CompiledProgram<ByteCode> writeProgram(Path input, Path output, ProgramImage image, List<SaveRequest> saves,
                                                 Set<Path> inputs, List<MemoryAnnotations.Entry> mappings) throws IOException {
        List<Artifact> artifacts = AssemblerOutput.write(input, output, image, settings, saves, inputs);
        OptionalInt entry = image.getCode().isEmpty() ? OptionalInt.empty() : OptionalInt.of(image.findProgramLocation());
        info(String.format("Compile was successful.%n\tOutput: %s%n\tProgram starts at 0x%04X",
                output, entry.orElse(0)));
        return new CompiledProgram<>(new ByteCode(image.getCode()), entry, mappings,
                sourceTexts(), getSourcePositionColumnUnit(), artifacts);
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
