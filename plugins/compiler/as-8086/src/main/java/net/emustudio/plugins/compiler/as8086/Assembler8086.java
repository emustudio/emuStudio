/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition.ColumnUnit;
import net.emustudio.emulib.plugin.compiler.antlr.ParserErrorListener;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.compiler.as8086.ast.Program;
import net.emustudio.plugins.compiler.as8086.visitors.CheckDeclarationsVisitor;
import net.emustudio.plugins.compiler.as8086.visitors.CreateProgramVisitor;
import net.emustudio.plugins.compiler.as8086.visitors.ExpandMacrosVisitor;
import net.emustudio.plugins.compiler.as8086.visitors.GenerateCodeVisitor;
import net.emustudio.plugins.compiler.as8086.visitors.SourceCodeAnnotationsVisitor;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

@PluginRoot(
        type = PLUGIN_TYPE.COMPILER,
        title = "Intel 8086 Assembler",
        description = "Assembles flat 8086 and 8088 programs using Turbo Assembler's MASM syntax."
)
@SuppressWarnings("unused")
public class Assembler8086 extends AbstractCompiler {
    private MemoryContext<Byte> memory;

    public Assembler8086(long pluginID, ApplicationApi applicationApi, PluginSettings pluginSettings) {
        super(pluginID, applicationApi, pluginSettings);
    }

    @Override
    public void initialize() {
        if (applicationApi.getContextPool() != null) {
            try {
                memory = applicationApi.getContextPool().getMemory(pluginID, Byte.class);
            } catch (ContextNotFoundException e) {
                // Standalone assembly uses the same compiler without a memory context.
            }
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
    protected void compile(Path inputPath, Path outputPath) throws IOException {
        String file = inputPath.toString();
        ParserErrorListener errors = new ParserErrorListener(file);
        As8086Lexer lexer = new As8086Lexer(CharStreams.fromString(readSource(inputPath), file));
        lexer.removeErrorListeners();
        lexer.addErrorListener(errors);
        CommonTokenStream tokens = new CommonTokenStream(lexer);
        As8086Parser parser = new As8086Parser(tokens);
        parser.removeErrorListeners();
        parser.addErrorListener(errors);

        As8086Parser.ProgramContext parsed = parser.program();
        ExpandMacrosVisitor macros = new ExpandMacrosVisitor(file, tokens);
        Program program = new CreateProgramVisitor(file).createProgram(parsed.start, macros.expand(parsed));
        CheckDeclarationsVisitor declarations = new CheckDeclarationsVisitor(macros.names());
        program.accept(declarations);
        IntelHEX hex = new IntelHEX();
        GenerateCodeVisitor code = new GenerateCodeVisitor(declarations, hex);
        program.accept(code);
        hex.generate(outputPath);
        if (memory != null) {
            hex.loadIntoMemory(memory);
            Optional.ofNullable(applicationApi.getAnnotations()).ifPresent(annotations -> {
                SourceCodeAnnotationsVisitor sources = new SourceCodeAnnotationsVisitor(pluginID, code);
                program.accept(sources);
                annotations.replaceOwner(pluginID, sources.annotations());
            });
            info("Compiled file was loaded into memory.");
        }
        applicationApi.setProgramLocation(code.programLocation());
        info(String.format("Compile was successful.%n\tOutput: %s%n\tProgram starts at 0x%04X",
                outputPath, code.programLocation()));
    }

    @Override
    protected String getOutputExtension() {
        return "hex";
    }

    @Override
    public List<FileType> getSourceFileTypes() {
        return List.of(new FileType("Assembler source file", "asm"));
    }
}
