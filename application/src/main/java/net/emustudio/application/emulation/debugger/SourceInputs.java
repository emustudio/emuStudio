/* SPDX-FileCopyrightText: 2026 Peter Jakubčo
SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Exact source texts read by the compiler. */
final class SourceInputs {
    private final Map<Path, SourceText> files;

    private SourceInputs(Map<Path, SourceText> files) {
        this.files = Collections.unmodifiableMap(files);
    }

    static SourceInputs of(Compiler compiler, Map<Path, String> texts) {
        Map<Path, SourceText> files = new LinkedHashMap<>();
        for (Map.Entry<Path, String> input : texts.entrySet()) {
            Path path = normalize(input.getKey());
            SourceText previous = files.get(path);
            if (previous != null && !previous.text.equals(input.getValue()))
                throw new IllegalArgumentException("Conflicting source inputs: " + path);
            if (previous == null) files.put(path, SourceText.lex(compiler, path, input.getValue()));
        }
        return new SourceInputs(files);
    }

    Map<Path, SourceText> files() { return files; }

    static Path normalize(Path path) { return path.toAbsolutePath().normalize(); }

    /** Collects inputs reported synchronously by one compilation on its worker. */
    static final class Collector implements CompilerListener {
        private final Map<Path, String> texts = new LinkedHashMap<>();
        private Path changedPath;

        @Override public void onMessage(CompilerMessage message) { }

        @Override public void onSourceRead(Path path, String text) {
            String previous = texts.putIfAbsent(path, text);
            if (previous != null && !previous.equals(text)) changedPath = path;
        }

        SourceInputs snapshot(Compiler compiler) {
            if (changedPath != null) throw new IllegalArgumentException("Conflicting source inputs: " + changedPath);
            return of(compiler, texts);
        }
    }
}
