/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.compiler.ssem;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.DefaultCompilerContext;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.TokenType;
import net.emustudio.emulib.plugin.compiler.antlr.AntlrLexer;
import net.emustudio.emulib.plugin.compiler.antlr.SyntaxErrorListener;
import net.emustudio.plugins.compiler.ssem.ast.Program;
import net.emustudio.plugins.compiler.ssem.ast.ProgramParser;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.tree.ParseTree;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/**
 * Assembler of the SSEM (Manchester Baby).
 * <p>
 * The output file has 132 bytes: the start line as a 32-bit big-endian number, and 32 lines of the memory, 4 bytes each.
 * The compiled program is the memory image; its entry point is the address of the first instruction which the CPU
 * executes, i.e. the line after the start line.
 */
public class SSEMCompiler extends AbstractCompiler {
    private static final List<FileType> SOURCE_FILE_TYPES = List.of(new FileType("SSEM source", "ssem"));
    private static final List<FileType> OUTPUT_FILE_TYPES = List.of(new FileType("SSEM memory image", "bssem"));
    private static final Map<Integer, TokenType> TOKEN_TYPES = createTokenTypes();

    private final DefaultCompilerContext<ByteCode> context = new DefaultCompilerContext<>();

    public SSEMCompiler(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(CompilerContext.class, context);
    }

    @Override
    protected void compileInternal(Path source, Path output) throws IOException {
        SyntaxErrorListener errors = new SyntaxErrorListener(source, this::report);
        SSEMLexer lexer = new SSEMLexer(CharStreams.fromPath(source, StandardCharsets.UTF_8));
        lexer.removeErrorListeners();
        lexer.addErrorListener(errors);
        SSEMParser parser = new SSEMParser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        parser.addErrorListener(errors);

        ParseTree tree = parser.start();
        if (hasErrors()) {
            return;
        }
        ProgramParser programParser = new ProgramParser(source);
        programParser.visit(tree);
        Program program = programParser.getProgram();

        byte[] code = new CodeGenerator().generateCode(program).array();
        Files.write(output, code);

        List<String> sourceLines = Files.readAllLines(source, StandardCharsets.UTF_8);
        program.forEach((line, instruction) -> program.getPosition(line).ifPresent(position -> {
            String text = sourceLines.get(position.getLine() - 1).trim();
            annotate(line * 4, line * 4 + 4, Annotations.Kind.SOURCE, text, position);
        }));

        byte[] memory = Arrays.copyOfRange(code, 4, code.length);
        int firstLine = (program.getStartLine() + 1) & 31;
        ByteCode byteCode = new ByteCode(List.of(new ByteCode.Block(0, memory)));
        publish(context, new CompiledProgram<>(byteCode, output, OptionalInt.of(firstLine * 4)));
        info("The program starts at line " + firstLine);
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
    public List<FileType> getSourceFileTypes() {
        return SOURCE_FILE_TYPES;
    }

    @Override
    public List<FileType> getOutputFileTypes() {
        return OUTPUT_FILE_TYPES;
    }

    @Override
    public LexicalAnalyzer createLexer() {
        return new AntlrLexer(new SSEMLexer(null), TOKEN_TYPES);
    }

    private static Map<Integer, TokenType> createTokenTypes() {
        Map<Integer, TokenType> types = new HashMap<>();
        types.put(SSEMLexer.COMMENT, TokenType.COMMENT);
        types.put(SSEMLexer.EOL, TokenType.WHITESPACE);
        types.put(SSEMLexer.WS, TokenType.WHITESPACE);
        types.put(SSEMLexer.BWS, TokenType.WHITESPACE);
        types.put(SSEMLexer.JMP, TokenType.RESERVED);
        types.put(SSEMLexer.JPR, TokenType.RESERVED);
        types.put(SSEMLexer.LDN, TokenType.RESERVED);
        types.put(SSEMLexer.STO, TokenType.RESERVED);
        types.put(SSEMLexer.SUB, TokenType.RESERVED);
        types.put(SSEMLexer.CMP, TokenType.RESERVED);
        types.put(SSEMLexer.STP, TokenType.RESERVED);
        types.put(SSEMLexer.START, TokenType.PREPROCESSOR);
        types.put(SSEMLexer.NUM, TokenType.PREPROCESSOR);
        types.put(SSEMLexer.BNUM, TokenType.PREPROCESSOR);
        types.put(SSEMLexer.NUMBER, TokenType.LITERAL);
        types.put(SSEMLexer.HEXNUMBER, TokenType.LITERAL);
        types.put(SSEMLexer.BinaryNumber, TokenType.LITERAL);
        return types;
    }
}
