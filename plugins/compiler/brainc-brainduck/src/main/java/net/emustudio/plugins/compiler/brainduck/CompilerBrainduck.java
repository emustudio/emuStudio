/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.brainduck;

import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;
import net.emustudio.emulib.plugin.compiler.AbstractCompilerContext;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition.ColumnUnit;
import net.emustudio.emulib.plugin.compiler.antlr.ParserErrorListener;
import net.emustudio.emulib.plugin.compiler.payload.Artifact;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.compiler.brainduck.ast.Program;
import net.emustudio.plugins.compiler.brainduck.ast.ProgramParser;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.TokenStream;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;

@SuppressWarnings("unused")
public class CompilerBrainduck extends AbstractCompiler {
    private final static List<FileType> SOURCE_FILE_TYPES = List.of(
            new FileType("brainfuck language source", "b")
    );

    private final AbstractCompilerContext<ByteCode> compilerContext;

    public CompilerBrainduck(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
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
    protected void compile(Path inputPath, Path outputPath) throws IOException {
        Program program = parseProgram(inputPath);
        IntelHEX hex = new IntelHEX();
        program.generateCode(hex);

        hex.generate(outputPath);
        OptionalInt entry = hex.getCode().isEmpty() ? OptionalInt.empty() : OptionalInt.of(hex.findProgramLocation());
        info(String.format("Compile was successful.%n\tOutput: %s%n\tProgram starts at 0x%04X",
                outputPath, entry.orElse(0)));
        if (compilerContext != null) {
            publishProgram(compilerContext, new CompiledProgram<>(ByteCode.replacing(hex.getCode()), entry,
                    program.sourceAnnotations(pluginID), sourceTexts(), getSourcePositionColumnUnit(),
                    List.of(new Artifact(outputPath, getOutputFileTypes().get(0)))));
        }
    }

    @Override
    public ColumnUnit getSourcePositionColumnUnit() {
        return ColumnUnit.CODE_POINT;
    }

    @Override
    public List<FileType> getOutputFileTypes() {
        return List.of(new FileType("Intel HEX", "hex"));
    }

    @Override
    public List<FileType> getSourceFileTypes() {
        return SOURCE_FILE_TYPES;
    }

    private Program parseProgram(Path inputPath) throws IOException {
        String fileName = inputPath.toString();
        org.antlr.v4.runtime.Lexer lexer = createLexer(CharStreams.fromString(readSource(inputPath), fileName));
        lexer.addErrorListener(new ParserErrorListener(fileName));
        CommonTokenStream tokens = new CommonTokenStream(lexer);

        BraincParser parser = createParser(tokens);
        parser.addErrorListener(new ParserErrorListener(fileName));

        ProgramParser programParser = new ProgramParser(fileName);
        programParser.visit(parser.start());
        return programParser.getProgram();
    }

    private BraincLexer createLexer(CharStream input) {
        BraincLexer lexer = new BraincLexer(input);
        lexer.removeErrorListeners();
        return lexer;
    }

    private BraincParser createParser(TokenStream tokenStream) {
        BraincParser parser = new BraincParser(tokenStream);
        parser.removeErrorListeners();
        return parser;
    }
}
