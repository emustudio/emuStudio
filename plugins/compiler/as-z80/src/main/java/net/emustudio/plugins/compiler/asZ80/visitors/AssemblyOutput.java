/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.visitors;

import net.emustudio.emulib.application.annotations.MemoryAnnotations.Entry;
import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.plugins.compiler.asZ80.ast.NameSpace;
import net.emustudio.plugins.compiler.asZ80.ast.Node;

import java.util.List;

final class AssemblyOutput {
    final IntelHEX hex = new IntelHEX();
    private final GenerateCodeVisitor generate = new GenerateCodeVisitor(hex);
    private final CheckExprSizesVisitor check = new CheckExprSizesVisitor();
    private final CollectExprsInOpcodeVisitor collect = new CollectExprsInOpcodeVisitor();
    private final SourceCodeAnnotations annotations = new SourceCodeAnnotations();

    AssemblyOutput(NameSpace env) {
        generate.env = env;
        check.env = env;
        collect.env = env;
    }

    void emit(Node node, int start, int end) {
        node.accept(check);
        if (!check.env.hasNoErrors()) {
            return;
        }
        node.accept(collect);
        hex.setNextAddress(start);
        node.accept(generate);
        annotations.addSource(node, start, end - start);
    }

    List<Entry> annotations(long pluginId) {
        return annotations.entries(pluginId);
    }

    void addLabel(int address, String label) {
        annotations.addLabel(address, label);
    }
}
