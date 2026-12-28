/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.brainduck;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.DefaultCompilerContext;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.TokenType;
import net.emustudio.emulib.plugin.compiler.antlr.AntlrLexer;
import net.emustudio.emulib.plugin.compiler.antlr.SyntaxErrorListener;
import net.emustudio.plugins.compiler.brainduck.ast.Instruction;
import net.emustudio.plugins.compiler.brainduck.ast.Program;
import net.emustudio.plugins.compiler.brainduck.ast.ProgramParser;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.tree.ParseTree;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

/**
 * Compiler of the BrainDuck language.
 * <p>
 * Each instruction is one byte, and the program starts at address 0. The compiler adds the halt instruction (0) after the
 * program; the CPU uses the memory after it as the data tape, and a shorter program loaded over a longer one does not run
 * into the rest of the longer one. The output file is in Intel HEX format.
 */
public class CompilerBrainduck extends AbstractCompiler {
    private static final List<FileType> SOURCE_FILE_TYPES = List.of(new FileType("BrainDuck source", "b"));
    private static final List<FileType> OUTPUT_FILE_TYPES = List.of(new FileType("Intel HEX", "hex"));
    private static final Map<Integer, TokenType> TOKEN_TYPES = createTokenTypes();

    private final DefaultCompilerContext<ByteCode> context = new DefaultCompilerContext<>();

    public CompilerBrainduck(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(CompilerContext.class, context);
    }

    @Override
    protected void compileInternal(Path source, Path output) throws IOException {
        SyntaxErrorListener errors = new SyntaxErrorListener(source, this::report);
        BraincLexer lexer = new BraincLexer(CharStreams.fromPath(source, StandardCharsets.UTF_8));
        lexer.removeErrorListeners();
        lexer.addErrorListener(errors);
        BraincParser parser = new BraincParser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        parser.addErrorListener(errors);

        ParseTree tree = parser.start();
        if (hasErrors()) {
            return;
        }
        ProgramParser programParser = new ProgramParser();
        programParser.visit(tree);
        List<Instruction> instructions = programParser.getProgram().getInstructions();

        byte[] code = new byte[instructions.size() + 1];
        for (int i = 0; i < instructions.size(); i++) {
            code[i] = instructions.get(i).getCode();
        }
        IntelHEX hex = new IntelHEX();
        hex.add(code);
        hex.generate(output);

        annotateLines(source, instructions);
        ByteCode byteCode = new ByteCode(List.of(new ByteCode.Block(0, code)));
        publish(context, new CompiledProgram<>(byteCode, output, OptionalInt.of(0)));
        info("The program has " + instructions.size() + " instructions; the data start at " + code.length);
    }

    /**
     * Annotates addresses of instructions on each source line with the line. Breakpoints can then be set by lines.
     */
    private void annotateLines(Path source, List<Instruction> instructions) throws IOException {
        List<String> sourceLines = Files.readAllLines(source, StandardCharsets.UTF_8);
        int start = 0;
        for (int address = 1; address <= instructions.size(); address++) {
            Instruction first = instructions.get(start);
            if (address == instructions.size() || instructions.get(address).getLine() != first.getLine()) {
                String text = (first.getLine() <= sourceLines.size()) ? sourceLines.get(first.getLine() - 1).trim() : "";
                SourceCodePosition position = new SourceCodePosition(source, first.getLine(), first.getColumn());
                annotate(start, address, Annotations.Kind.SOURCE, text, position);
                start = address;
            }
        }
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
        return new AntlrLexer(new BraincLexer(null), TOKEN_TYPES);
    }

    private static Map<Integer, TokenType> createTokenTypes() {
        Map<Integer, TokenType> types = new HashMap<>();
        types.put(BraincLexer.WS, TokenType.WHITESPACE);
        types.put(BraincLexer.COMMENT, TokenType.COMMENT);
        types.put(BraincLexer.HALT, TokenType.RESERVED);
        types.put(BraincLexer.INC, TokenType.RESERVED);
        types.put(BraincLexer.DEC, TokenType.RESERVED);
        types.put(BraincLexer.INCV, TokenType.RESERVED);
        types.put(BraincLexer.DECV, TokenType.RESERVED);
        types.put(BraincLexer.PRINT, TokenType.RESERVED);
        types.put(BraincLexer.LOAD, TokenType.RESERVED);
        types.put(BraincLexer.LOOP, TokenType.RESERVED);
        types.put(BraincLexer.ENDL, TokenType.RESERVED);
        return types;
    }
}
