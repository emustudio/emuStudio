/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Collects labels, source lines and comments of the assembled code by its physical address.
 */
public final class SourceAnnotations {
    private final Source[] sources = new Source[0x10000];
    private final List<Entry> labels = new ArrayList<>();

    /**
     * Assigns a memory range to a statement. The code of an earlier statement at the same addresses is lost.
     */
    public void addSource(int start, int end, SourceCodePosition position, String line, String comment) {
        Arrays.fill(sources, start, end, new Source(position, line, comment));
    }

    public void addLabel(int address, String label, String comment, SourceCodePosition position) {
        labels.add(new Entry(address, address + 1, Annotations.Kind.LABEL, label, position));
        if (!comment.isEmpty()) {
            labels.add(new Entry(address, address + 1, Annotations.Kind.COMMENT, comment, position));
        }
    }

    List<Entry> entries() {
        List<Entry> entries = new ArrayList<>(labels);
        for (int start = 0, end; start < sources.length; start = end) {
            Source source = sources[start];
            end = start + 1;
            while (end < sources.length && isSameSource(source, sources[end])) {
                end++;
            }
            if (source != null) {
                entries.add(new Entry(start, end, Annotations.Kind.SOURCE, source.line, source.position));
                if (!source.comment.isEmpty()) {
                    entries.add(new Entry(start, start + 1, Annotations.Kind.COMMENT, source.comment, source.position));
                }
            }
        }
        return entries;
    }

    private static boolean isSameSource(Source a, Source b) {
        return a == b || (a != null && b != null && a.position.equals(b.position));
    }

    static final class Entry {
        final int start;
        final int end;
        final Annotations.Kind kind;
        final String text;
        final SourceCodePosition position;

        private Entry(int start, int end, Annotations.Kind kind, String text, SourceCodePosition position) {
            this.start = start;
            this.end = end;
            this.kind = kind;
            this.text = text;
            this.position = position;
        }
    }

    private static final class Source {
        final SourceCodePosition position;
        final String line;
        final String comment;

        Source(SourceCodePosition position, String line, String comment) {
            this.position = position;
            this.line = line;
            this.comment = comment;
        }
    }
}
