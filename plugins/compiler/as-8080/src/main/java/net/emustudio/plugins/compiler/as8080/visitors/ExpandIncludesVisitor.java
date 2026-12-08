/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.visitors;

import net.emustudio.emulib.plugin.compiler.IncludePaths;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.antlr.ParserErrorListener;
import net.emustudio.plugins.compiler.as8080.As8080Lexer;
import net.emustudio.plugins.compiler.as8080.As8080Parser;
import net.emustudio.plugins.compiler.as8080.ast.Program;
import net.emustudio.plugins.compiler.as8080.ast.pseudo.PseudoInclude;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.tree.ParseTree;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static net.emustudio.plugins.compiler.as8080.CompileError.couldNotReadFile;
import static net.emustudio.plugins.compiler.as8080.CompileError.infiniteLoopDetected;

/**
 * Integrate "include" files and remove PseudoInclude
 */
public class ExpandIncludesVisitor extends NodeVisitor {
    private final SourceReader reader;
    private final Set<Path> ancestors;

    public ExpandIncludesVisitor() {
        this(Files::readString);
    }

    public ExpandIncludesVisitor(SourceReader reader) {
        this(reader, Set.of());
    }

    private ExpandIncludesVisitor(SourceReader reader, Set<Path> ancestors) {
        this.reader = reader;
        this.ancestors = ancestors;
    }

    @Override
    public void visit(PseudoInclude node) {
        Path include = IncludePaths.resolve(Path.of(node.position.fileName), node.filename);
        String fileName = include.toString();
        try {
            Set<Path> includedFiles = new HashSet<>(ancestors);
            if (!includedFiles.add(include.toRealPath())) {
                fatalError(infiniteLoopDetected(node, "include"));
            }
            As8080Lexer lexer = new As8080Lexer(CharStreams.fromString(reader.read(include), fileName));
            ParserErrorListener listener = new ParserErrorListener(fileName);
            lexer.removeErrorListeners();
            lexer.addErrorListener(listener);
            CommonTokenStream stream = new CommonTokenStream(lexer);
            As8080Parser parser = new As8080Parser(stream);
            parser.removeErrorListeners();
            parser.addErrorListener(listener);
            ParseTree tree = parser.rStart();
            Program program = new Program(new SourceCodePosition(node.position.line, node.position.column, fileName), env);

            new CreateProgramVisitor(program).visit(tree);
            new ExpandIncludesVisitor(reader, includedFiles).visit(program);

            node.addChildren(program.getChildren());
            node.exclude();
        } catch (IOException e) {
            error(couldNotReadFile(node, fileName, e));
        }
    }

    @FunctionalInterface
    public interface SourceReader {
        String read(Path path) throws IOException;
    }
}
