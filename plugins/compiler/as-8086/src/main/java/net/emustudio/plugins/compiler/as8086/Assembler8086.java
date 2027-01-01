/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.DefaultCompilerContext;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8086.ast.Program;
import net.emustudio.plugins.compiler.as8086.visitors.CheckDeclarationsVisitor;
import net.emustudio.plugins.compiler.as8086.visitors.CreateProgramVisitor;
import net.emustudio.plugins.compiler.as8086.visitors.ExpandIncludesVisitor;
import net.emustudio.plugins.compiler.as8086.visitors.ExpandMacrosVisitor;
import net.emustudio.plugins.compiler.as8086.visitors.GenerateCodeVisitor;
import net.emustudio.plugins.compiler.as8086.visitors.SourceCodeAnnotationsVisitor;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.stream.Collectors;

/**
 * Assembler of the Intel 8086 processor.
 * <p>
 * It assembles a flat program within one segment and saves it in the Intel HEX format.
 */
public class Assembler8086 extends AbstractCompiler {
    private static final List<FileType> SOURCE_FILE_TYPES = List.of(
            new FileType("Assembler source file", "asm"),
            new FileType("Include file", "inc")
    );
    private static final List<FileType> OUTPUT_FILE_TYPES = List.of(new FileType("Intel HEX", "hex"));

    private final DefaultCompilerContext<ByteCode> context = new DefaultCompilerContext<>();

    public Assembler8086(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(CompilerContext.class, context);
    }

    @Override
    protected void compileInternal(Path source, Path output) throws IOException {
        ExpandIncludesVisitor.SourceProgram sources = new ExpandIncludesVisitor(this::report, getIncludeResolver()).expand(source);
        if (hasErrors()) {
            return;
        }
        ExpandMacrosVisitor macros = new ExpandMacrosVisitor(this::report);
        List<As8086Parser.LineContext> lines = macros.expand(sources);
        if (hasErrors()) {
            return;
        }
        Program program = new CreateProgramVisitor().createProgram(sources.firstToken, lines);
        CheckDeclarationsVisitor declarations = new CheckDeclarationsVisitor(macros.names());
        program.accept(declarations);
        IntelHEX hex = new IntelHEX();
        GenerateCodeVisitor code = new GenerateCodeVisitor(declarations, hex, this::warning);
        program.accept(code);
        hex.generate(output);
        program.accept(new SourceCodeAnnotationsVisitor(code, new SourceLines()::get, this::annotate));

        OptionalInt entryPoint = code.programLocation();
        publish(context, new CompiledProgram<>(new ByteCode(hex.getCode()), output, entryPoint));
        info("Output: " + output);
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
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public LexicalAnalyzer createLexer() {
        return new EditorLexer();
    }

    @Override
    public List<FileType> getSourceFileTypes() {
        return SOURCE_FILE_TYPES;
    }

    @Override
    public List<FileType> getOutputFileTypes() {
        return OUTPUT_FILE_TYPES;
    }

    private static final class SourceLines {
        private final Map<Path, List<String>> files = new HashMap<>();

        String get(SourceCodePosition position) {
            List<String> lines = files.computeIfAbsent(position.getFile(), SourceLines::read);
            int index = position.getLine() - 1;
            return index < lines.size() ? lines.get(index) : "";
        }

        private static List<String> read(Path file) {
            try {
                // unlike Files.readAllLines(), it accepts malformed input, as the parser does
                return new String(Files.readAllBytes(file), StandardCharsets.UTF_8).lines().collect(Collectors.toList());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
