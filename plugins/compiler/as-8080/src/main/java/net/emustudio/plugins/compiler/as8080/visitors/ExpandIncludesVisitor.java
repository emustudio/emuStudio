/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.visitors;

import net.emustudio.emulib.plugin.compiler.antlr.SyntaxErrorListener;
import net.emustudio.plugins.compiler.as8080.As8080Lexer;
import net.emustudio.plugins.compiler.as8080.As8080Parser;
import net.emustudio.plugins.compiler.as8080.ast.Program;
import net.emustudio.plugins.compiler.as8080.ast.pseudo.PseudoInclude;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.tree.ParseTree;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static net.emustudio.plugins.compiler.as8080.CompileError.*;

/**
 * Integrate "include" files and remove PseudoInclude
 * <p>
 * Relative include paths are resolved against the directory of the including file.
 */
public class ExpandIncludesVisitor extends NodeVisitor {
    private final Set<String> includedFiles;

    public ExpandIncludesVisitor() {
        this.includedFiles = Collections.emptySet();
    }

    public ExpandIncludesVisitor(Set<String> includedFiles) {
        this.includedFiles = Objects.requireNonNull(includedFiles);
    }

    @Override
    public void visit(PseudoInclude node) {
        if (includedFiles.contains(node.filename)) {
            fatalError(infiniteLoopDetected(node, "include"));
        }

        Path path = findIncludePath(node);
        try {
            AtomicBoolean syntaxErrors = new AtomicBoolean();
            SyntaxErrorListener errorListener = new SyntaxErrorListener(path, message -> {
                syntaxErrors.set(true);
                error(syntaxError(message));
            });

            As8080Lexer lexer = new As8080Lexer(CharStreams.fromPath(path, StandardCharsets.UTF_8));
            lexer.removeErrorListeners();
            lexer.addErrorListener(errorListener);
            CommonTokenStream stream = new CommonTokenStream(lexer);
            As8080Parser parser = new As8080Parser(stream);
            parser.removeErrorListeners();
            parser.addErrorListener(errorListener);
            stream.fill();
            ParseTree tree = parser.rStart();
            if (syntaxErrors.get()) {
                node.exclude();
                return;
            }

            Program program = new Program(node.line, node.column, env);
            program.setFile(path);
            new CreateProgramVisitor(program).visit(tree);

            Set<String> alreadyIncludedFiles = new HashSet<>(includedFiles);
            alreadyIncludedFiles.add(node.filename);
            new ExpandIncludesVisitor(alreadyIncludedFiles).visit(program);

            node.addChildren(program.getChildren());
            node.exclude();
        } catch (IOException e) {
            error(couldNotReadFile(node, path, e));
        }
    }

    private Path findIncludePath(PseudoInclude node) {
        String fileName = node.filename
                .replace("/", File.separator)
                .replace("\\", File.separator);
        Path path = Path.of(fileName);
        if (path.isAbsolute()) {
            return path;
        }
        return node.getFile()
                .map(Path::toAbsolutePath)
                .map(Path::getParent)
                .map(dir -> dir.resolve(path))
                .orElse(path)
                .normalize();
    }
}
