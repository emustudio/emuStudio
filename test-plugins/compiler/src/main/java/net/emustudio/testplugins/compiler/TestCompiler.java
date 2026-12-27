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
import java.util.List;
import java.util.OptionalInt;

/**
 * The source code has one hexadecimal byte per line, with an optional comment after {@code ;}.
 */
public class TestCompiler extends AbstractCompiler {
    private final DefaultCompilerContext<ByteCode> context = new DefaultCompilerContext<>();

    public TestCompiler(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(CompilerContext.class, context);
    }

    @Override
    protected void compileInternal(Path source, Path output) throws IOException {
        IntelHEX hex = new IntelHEX();
        int address = 0;
        int lineNumber = 0;
        for (String line : Files.readAllLines(source)) {
            lineNumber++;
            String code = line.split(";", 2)[0].trim();
            if (code.isEmpty()) {
                continue;
            }
            SourceCodePosition position = new SourceCodePosition(source, lineNumber, 0);
            if (!code.matches("[0-9A-Fa-f]{2}")) {
                error("Expected two hexadecimal digits, but found: " + code, position);
                continue;
            }
            hex.add((byte) Integer.parseInt(code, 16));
            annotate(address, address + 1, Annotations.Kind.SOURCE, line, position);
            address++;
        }
        if (!hasErrors()) {
            hex.generate(output);
            publish(context, new CompiledProgram<>(new ByteCode(hex.getCode()), output, OptionalInt.of(0)));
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
