/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8086.visitors;

import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8086.As8086Lexer;
import net.emustudio.plugins.compiler.as8086.ast.Declaration;
import net.emustudio.plugins.compiler.as8086.ast.Directive;
import net.emustudio.plugins.compiler.as8086.ast.Instruction;
import net.emustudio.plugins.compiler.as8086.ast.Node;
import net.emustudio.plugins.compiler.as8086.ast.Program;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.Token;

import java.util.function.Function;

/**
 * Annotates the generated code with labels, source lines and their comments.
 * <p>
 * Consecutive statements of one source line, such as an expanded macro, have one annotation.
 */
public final class SourceCodeAnnotationsVisitor extends NodeVisitor {
    private final GenerateCodeVisitor code;
    private final Function<SourceCodePosition, String> lines;
    private final Output output;

    private SourceCodePosition position;
    private int start;
    private int end;

    /**
     * Creates the visitor. It can be used after the code is generated.
     *
     * @param code   finished code generation
     * @param lines  finds the text of a source line
     * @param output receives the annotations
     */
    public SourceCodeAnnotationsVisitor(GenerateCodeVisitor code, Function<SourceCodePosition, String> lines,
                                        Output output) {
        this.code = code;
        this.lines = lines;
        this.output = output;
    }

    @Override
    public void visit(Program program) {
        super.visit(program);
        finishSource();
    }

    /**
     * Annotates the address of a label. Constants have no address.
     */
    @Override
    public void visit(Declaration node) {
        Integer address = code.addressOf(node);
        if (address != null) {
            output.annotate(address, address + 1, Annotations.Kind.LABEL, node.name, node.position);
        }
    }

    @Override
    public void visit(Directive.Data node) {
        source(node);
    }

    @Override
    public void visit(Directive.Even node) {
        source(node);
    }

    @Override
    public void visit(Instruction node) {
        source(node);
    }

    private void source(Node node) {
        Integer nodeStart = code.addressOf(node);
        if (nodeStart == null) {
            return;
        }
        if (!node.position.equals(position) || nodeStart != end) {
            finishSource();
            position = node.position;
            start = nodeStart;
        }
        end = code.endOf(node);
    }

    private void finishSource() {
        if (position == null) {
            return;
        }
        String line = lines.apply(position);
        int comment = findComment(line);
        output.annotate(start, end, Annotations.Kind.SOURCE, line.substring(0, comment).trim(), position);
        String text = line.substring(comment).replaceFirst("^;+", "").trim();
        if (!text.isEmpty()) {
            output.annotate(start, start + 1, Annotations.Kind.COMMENT, text, position);
        }
        position = null;
    }

    private static int findComment(String line) {
        As8086Lexer lexer = new As8086Lexer(CharStreams.fromString(line));
        lexer.removeErrorListeners();
        for (Token token = lexer.nextToken(); token.getType() != Token.EOF; token = lexer.nextToken()) {
            if (token.getType() == As8086Lexer.COMMENT) {
                return line.offsetByCodePoints(0, token.getStartIndex());
            }
        }
        return line.length();
    }

    /**
     * Receives annotations of the compiled program.
     */
    @FunctionalInterface
    public interface Output {
        void annotate(int start, int end, Annotations.Kind kind, String text, SourceCodePosition position);
    }
}
