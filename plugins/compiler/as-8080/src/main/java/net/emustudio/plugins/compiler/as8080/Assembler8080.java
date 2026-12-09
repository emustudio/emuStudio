/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080;

import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition.ColumnUnit;
import net.emustudio.emulib.plugin.compiler.antlr.CharArrayCharStream;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.compiler.as8080.visitors.*;
import net.emustudio.plugins.compiler.asm.AssemblerCompiler;
import net.emustudio.plugins.compiler.asm.AssemblerOutput;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.TokenStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

@SuppressWarnings("unused")
public class Assembler8080 extends AssemblerCompiler {
    @Override
    public ColumnUnit getSourcePositionColumnUnit() {
        return ColumnUnit.CODE_POINT;
    }

    private final static Logger LOGGER = LoggerFactory.getLogger(Assembler8080.class);
    private final static List<FileType> SOURCE_FILE_TYPES = List.of(
            new FileType("Assembler source file", "asm"),
            new FileType("Include file", "inc")
    );

    private MemoryContext<Byte> memory;
    private List<Path> includePaths = List.of(Path.of("."));

    void setIncludePaths(List<Path> includePaths) {
        this.includePaths = List.copyOf(includePaths);
    }

    public Assembler8080(long pluginID, ApplicationApi applicationApi, PluginSettings pluginSettings) {
        super(pluginID, applicationApi, pluginSettings);
    }

    @Override
    public void initialize() {
        Optional.ofNullable(applicationApi.getContextPool()).ifPresent(pool -> {
            try {
                memory = pool.getMemory(pluginID, Byte.class);
            } catch (ContextNotFoundException e) {
                LOGGER.warn("Memory is not available", e);
            }
        });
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

        AssemblerOutput.write(inputPath, outputPath, result.image, settings, result.saves, result.inputFiles);
        int programLocation = result.image.findProgramLocation();
        applicationApi.setProgramLocation(programLocation);

        info(String.format(
                "Compile was successful.\n\tOutput: %s\n\tProgram starts at 0x%s",
                outputPath, Numbers.formatHex(programLocation, 4)
        ));

        if (memory != null) {
            result.image.loadIntoMemory(memory);
            Optional.ofNullable(applicationApi.getAnnotations()).ifPresent(annotations -> {
                annotations.replaceOwner(pluginID, result.annotations);
            });
            info("Compiled file was loaded into memory.");
        } else {
            warning("Memory is not available.");
        }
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
