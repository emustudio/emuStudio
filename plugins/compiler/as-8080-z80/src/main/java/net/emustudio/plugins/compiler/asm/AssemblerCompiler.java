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
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.TokenType;
import net.emustudio.emulib.plugin.compiler.antlr.AntlrLexer;
import net.emustudio.plugins.compiler.asm.visitors.SourceAssembler;
import org.antlr.v4.runtime.Vocabulary;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Assembler of a {@link Dialect}.
 * <p>
 * The extension of the output file selects its format. The compiled program is the code by physical address; its entry
 * point is the lowest address. Labels, source lines and comments at the end of lines become annotations.
 */
public abstract class AssemblerCompiler extends AbstractCompiler {
    // The Z80 lexer has the tokens of both dialects.
    static final Map<Integer, TokenType> TOKEN_TYPES = createTokenTypes();
    private static final List<FileType> SOURCE_FILE_TYPES = List.of(
            new FileType("Assembler source", "asm"),
            new FileType("Include file", "inc")
    );

    private final DefaultCompilerContext<ByteCode> context = new DefaultCompilerContext<>();
    private final Dialect dialect;
    private List<Path> includePaths = List.of(Path.of("."));

    protected AssemblerCompiler(long pluginId, ApplicationApi applicationApi, PluginSettings settings, Dialect dialect) {
        super(pluginId, applicationApi, settings);
        this.dialect = Objects.requireNonNull(dialect);
        applicationApi.getContextPool().register(CompilerContext.class, context);
    }

    public final void setIncludePaths(List<Path> includePaths) {
        this.includePaths = List.copyOf(includePaths);
    }

    @Override
    protected final void compileInternal(Path source, Path output) throws IOException {
        AssemblyResult result;
        try {
            result = new SourceAssembler(dialect, includePaths, OutputFormat.forPath(output) == OutputFormat.PRL)
                    .assemble(source);
        } catch (AssemblyException e) {
            e.errors.forEach(this::report);
            return;
        }
        result.warnings.forEach(this::report);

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

    @Override
    public final LexicalAnalyzer createLexer() {
        return new AntlrLexer(dialect.createLexer(null), TOKEN_TYPES);
    }

    private static Map<Integer, TokenType> createTokenTypes() {
        Map<Integer, TokenType> types = new HashMap<>();
        Vocabulary vocabulary = AsZ80Lexer.VOCABULARY;
        for (int type = 1; type <= vocabulary.getMaxTokenType(); type++) {
            String name = vocabulary.getSymbolicName(type);
            if (name == null) {
                continue;
            }
            if (name.startsWith("OPCODE_") || name.startsWith("COND_") || name.startsWith("IM_")) {
                types.put(type, TokenType.RESERVED);
            } else if (name.startsWith("PREP_")) {
                types.put(type, TokenType.PREPROCESSOR);
            } else if (name.startsWith("REG_")) {
                types.put(type, TokenType.REGISTER);
            } else if (name.startsWith("SEP_")) {
                types.put(type, TokenType.SEPARATOR);
            } else if (name.startsWith("OP_")) {
                types.put(type, TokenType.OPERATOR);
            } else if (name.startsWith("LIT_")) {
                types.put(type, TokenType.LITERAL);
            } else if (name.startsWith("ERROR")) {
                types.put(type, TokenType.ERROR);
            }
        }
        types.put(AsZ80Lexer.COMMENT, TokenType.COMMENT);
        types.put(AsZ80Lexer.COMMENT2, TokenType.COMMENT);
        types.put(AsZ80Lexer.WS, TokenType.WHITESPACE);
        types.put(AsZ80Lexer.EOL, TokenType.WHITESPACE);
        types.put(AsZ80Lexer.COND_WS, TokenType.WHITESPACE);
        types.put(AsZ80Lexer.IM_WS, TokenType.WHITESPACE);
        types.put(AsZ80Lexer.ID_IDENTIFIER, TokenType.IDENTIFIER);
        types.put(AsZ80Lexer.ID_LABEL, TokenType.LABEL);
        types.put(AsZ80Lexer.INCLUDE_PATH, TokenType.INCLUDE_PATH);
        types.put(AsZ80Lexer.BINARY_QUOTED, TokenType.LITERAL);
        types.put(AsZ80Lexer.BINARY_ANGLE, TokenType.LITERAL);
        types.put(AsZ80Lexer.BINARY_BARE, TokenType.LITERAL);
        types.put(AsZ80Lexer.BINARY_WS, TokenType.WHITESPACE);
        return types;
    }
}
