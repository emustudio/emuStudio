/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.visitors;

import net.emustudio.emulib.application.annotations.MemoryAnnotations.Entry;
import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asZ80.ast.NameSpace;
import net.emustudio.plugins.compiler.asZ80.ast.Node;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

final class AssemblyOutput {
    final IntelHEX hex = new IntelHEX();
    private final GenerateCodeVisitor generate = new GenerateCodeVisitor(hex);
    private final CheckExprSizesVisitor check = new CheckExprSizesVisitor();
    private final CollectExprsInOpcodeVisitor collect = new CollectExprsInOpcodeVisitor();
    private final SourceRange[] source = new SourceRange[0x10000];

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
        Arrays.fill(source, start, end, new SourceRange(node.position));
    }

    List<Entry> annotations(long pluginId, List<Map.Entry<Integer, String>> labels) {
        List<Entry> result = new ArrayList<>();
        for (int address = 0; address < source.length; ) {
            SourceRange range = source[address];
            int end = address + 1;
            while (end < source.length && source[end] == range) {
                end++;
            }
            if (range != null) {
                result.add(new Entry(pluginId, result.size(), address, end, "source", "", range.position));
            }
            address = end;
        }
        for (Map.Entry<Integer, String> label : labels) {
            int address = label.getKey();
            result.add(new Entry(pluginId, result.size(), address, address + 1, "label", label.getValue(), null));
        }
        return List.copyOf(result);
    }

    private static final class SourceRange {
        final SourceCodePosition position;

        SourceRange(SourceCodePosition position) {
            this.position = position;
        }
    }
}
