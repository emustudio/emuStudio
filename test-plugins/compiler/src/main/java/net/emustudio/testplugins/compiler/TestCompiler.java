/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.testplugins.compiler;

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
import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.compiler.TokenType;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The source code has one hexadecimal byte per line, with an optional comment after {@code ;}. A line
 * {@code include "file"} compiles the file there, relative to the directory of the including file.
 */
public class TestCompiler extends AbstractCompiler {
    private static final String INCLUDE = "include";
    private static final Pattern INCLUDE_LINE = Pattern.compile(INCLUDE + "\\s+\"([^\"]+)\"");

    private final DefaultCompilerContext<ByteCode> context = new DefaultCompilerContext<>();

    public TestCompiler(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(CompilerContext.class, context);
    }

    @Override
    protected void compileInternal(Path source, Path output) throws IOException {
        IntelHEX hex = new IntelHEX();
        compileFile(source, hex, new ArrayDeque<>());
        if (!hasErrors()) {
            hex.generate(output);
            publish(context, new CompiledProgram<>(new ByteCode(hex.getCode()), output, OptionalInt.of(0)));
        }
    }

    private void compileFile(Path file, IntelHEX hex, Deque<Path> including) throws IOException {
        including.push(file.toAbsolutePath().normalize());
        int lineNumber = 0;
        for (String line : Files.readAllLines(file)) {
            lineNumber++;
            String code = line.split(";", 2)[0].trim();
            if (code.isEmpty()) {
                continue;
            }
            SourceCodePosition position = new SourceCodePosition(file, lineNumber, line.indexOf(code.charAt(0)));
            Matcher include = INCLUDE_LINE.matcher(code);
            if (include.matches()) {
                SourceCodePosition pathPosition = new SourceCodePosition(file, lineNumber, line.indexOf('"'));
                compileInclude(file, include.group(1), pathPosition, hex, including);
            } else if (!code.matches("[0-9A-Fa-f]{2}")) {
                error("Expected two hexadecimal digits, but found: " + code, position);
            } else {
                int address = hex.getCode().size();
                hex.add((byte) Integer.parseInt(code, 16));
                annotate(address, address + 1, Annotations.Kind.SOURCE, line, position);
            }
        }
        including.pop();
    }

    private void compileInclude(Path file, String name, SourceCodePosition position, IntelHEX hex,
                                Deque<Path> including) {
        Path included = file.toAbsolutePath().getParent().resolve(name).normalize();
        if (including.contains(included)) {
            error("The file includes itself: " + name, position);
            return;
        }
        try {
            compileFile(included, hex, including);
        } catch (IOException e) {
            including.pop();
            error("Cannot read the included file: " + name, position);
        }
    }

    @Override
    public List<FileType> getSourceFileTypes() {
        return List.of(new FileType("Test source code", "exs"));
    }

    @Override
    public List<FileType> getOutputFileTypes() {
        return List.of(new FileType("Intel HEX", "hex"));
    }

    @Override
    public LexicalAnalyzer createLexer() {
        return new Lexer();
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

    private static final class Lexer implements LexicalAnalyzer {
        private String text = "";
        private int position;

        @Override
        public void reset(char[] text, int offset, int length) {
            this.text = new String(text, offset, length);
            this.position = 0;
        }

        @Override
        public Token next() {
            int start = position;
            if (start == text.length()) {
                return new Token(TokenType.EOF, start, "");
            }
            if (text.startsWith(INCLUDE, start)) {
                position = start + INCLUDE.length();
                return new Token(TokenType.PREPROCESSOR, start, INCLUDE);
            }
            if (text.charAt(start) == '"') {
                int close = text.indexOf('"', start + 1);
                int lineEnd = text.indexOf('\n', start);
                position = close >= 0 && (lineEnd < 0 || close < lineEnd) ? close + 1
                        : lineEnd < 0 ? text.length() : lineEnd;
                return new Token(TokenType.INCLUDE_PATH, start, text.substring(start, position));
            }
            if (text.charAt(start) == ';') {
                int end = text.indexOf('\n', start);
                position = end < 0 ? text.length() : end;
                return new Token(TokenType.COMMENT, start, text.substring(start, position));
            }
            position++;
            char c = text.charAt(start);
            TokenType type = Character.isWhitespace(c) ? TokenType.WHITESPACE
                    : Character.digit(c, 16) >= 0 ? TokenType.LITERAL : TokenType.ERROR;
            return new Token(type, start, String.valueOf(c));
        }
    }
}
