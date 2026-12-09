/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.visitors;

import net.emustudio.emulib.application.annotations.MemoryAnnotations.Entry;
import net.emustudio.plugins.compiler.as8080.ast.Node;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

final class SourceCodeAnnotations {
    private final NavigableMap<Integer, Node> sources = new TreeMap<>();
    private final List<Map.Entry<Integer, String>> labels = new ArrayList<>();

    void addSource(Node statement, int start, int count) {
        for (int address = start; address < start + count; address++) {
            sources.put(address, statement);
        }
    }

    void addLabel(int address, String label) {
        labels.add(Map.entry(address, label));
    }

    List<Entry> entries(long pluginId) {
        List<Entry> entries = new ArrayList<>();
        Node statement = null;
        int start = 0;
        int end = 0;
        for (Map.Entry<Integer, Node> source : sources.entrySet()) {
            int address = source.getKey();
            if (address != end || statement != source.getValue()) {
                if (statement != null) {
                    entries.add(new Entry(pluginId, entries.size(), start, end, "source", "", statement.position));
                }
                statement = source.getValue();
                start = address;
            }
            end = address + 1;
        }
        if (statement != null) {
            entries.add(new Entry(pluginId, entries.size(), start, end, "source", "", statement.position));
        }
        for (Map.Entry<Integer, String> label : labels) {
            int address = label.getKey();
            entries.add(new Entry(pluginId, entries.size(), address, address + 1, "label", label.getValue(), null));
        }
        return List.copyOf(entries);
    }
}
