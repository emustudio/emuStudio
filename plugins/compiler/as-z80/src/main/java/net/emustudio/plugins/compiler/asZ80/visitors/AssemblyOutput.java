/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.visitors;

import net.emustudio.emulib.application.annotations.MemoryAnnotations.Entry;
import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.plugins.compiler.asZ80.output.ProgramImage;
import net.emustudio.plugins.compiler.asZ80.ast.Evaluated;
import net.emustudio.plugins.compiler.asZ80.ast.NameSpace;
import net.emustudio.plugins.compiler.asZ80.ast.Node;

import java.util.List;

final class AssemblyOutput {
    final ProgramImage image;
    private final GenerateCodeVisitor generate;
    private final CheckExprSizesVisitor check;
    private final CollectExprsInOpcodeVisitor collect;
    private final SourceCodeAnnotations annotations = new SourceCodeAnnotations();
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

    void emit(Node node, int start, int logicalStart, int end) {
        try {
            node.accept(check);
            if (!check.env.hasNoErrors()) {
                return;
            }
            node.accept(collect);
            generate.moveTo(start, logicalStart);
            node.accept(generate);
            annotations.addSource(node, start, end - start);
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

    List<Entry> annotations(long pluginId) {
        return annotations.entries(pluginId);
    }

    void addLabel(int address, String label) {
        annotations.addLabel(address, label);
    }
}
