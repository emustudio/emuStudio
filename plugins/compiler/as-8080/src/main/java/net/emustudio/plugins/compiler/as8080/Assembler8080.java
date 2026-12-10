/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080;

import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.AbstractCompilerContext;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition.ColumnUnit;
import net.emustudio.emulib.plugin.compiler.antlr.CharArrayCharStream;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.compiler.as8080.visitors.*;
import net.emustudio.plugins.compiler.asm.AssemblerCompiler;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.TokenStream;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

@SuppressWarnings("unused")
public class Assembler8080 extends AssemblerCompiler {
    @Override
    public ColumnUnit getSourcePositionColumnUnit() {
        return ColumnUnit.CODE_POINT;
    }

    private final static List<FileType> SOURCE_FILE_TYPES = List.of(
            new FileType("Assembler source file", "asm"),
            new FileType("Include file", "inc")
    );

    private List<Path> includePaths = List.of(Path.of("."));

    void setIncludePaths(List<Path> includePaths) {
        this.includePaths = List.copyOf(includePaths);
    }

    private final AbstractCompilerContext<ByteCode> compilerContext;

    public Assembler8080(long pluginID, ApplicationApi applicationApi, PluginSettings pluginSettings) {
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
    public LexicalAnalyzer createLexer() {
        return new LexicalAnalyzerImpl(createLexer(null));
    }

    @Override
    public List<IncludeReference> findIncludes(Path sourceFile, String text) {
        char[] source = text.toCharArray();
        As8080Lexer lexer = createLexer(new CharArrayCharStream(source, 0, source.length));
        return SourceAnalysis.findIncludes(createParser(new CommonTokenStream(lexer)), sourceFile);
    }

    @Override
    protected void compile(Path inputPath, Path outputPath) throws IOException {
        SourceAssembler.Result result = new SourceAssembler(this::readSource, includePaths, isPrlOutput(outputPath))
                .assemble(inputPath, readSource(inputPath), pluginID);
        result.warnings.forEach(this::warning);

        CompiledProgram<ByteCode> program = writeProgram(inputPath, outputPath, result.image, result.saves, result.inputFiles, result.annotations);
        if (compilerContext != null) publishProgram(compilerContext, program);
    }

    @Override
    public List<FileType> getSourceFileTypes() {
        return SOURCE_FILE_TYPES;
    }

    private As8080Lexer createLexer(CharStream input) {
        As8080Lexer lexer = new As8080Lexer(input);
        lexer.removeErrorListeners();
        return lexer;
    }

    private As8080Parser createParser(TokenStream tokenStream) {
        As8080Parser parser = new As8080Parser(tokenStream);
        parser.removeErrorListeners();
        return parser;
    }
}
