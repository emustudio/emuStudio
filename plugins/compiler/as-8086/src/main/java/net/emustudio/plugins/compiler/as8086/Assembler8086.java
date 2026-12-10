/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;
import net.emustudio.emulib.plugin.compiler.AbstractCompilerContext;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition.ColumnUnit;
import net.emustudio.emulib.plugin.compiler.payload.Artifact;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.plugins.compiler.as8086.ast.Program;
import net.emustudio.plugins.compiler.as8086.visitors.CheckDeclarationsVisitor;
import net.emustudio.plugins.compiler.as8086.visitors.CreateProgramVisitor;
import net.emustudio.plugins.compiler.as8086.visitors.ExpandIncludesVisitor;
import net.emustudio.plugins.compiler.as8086.visitors.ExpandMacrosVisitor;
import net.emustudio.plugins.compiler.as8086.visitors.GenerateCodeVisitor;
import net.emustudio.plugins.compiler.as8086.visitors.SourceCodeAnnotationsVisitor;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;

@SuppressWarnings("unused")
public class Assembler8086 extends AbstractCompiler {
    private final AbstractCompilerContext<ByteCode> compilerContext;

    public Assembler8086(long pluginID, ApplicationApi applicationApi, PluginSettings pluginSettings) {
        super(pluginID, applicationApi, pluginSettings);
        ContextPool pool = applicationApi.getContextPool();
        if (pool == null) {
            compilerContext = null;
        } else {
            compilerContext = new AbstractCompilerContext<>(ByteCode.class) {
                @Override
                public String getName() {
                    return "Compiler program";
                }
            };
            pool.register(pluginID, compilerContext, CompilerContext.class);
        }
    }

    @Override
    public ColumnUnit getSourcePositionColumnUnit() {
        return ColumnUnit.CODE_POINT;
    }

    @Override
    public LexicalAnalyzer createLexer() {
        As8086Lexer lexer = new As8086Lexer(null);
        lexer.removeErrorListeners();
        return new LexicalAnalyzerImpl(lexer);
    }

    @Override
    public List<IncludeReference> findIncludes(Path sourceFile, String text) {
        return SourceAnalysis.findIncludes(sourceFile, text);
    }

    @Override
    protected void compile(Path inputPath, Path outputPath) throws IOException {
        ExpandIncludesVisitor.SourceProgram source = new ExpandIncludesVisitor(this::readSource).expand(inputPath);
        ExpandMacrosVisitor macros = new ExpandMacrosVisitor();
        Program program = new CreateProgramVisitor().createProgram(source.firstToken, macros.expand(source));
        CheckDeclarationsVisitor declarations = new CheckDeclarationsVisitor(macros.names());
        program.accept(declarations);
        IntelHEX hex = new IntelHEX();
        GenerateCodeVisitor code = new GenerateCodeVisitor(declarations, hex);
        program.accept(code);
        hex.generate(outputPath);
        SourceCodeAnnotationsVisitor sources = new SourceCodeAnnotationsVisitor(pluginID, code);
        program.accept(sources);
        OptionalInt entry = code.programLocation();
        info(String.format("Compile was successful.%n\tOutput: %s%n\tProgram starts at 0x%04X",
                outputPath, entry.orElse(0)));
        if (compilerContext != null) {
            publishProgram(compilerContext, new CompiledProgram<>(new ByteCode(hex.getCode()), entry, sources.annotations(),
                    sourceTexts(), getSourcePositionColumnUnit(),
                    List.of(new Artifact(outputPath, getOutputFileTypes().get(0)))));
        }
    }

    @Override
    public List<FileType> getOutputFileTypes() {
        return List.of(new FileType("Intel HEX", "hex"));
    }

    @Override
    public List<FileType> getSourceFileTypes() {
        return List.of(new FileType("Assembler source file", "asm"));
    }
}
