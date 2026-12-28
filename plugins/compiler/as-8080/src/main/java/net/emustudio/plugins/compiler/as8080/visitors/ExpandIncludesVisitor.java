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
