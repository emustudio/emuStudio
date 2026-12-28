/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.visitors;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.plugins.compiler.asZ80.DeferredSource.SourceStatement;
import net.emustudio.plugins.compiler.asZ80.ast.Evaluated;
import net.emustudio.plugins.compiler.asZ80.ast.NameSpace;
import net.emustudio.plugins.compiler.asZ80.ast.Node;
import net.emustudio.plugins.compiler.asm.ProgramImage;
import net.emustudio.plugins.compiler.asm.SourceAnnotations;

final class AssemblyOutput {
    final ProgramImage image;
    final SourceAnnotations annotations = new SourceAnnotations();
    private final GenerateCodeVisitor generate;
    private final CheckExprSizesVisitor check;
    private final CollectExprsInOpcodeVisitor collect;
    private CompileException relocationFailure;

    AssemblyOutput(NameSpace env, boolean prl) {
        image = new ProgramImage(prl);
        generate = new GenerateCodeVisitor(image);
        check = new CheckExprSizesVisitor(image);
        collect = new CollectExprsInOpcodeVisitor(image);
        generate.env = env;
        check.env = env;
        collect.env = env;
    }

    void emit(Node node, SourceStatement statement, int start, int logicalStart, int end) {
        try {
            int errorCount = check.env.getErrors().size();
            node.accept(check);
            if (check.env.getErrors().size() > errorCount) {
                return;
            }
            node.accept(collect);
            generate.moveTo(start, logicalStart);
            node.accept(generate);
            annotations.addSource(start, end, node.position, statement.text(), statement.comment());
        } catch (CompileException failure) {
            recordRelocationFailure(failure);
        }
    }

    void requireInvariant(Evaluated value, String operand) {
        if (value != null && image.isPrl()) {
            try {
                image.requireInvariant(value.relocation, value.position, operand);
            } catch (CompileException failure) {
                recordRelocationFailure(failure);
            }
        }
    }

    boolean relocatesByte(Evaluated value) {
        if (image.isPrl()) {
            try {
                image.recordReferences(value.relocation);
                return value.relocation.byteOffset(1, value.position) == 0;
            } catch (CompileException failure) {
                recordRelocationFailure(failure);
            }
        }
        return false;
    }

    void recordRelocationFailure(CompileException failure) {
        if (!image.isPrl()) {
            throw failure;
        }
        if (relocationFailure == null) {
            relocationFailure = failure;
        }
    }

    void checkRelocation() {
        if (relocationFailure != null) {
            throw relocationFailure;
        }
    }
}
