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
package net.emustudio.plugins.compiler.ram;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.DefaultCompilerContext;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.TokenType;
import net.emustudio.emulib.plugin.compiler.antlr.AntlrLexer;
import net.emustudio.emulib.plugin.compiler.antlr.SyntaxErrorListener;
import net.emustudio.plugins.compiler.ram.ast.Instruction;
import net.emustudio.plugins.compiler.ram.ast.Program;
import net.emustudio.plugins.compiler.ram.ast.ProgramParser;
import net.emustudio.plugins.memory.ram.api.RamLabel;
import net.emustudio.plugins.memory.ram.api.RamProgram;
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
 * Assembler of the RAM machine.
 * <p>
 * The compiled program is a {@link RamProgram}; it is saved as a program image. The memory loads it, and the program
 * starts at address 0.
 */
public class CompilerRAM extends AbstractCompiler {
    private static final List<FileType> SOURCE_FILE_TYPES = List.of(new FileType("RAM source", "ram"));
    private static final List<FileType> OUTPUT_FILE_TYPES = List.of(RamProgram.IMAGE);
    private static final Map<Integer, TokenType> TOKEN_TYPES = createTokenTypes();

    private final DefaultCompilerContext<RamProgram> context = new DefaultCompilerContext<>();

    public CompilerRAM(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(CompilerContext.class, context);
    }

    @Override
    protected void compileInternal(Path source, Path output) throws IOException {
        SyntaxErrorListener errors = new SyntaxErrorListener(source, this::report);
        RAMLexer lexer = new RAMLexer(CharStreams.fromPath(source, StandardCharsets.UTF_8));
        lexer.removeErrorListeners();
        lexer.addErrorListener(errors);
        RAMParser parser = new RAMParser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        parser.addErrorListener(errors);

        ParseTree tree = parser.rStart();
        if (hasErrors()) {
            return;
        }
        ProgramParser programParser = new ProgramParser(source);
        programParser.visit(tree);
        Program program = programParser.getProgram();
        RamProgram ramProgram = program.build();
        ramProgram.save(output);

        List<String> sourceLines = Files.readAllLines(source, StandardCharsets.UTF_8);
        List<Instruction> instructions = program.getInstructions();
        for (int address = 0; address < instructions.size(); address++) {
            SourceCodePosition position = instructions.get(address).getPosition();
            String text = sourceLines.get(position.getLine() - 1).trim();
            annotate(address, address + 1, Annotations.Kind.SOURCE, text, position);
        }
        for (Map.Entry<RamLabel, SourceCodePosition> label : program.getLabels().entrySet()) {
            int address = label.getKey().getAddress();
            annotate(address, address + 1, Annotations.Kind.LABEL, label.getKey().getName(), label.getValue());
        }

        publish(context, new CompiledProgram<>(ramProgram, output, OptionalInt.of(0)));
        info("The program has " + instructions.size() + " instructions");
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
        return new AntlrLexer(new RAMLexer(null), TOKEN_TYPES);
    }

    private static Map<Integer, TokenType> createTokenTypes() {
        Map<Integer, TokenType> types = new HashMap<>();
        types.put(RAMLexer.COMMENT, TokenType.COMMENT);
        types.put(RAMLexer.COMMENT2, TokenType.COMMENT);
        types.put(RAMLexer.EOL, TokenType.WHITESPACE);
        types.put(RAMLexer.WS, TokenType.WHITESPACE);
        types.put(RAMLexer.OPCODE_READ, TokenType.RESERVED);
        types.put(RAMLexer.OPCODE_WRITE, TokenType.RESERVED);
        types.put(RAMLexer.OPCODE_LOAD, TokenType.RESERVED);
        types.put(RAMLexer.OPCODE_STORE, TokenType.RESERVED);
        types.put(RAMLexer.OPCODE_ADD, TokenType.RESERVED);
        types.put(RAMLexer.OPCODE_SUB, TokenType.RESERVED);
        types.put(RAMLexer.OPCODE_MUL, TokenType.RESERVED);
        types.put(RAMLexer.OPCODE_DIV, TokenType.RESERVED);
        types.put(RAMLexer.OPCODE_JMP, TokenType.RESERVED);
        types.put(RAMLexer.OPCODE_JZ, TokenType.RESERVED);
        types.put(RAMLexer.OPCODE_JGTZ, TokenType.RESERVED);
        types.put(RAMLexer.OPCODE_HALT, TokenType.RESERVED);
        types.put(RAMLexer.PREP_INPUT, TokenType.PREPROCESSOR);
        types.put(RAMLexer.OP_CONSTANT, TokenType.OPERATOR);
        types.put(RAMLexer.OP_INDIRECT, TokenType.OPERATOR);
        types.put(RAMLexer.LIT_NUMBER, TokenType.LITERAL);
        types.put(RAMLexer.LIT_HEXNUMBER_1, TokenType.LITERAL);
        types.put(RAMLexer.LIT_HEXNUMBER_2, TokenType.LITERAL);
        types.put(RAMLexer.LIT_OCTNUMBER, TokenType.LITERAL);
        types.put(RAMLexer.LIT_BINNUMBER, TokenType.LITERAL);
        types.put(RAMLexer.LIT_STRING_1, TokenType.LITERAL);
        types.put(RAMLexer.LIT_STRING_2, TokenType.LITERAL);
        types.put(RAMLexer.ID_IDENTIFIER, TokenType.IDENTIFIER);
        types.put(RAMLexer.ID_LABEL, TokenType.LABEL);
        return types;
    }
}
