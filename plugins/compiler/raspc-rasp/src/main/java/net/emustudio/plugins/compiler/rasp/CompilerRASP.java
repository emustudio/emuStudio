/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2016-2017  Michal Šipoš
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
package net.emustudio.plugins.compiler.rasp;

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
import net.emustudio.plugins.compiler.rasp.ast.Instruction;
import net.emustudio.plugins.compiler.rasp.ast.Program;
import net.emustudio.plugins.compiler.rasp.ast.ProgramParser;
import net.emustudio.plugins.memory.rasp.api.RaspLabel;
import net.emustudio.plugins.memory.rasp.api.RaspProgram;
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
 * Assembler of the RASP machine.
 * <p>
 * The compiled program is a {@link RaspProgram}; it is saved as a program image. The memory loads it, and the program
 * starts at its first instruction.
 */
public class CompilerRASP extends AbstractCompiler {
    private static final List<FileType> SOURCE_FILE_TYPES = List.of(new FileType("RASP source", "rasp"));
    private static final List<FileType> OUTPUT_FILE_TYPES = List.of(RaspProgram.IMAGE);
    private static final Map<Integer, TokenType> TOKEN_TYPES = createTokenTypes();

    private final DefaultCompilerContext<RaspProgram> context = new DefaultCompilerContext<>();

    public CompilerRASP(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(CompilerContext.class, context);
    }

    @Override
    protected void compileInternal(Path source, Path output) throws IOException {
        SyntaxErrorListener errors = new SyntaxErrorListener(source, this::report);
        RASPLexer lexer = new RASPLexer(CharStreams.fromPath(source, StandardCharsets.UTF_8));
        lexer.removeErrorListeners();
        lexer.addErrorListener(errors);
        RASPParser parser = new RASPParser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        parser.addErrorListener(errors);

        ParseTree tree = parser.rStart();
        if (hasErrors()) {
            return;
        }
        ProgramParser programParser = new ProgramParser(source);
        programParser.visit(tree);
        Program program = programParser.getProgram();
        RaspProgram raspProgram = program.build();
        raspProgram.save(output);

        List<String> sourceLines = Files.readAllLines(source, StandardCharsets.UTF_8);
        for (Instruction instruction : program.getInstructions()) {
            SourceCodePosition position = instruction.getPosition();
            String text = sourceLines.get(position.getLine() - 1).trim();
            int address = instruction.getAddress();
            annotate(address, address + instruction.getInstruction().getLength(), Annotations.Kind.SOURCE, text, position);
        }
        for (Map.Entry<RaspLabel, SourceCodePosition> label : program.getLabels().entrySet()) {
            int address = label.getKey().getAddress();
            annotate(address, address + 1, Annotations.Kind.LABEL, label.getKey().getName(), label.getValue());
        }

        int entryPoint = raspProgram.getEntryPoint();
        publish(context, new CompiledProgram<>(raspProgram, output, OptionalInt.of(entryPoint)));
        info("The program starts at address " + entryPoint);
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
        return new AntlrLexer(new RASPLexer(null), TOKEN_TYPES);
    }

    private static Map<Integer, TokenType> createTokenTypes() {
        Map<Integer, TokenType> types = new HashMap<>();
        types.put(RASPLexer.COMMENT, TokenType.COMMENT);
        types.put(RASPLexer.COMMENT2, TokenType.COMMENT);
        types.put(RASPLexer.EOL, TokenType.WHITESPACE);
        types.put(RASPLexer.WS, TokenType.WHITESPACE);
        types.put(RASPLexer.OPCODE_READ, TokenType.RESERVED);
        types.put(RASPLexer.OPCODE_WRITE, TokenType.RESERVED);
        types.put(RASPLexer.OPCODE_LOAD, TokenType.RESERVED);
        types.put(RASPLexer.OPCODE_STORE, TokenType.RESERVED);
        types.put(RASPLexer.OPCODE_ADD, TokenType.RESERVED);
        types.put(RASPLexer.OPCODE_SUB, TokenType.RESERVED);
        types.put(RASPLexer.OPCODE_MUL, TokenType.RESERVED);
        types.put(RASPLexer.OPCODE_DIV, TokenType.RESERVED);
        types.put(RASPLexer.OPCODE_JMP, TokenType.RESERVED);
        types.put(RASPLexer.OPCODE_JZ, TokenType.RESERVED);
        types.put(RASPLexer.OPCODE_JGTZ, TokenType.RESERVED);
        types.put(RASPLexer.OPCODE_HALT, TokenType.RESERVED);
        types.put(RASPLexer.PREP_ORG, TokenType.PREPROCESSOR);
        types.put(RASPLexer.PREP_INPUT, TokenType.PREPROCESSOR);
        types.put(RASPLexer.OP_CONSTANT, TokenType.OPERATOR);
        types.put(RASPLexer.LIT_NUMBER, TokenType.LITERAL);
        types.put(RASPLexer.LIT_HEXNUMBER_1, TokenType.LITERAL);
        types.put(RASPLexer.LIT_HEXNUMBER_2, TokenType.LITERAL);
        types.put(RASPLexer.LIT_OCTNUMBER, TokenType.LITERAL);
        types.put(RASPLexer.LIT_BINNUMBER, TokenType.LITERAL);
        types.put(RASPLexer.ID_IDENTIFIER, TokenType.IDENTIFIER);
        types.put(RASPLexer.ID_LABEL, TokenType.LABEL);
        return types;
    }
}
