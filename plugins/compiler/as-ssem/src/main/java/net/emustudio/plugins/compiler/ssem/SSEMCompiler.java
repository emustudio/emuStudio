/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.ssem;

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
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.compiler.ssem.ast.Program;
import net.emustudio.plugins.compiler.ssem.ast.ProgramParser;
import org.antlr.v4.runtime.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;

@SuppressWarnings("unused")
public class SSEMCompiler extends AbstractCompiler {
    private static final List<FileType> SOURCE_FILE_TYPES = List.of(
            new FileType("SSEM source file", "ssem")
    );
    private final AbstractCompilerContext<ByteCode> compilerContext;

    public SSEMCompiler(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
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
    protected void compile(Path inputPath, Path outputPath) throws IOException {
        Lexer lexer = createLexer(CharStreams.fromString(readSource(inputPath), inputPath.toString()));
        lexer.addErrorListener(new ParserErrorListener(inputPath.toString()));
        CommonTokenStream tokens = new CommonTokenStream(lexer);

        SSEMParser parser = createParser(tokens);
        parser.addErrorListener(new ParserErrorListener(inputPath.toString()));

        ProgramParser programParser = new ProgramParser(inputPath.toString());
        programParser.visit(parser.start());

        Program program = programParser.getProgram();
        byte[] image = new CodeGenerator().generateCode(program).array();
        Files.write(outputPath, image);
        OptionalInt entry = program.getEntryPoint();
        byte[] code = Arrays.copyOfRange(image, Integer.BYTES, image.length);
        info(String.format("Compile was successful.%n\tOutput: %s%n\tProgram starts at 0x%04X",
                outputPath, entry.orElse(0)));
        if (compilerContext != null) {
            publishProgram(compilerContext, new CompiledProgram<>(new ByteCode(0, code), entry, program.sourceAnnotations(pluginID),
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
        return List.of(new FileType("SSEM binary program", "bssem"));
    }

    @Override
    public List<FileType> getSourceFileTypes() {
        return SOURCE_FILE_TYPES;
    }

    private SSEMLexer createLexer(CharStream input) {
        SSEMLexer lexer = new SSEMLexer(input);
        lexer.removeErrorListeners();
        return lexer;
    }

    private SSEMParser createParser(TokenStream tokenStream) {
        SSEMParser parser = new SSEMParser(tokenStream);
        parser.removeErrorListeners();
        return parser;
    }
}
