/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.antlr.SyntaxErrorListener;
import net.emustudio.plugins.compiler.asm.ast.Node;
import net.emustudio.plugins.compiler.asm.ast.Program;
import net.emustudio.plugins.compiler.asm.i8080.Assembler8080;
import net.emustudio.plugins.compiler.asm.visitors.CreateProgramVisitor;
import net.emustudio.plugins.compiler.asm.z80.AssemblerZ80;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Lexer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;

public class Utils {
    public static AssemblerCompiler createAssembler(Dialect dialect, ApplicationApi applicationApi,
                                                    PluginSettings settings) {
        return dialect == Dialect.I8080
                ? new Assembler8080(0L, applicationApi, settings) : new AssemblerZ80(0L, applicationApi, settings);
    }

    public static List<Token> getTokens(Dialect dialect, String variation) {
        Lexer lexer = dialect.createLexer(CharStreams.fromString(variation));
        CommonTokenStream stream = new CommonTokenStream(lexer);
        stream.fill();
        return stream.getTokens();
    }

    public static ParseTree parse(Dialect dialect, String program) {
        Lexer lexer = dialect.createLexer(CharStreams.fromString(program));
        CommonTokenStream stream = new CommonTokenStream(lexer);
        AsmParser parser = new DialectParser(dialect, stream);
        parser.removeErrorListeners();
        parser.addErrorListener(new SyntaxErrorListener(Path.of("test.asm"), message -> {
            throw new CompileException(message.getText(), message.getPosition().orElse(null));
        }));
        stream.fill();
        return parser.rStart();
    }

    public static Program parseProgram(Dialect dialect, String programString) {
        ParseTree tree = parse(dialect, programString);
        Program program = new Program(Path.of("test.asm"));
        CreateProgramVisitor visitor = new CreateProgramVisitor(program);
        visitor.visit(tree);
        return program;
    }

    public static void assertTokenTypes(Dialect dialect, String variation, int... expectedTypes) {
        List<Token> tokens = getTokens(dialect, variation);
        assertTokenTypes(tokens, expectedTypes);
    }

    public static void assertTokenTypes(List<Token> tokens, int... expectedTypes) {
        assertEquals("Tokens: " + tokens, expectedTypes.length, tokens.size());
        for (int i = 0; i < expectedTypes.length; i++) {
            Token token = tokens.get(i);
            assertEquals(token.toString(), expectedTypes[i], token.getType());
        }
    }

    public static void assertTokenTypesIgnoreCase(Dialect dialect, String base, int... expectedTypes) {
        forStringCaseVariations(base, variation -> assertTokenTypes(dialect, variation, expectedTypes));
    }

    public static void forStringCaseVariations(String base, Consumer<String> f) {
        Random r = new Random();
        List<String> variations = new ArrayList<>();
        variations.add(base);
        variations.add(base.toLowerCase());
        variations.add(base.toUpperCase());
        for (int i = 0; i < 5; i++) {
            byte[] chars = base.getBytes();
            for (int j = 0; j < base.length(); j++) {
                if (r.nextBoolean()) {
                    chars[j] = Character.valueOf((char) chars[j]).toString().toUpperCase().getBytes()[0];
                } else {
                    chars[j] = Character.valueOf((char) chars[j]).toString().toLowerCase().getBytes()[0];
                }
            }
            variations.add(new String(chars));
        }
        for (String variation : variations) {
            f.accept(variation);
        }
    }

    public static void assertTrees(Node expected, Node result) {
        assertEquals("Children size does not match", expected.getChildren().size(), result.getChildren().size());
        assertEquals("Nodes are different", expected.getClass(), result.getClass());
        for (int i = 0; i < expected.getChildren().size(); i++) {
            Node expectedChild = expected.getChild(i);
            Node resultChild = result.getChild(i);
            assertEquals(expectedChild, resultChild);
            assertTrees(expectedChild, resultChild);
        }
    }

    public static void write(File file, String content) throws IOException {
        BufferedWriter writer = new BufferedWriter(new FileWriter(file));
        writer.write(content);
        writer.close();
    }
}
