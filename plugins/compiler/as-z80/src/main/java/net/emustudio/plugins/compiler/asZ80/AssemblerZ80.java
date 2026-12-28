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
package net.emustudio.plugins.compiler.asZ80;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.number.Numbers;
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
import net.emustudio.plugins.compiler.asZ80.ast.Node;
import net.emustudio.plugins.compiler.asZ80.ast.Program;
import net.emustudio.plugins.compiler.asZ80.ast.pseudo.PseudoLabel;
import net.emustudio.plugins.compiler.asZ80.visitors.*;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Vocabulary;
import org.antlr.v4.runtime.tree.ParseTree;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Zilog Z80 assembler.
 * <p>
 * The output is an Intel HEX file. The compiled program is the code by address; its entry point is the lowest address.
 * Labels, source lines and comments at the end of lines become annotations.
 */
public class AssemblerZ80 extends AbstractCompiler {
    private static final List<FileType> SOURCE_FILE_TYPES = List.of(
            new FileType("Assembler source", "asm"),
            new FileType("Include file", "inc")
    );
    private static final List<FileType> OUTPUT_FILE_TYPES = List.of(new FileType("Intel HEX", "hex"));
    static final Map<Integer, TokenType> TOKEN_TYPES = createTokenTypes();

    private final DefaultCompilerContext<ByteCode> context = new DefaultCompilerContext<>();

    public AssemblerZ80(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(CompilerContext.class, context);
    }

    @Override
    protected void compileInternal(Path source, Path output) throws IOException {
        SyntaxErrorListener errors = new SyntaxErrorListener(source, this::report);
        AsZ80Lexer lexer = new AsZ80Lexer(CharStreams.fromPath(source, StandardCharsets.UTF_8));
        lexer.removeErrorListeners();
        lexer.addErrorListener(errors);
        AsZ80Parser parser = new AsZ80Parser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        parser.addErrorListener(errors);

        ParseTree tree = parser.rStart();
        if (hasErrors()) {
            return;
        }

        Program program = new Program();
        program.setFile(source);
        new CreateProgramVisitor(program).visit(tree);

        IntelHEX hex = new IntelHEX();
        EvaluateExprVisitor evaluateExprVisitor = new EvaluateExprVisitor();
        List<CodeRange> codeRanges = new ArrayList<>();
        NodeVisitor[] visitors = new NodeVisitor[]{
                new ExpandIncludesVisitor(),
                new CheckDeclarationsVisitor(),
                new ExpandMacrosVisitor(),
                new SortMacroArgumentsVisitor(),
                // macro expansion could bring re-definition of declarations, but we cannot check declarations again
                // until the macro is properly integrated (b/c we could see multiple macro defs on multiple calls)
                new CheckDeclarationsVisitor(),
                evaluateExprVisitor,
                new CheckExprSizesVisitor(),
                new CollectExprsInOpcodeVisitor(),
                new GenerateCodeVisitor(hex, (statement, start, end) -> codeRanges.add(new CodeRange(statement, start, end)))
        };

        try {
            for (NodeVisitor visitor : visitors) {
                visitor.visit(program);
            }
        } finally {
            for (CompileError error : program.env().getErrors()) {
                error(error.msg, error.getPosition().orElse(null));
            }
        }
        if (hasErrors()) {
            return;
        }

        hex.generate(output);
        annotate(evaluateExprVisitor.getLabels(), codeRanges);

        NavigableMap<Integer, Byte> code = hex.getCode();
        OptionalInt entryPoint = code.isEmpty() ? OptionalInt.empty() : OptionalInt.of(hex.findProgramLocation());
        publish(context, new CompiledProgram<>(new ByteCode(code), output, entryPoint));
        info("Output: " + output);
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
        return new AntlrLexer(new AsZ80Lexer(null), TOKEN_TYPES);
    }

    private void annotate(List<PseudoLabel> labels, List<CodeRange> codeRanges) throws IOException {
        for (PseudoLabel label : labels) {
            if (label.getAddress() >= 0) {
                int address = label.getAddress();
                annotate(address, address + 1, Annotations.Kind.LABEL, label.label, label.getPosition().orElse(null));
                label.getComment().ifPresent(comment -> annotate(
                        address, address + 1, Annotations.Kind.COMMENT, comment, label.getPosition().orElse(null)
                ));
            }
        }

        SourceLines sourceLines = new SourceLines();
        for (CodeRange range : codeRanges) {
            Optional<SourceCodePosition> position = range.statement.getPosition();
            if (position.isPresent()) {
                String text = sourceLines.get(position.get());
                annotate(range.start, range.end, Annotations.Kind.SOURCE, text, position.get());
            }
            range.statement.getComment().ifPresent(comment -> annotate(
                    range.start, range.start + 1, Annotations.Kind.COMMENT, comment, position.orElse(null)
            ));
        }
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
        return types;
    }

    private static final class CodeRange {
        private final Node statement;
        private final int start;
        private final int end;

        private CodeRange(Node statement, int start, int end) {
            this.statement = statement;
            this.start = start;
            this.end = end;
        }
    }

    /**
     * Lines of source files, read once per file.
     */
    private static final class SourceLines {
        private final Map<Path, String[]> files = new HashMap<>();

        String get(SourceCodePosition position) throws IOException {
            String[] lines = files.get(position.getFile());
            if (lines == null) {
                lines = new String(Files.readAllBytes(position.getFile()), StandardCharsets.UTF_8).split("\n", -1);
                files.put(position.getFile(), lines);
            }
            int index = position.getLine() - 1;
            return (index < lines.length) ? lines[index].trim() : "";
        }
    }
}
