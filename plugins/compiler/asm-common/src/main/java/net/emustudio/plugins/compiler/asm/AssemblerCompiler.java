/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.DefaultCompilerContext;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;

/**
 * The part of an assembler which does not depend on the instruction set.
 * <p>
 * The extension of the output file selects its format. The compiled program is the code by physical address; its entry
 * point is the lowest address. Labels, source lines and comments at the end of lines become annotations.
 */
public abstract class AssemblerCompiler extends AbstractCompiler {
    private static final List<FileType> SOURCE_FILE_TYPES = List.of(
            new FileType("Assembler source", "asm"),
            new FileType("Include file", "inc")
    );

    private final DefaultCompilerContext<ByteCode> context = new DefaultCompilerContext<>();
    private List<Path> includePaths = List.of(Path.of("."));

    protected AssemblerCompiler(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(CompilerContext.class, context);
    }

    /**
     * Assembles a source file. It must not write any file.
     *
     * @param source       source file
     * @param includePaths directories searched for included files; the last one is searched first
     * @param prl          true if the output is a page-relocatable image
     * @return result of the assembly
     * @throws IOException if the source file cannot be read
     */
    protected abstract AssemblyResult assemble(Path source, List<Path> includePaths, boolean prl) throws IOException;

    public final void setIncludePaths(List<Path> includePaths) {
        this.includePaths = List.copyOf(includePaths);
    }

    @Override
    protected final void compileInternal(Path source, Path output) throws IOException {
        AssemblyResult result;
        try {
            result = assemble(source, includePaths, OutputFormat.forPath(output) == OutputFormat.PRL);
        } catch (AssemblyException e) {
            e.errors.forEach(error -> error(error.text, error.position));
            return;
        }
        result.warnings.forEach(warning -> warning(warning.text, warning.position));

        Set<Path> written;
        try {
            written = AssemblerOutput.write(source, output, result, settings);
        } catch (IllegalArgumentException e) { // the output format cannot represent the program
            error(e.getMessage(), null);
            return;
        }

        result.annotations.forEach(entry -> annotate(entry.start, entry.end, entry.kind, entry.text, entry.position));
        ProgramImage image = result.image;
        OptionalInt entryPoint = image.getCode().isEmpty()
                ? OptionalInt.empty() : OptionalInt.of(image.findProgramLocation());
        publish(context, new CompiledProgram<>(new ByteCode(image.getCode()), output, entryPoint));
        written.forEach(file -> info("Output: " + file));
        entryPoint.ifPresent(start -> info("Program starts at " + Numbers.formatHex(start, 16)));
    }

    @Override
    public void initialize() {
    }

    @Override
    public void reset() {
    }

    @Override
    public void destroy() {
    }

    @Override
    public final boolean isAutomationSupported() {
        return true;
    }

    @Override
    public final List<FileType> getSourceFileTypes() {
        return SOURCE_FILE_TYPES;
    }

    @Override
    public final List<FileType> getOutputFileTypes() {
        return OutputFormat.FILE_TYPES;
    }
}
