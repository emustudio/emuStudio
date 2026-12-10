/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.rasp;

import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;
import net.emustudio.emulib.plugin.compiler.AbstractCompilerContext;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition.ColumnUnit;
import net.emustudio.emulib.plugin.compiler.antlr.ParserErrorListener;
import net.emustudio.emulib.plugin.compiler.payload.Artifact;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.compiler.rasp.ast.Program;
import net.emustudio.programs.RaspProgram;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.TokenStream;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.stream.Collectors;

public class CompilerRASP extends AbstractCompiler {
    private static final List<FileType> SOURCE_FILE_TYPES = List.of(
            new FileType("RASP source file", "rasp")
    );

    private final AbstractCompilerContext<RaspProgram> compilerContext;

    public CompilerRASP(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        ContextPool pool = applicationApi.getContextPool();
        if (pool == null) {
            compilerContext = null;
        } else {
            compilerContext = new AbstractCompilerContext<>(RaspProgram.class) {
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

        RASPParser parser = createParser(tokens);
        parser.addErrorListener(new ParserErrorListener(fileName));

        Program program = new Program(fileName);
        new ProgramParser(program).visit(parser.rStart());

        Map<Integer, SourceCodePosition> sourcePositions = new HashMap<>();
        Map<Integer, Integer> compiled = program.compile(sourcePositions);
        RaspProgram payload = program.toProgram(compiled);
        payload.write(outputPath);

        int programLocation = payload.programLocation;

        info(String.format(
                "Compile was successful.\n\tOutput: %s\n\tProgram starts at 0x%s",
                outputPath, Numbers.formatHex(programLocation, 4)
        ));

        OptionalInt entryPoint = compiled.isEmpty() ? OptionalInt.empty() : OptionalInt.of(programLocation);
        List<MemoryAnnotations.Entry> mappings = sourcePositions.entrySet().stream()
                .filter(entry -> entry.getKey() >= 0 && entry.getKey() < Integer.MAX_VALUE)
                .map(entry -> new MemoryAnnotations.Entry(pluginID, entry.getKey(), entry.getKey(),
                        entry.getKey() + 1, "source", "", entry.getValue()))
                .collect(Collectors.toList());
        if (compilerContext != null) {
            publishProgram(compilerContext, new CompiledProgram<>(payload, entryPoint, mappings, sourceTexts(), getSourcePositionColumnUnit(),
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
        return List.of(new FileType("RASP binary program", "brasp"));
    }

    @Override
    public List<FileType> getSourceFileTypes() {
        return SOURCE_FILE_TYPES;
    }

    private RASPLexer createLexer(CharStream input) {
        RASPLexer lexer = new RASPLexer(input);
        lexer.removeErrorListeners();
        return lexer;
    }

    private RASPParser createParser(TokenStream tokenStream) {
        RASPParser parser = new RASPParser(tokenStream);
        parser.removeErrorListeners();
        return parser;
    }
}
