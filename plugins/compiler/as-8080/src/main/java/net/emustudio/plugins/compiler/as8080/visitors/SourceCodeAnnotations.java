/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.visitors;

import net.emustudio.emulib.application.annotations.MemoryAnnotations.Entry;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.as8080.ast.Node;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

final class SourceCodeAnnotations {
    private final SourceCodePosition[] sources = new SourceCodePosition[0x10000];
    private final List<Map.Entry<Integer, String>> labels = new ArrayList<>();

    void addSource(Node statement, int start, int count) {
        Arrays.fill(sources, start, start + count, statement.position);
    }

    void addLabel(int address, String label) {
        labels.add(Map.entry(address, label));
    }

    List<Entry> entries(long pluginId) {
        List<Entry> entries = new ArrayList<>();
        for (int start = 0; start < sources.length; ) {
            SourceCodePosition position = sources[start];
            int end = start + 1;
            while (end < sources.length && sources[end] == position) {
                end++;
            }
            if (position != null) {
                entries.add(new Entry(pluginId, entries.size(), start, end, "source", "", position));
            }
            start = end;
        }
        for (Map.Entry<Integer, String> label : labels) {
            int address = label.getKey();
            entries.add(new Entry(pluginId, entries.size(), address, address + 1, "label", label.getValue(), null));
        }
        return List.copyOf(entries);
    }
}
