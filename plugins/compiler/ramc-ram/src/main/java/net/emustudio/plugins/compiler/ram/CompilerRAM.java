/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.ram;

import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;
import net.emustudio.emulib.plugin.compiler.AbstractCompilerContext;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition.ColumnUnit;
import net.emustudio.emulib.plugin.compiler.antlr.ParserErrorListener;
import net.emustudio.emulib.plugin.compiler.payload.Artifact;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.compiler.ram.ast.Program;
import net.emustudio.programs.RamProgram;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.TokenStream;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;

@SuppressWarnings("unused")
public class CompilerRAM extends AbstractCompiler {
    private static final List<FileType> SOURCE_FILE_TYPES = List.of(
            new FileType("Random Access Machine source", "ram")
    );

    private final AbstractCompilerContext<RamProgram> compilerContext;

    public CompilerRAM(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        ContextPool pool = applicationApi.getContextPool();
        if (pool == null) {
            compilerContext = null;
        } else {
            compilerContext = new AbstractCompilerContext<>(RamProgram.class) {
                @Override
                public String getName() {
                    return "Compiler program";
                }
            };
            pool.register(pluginID, compilerContext, CompilerContext.class);
        }
    }

    @Override
    protected void compile(Path inputPath, Path outputPath) throws IOException {
        String fileName = inputPath.toString();
        org.antlr.v4.runtime.Lexer lexer = createLexer(CharStreams.fromString(readSource(inputPath), fileName));
        lexer.addErrorListener(new ParserErrorListener(fileName));
        CommonTokenStream tokens = new CommonTokenStream(lexer);

        RAMParser parser = createParser(tokens);
        parser.addErrorListener(new ParserErrorListener(fileName));

        Program program = new Program(fileName);
        new ProgramParser(program).visit(parser.rStart());

        program.assignLabels();
        program.check();
        RamProgram payload = program.toProgram();
        payload.write(outputPath);

        info(String.format("Compile was successful.\n\tOutput: %s", outputPath));

        if (compilerContext != null) {
            publishProgram(compilerContext, new CompiledProgram<>(payload, OptionalInt.empty(), program.sourceAnnotations(pluginID),
                    sourceTexts(), getSourcePositionColumnUnit(),
                    List.of(new Artifact(outputPath, getOutputFileTypes().get(0)))));
        }
    }

    @Override
    public ColumnUnit getSourcePositionColumnUnit() {
        return ColumnUnit.CODE_POINT;
    }

    @Override
    public LexicalAnalyzer createLexer() {
        return new LexicalAnalyzerImpl(createLexer(null));
    }

    @Override
    public List<FileType> getOutputFileTypes() {
        return List.of(new FileType("RAM binary program", "bram"));
    }

    @Override
    public List<FileType> getSourceFileTypes() {
        return SOURCE_FILE_TYPES;
    }

    private RAMLexer createLexer(CharStream input) {
        RAMLexer lexer = new RAMLexer(input);
        lexer.removeErrorListeners();
        return lexer;
    }

    private RAMParser createParser(TokenStream tokenStream) {
        RAMParser parser = new RAMParser(tokenStream);
        parser.removeErrorListeners();
        return parser;
    }
}
