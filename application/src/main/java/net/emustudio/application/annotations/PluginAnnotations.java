/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.annotations;

import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.AnnotationListener;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.jcip.annotations.ThreadSafe;

import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.OptionalLong;

/**
 * Annotations as one plugin sees them. What the plugin adds belongs to it, and it can remove only that.
 */
@ThreadSafe
final class PluginAnnotations implements Annotations {
    private final AnnotationStore store;
    private final long pluginId;

    PluginAnnotations(AnnotationStore store, long pluginId) {
        this.store = Objects.requireNonNull(store);
        this.pluginId = pluginId;
    }

    @Override
    public Annotation add(int start, int end, Kind kind, String text) {
        return add(start, end, kind, text, null);
    }

    @Override
    public Annotation add(int start, int end, Kind kind, String text, SourceCodePosition source) {
        return store.add(Annotation.ofPlugin(pluginId, start, end, kind, text, source));
    }

    @Override
    public void remove(Annotation annotation) {
        if (!annotation.getPluginId().equals(OptionalLong.of(pluginId))) {
            throw new IllegalStateException("The annotation belongs to somebody else: " + annotation);
        }
        store.remove(annotation);
    }

    @Override
    public void removeAll() {
        store.removeIf(annotation -> annotation.getPluginId().equals(OptionalLong.of(pluginId)));
    }

    @Override
    public boolean contains(int address, Kind kind) {
        return store.contains(address, kind);
    }

    @Override
    public List<Annotation> get(int address) {
        return (address < 0) ? List.of() : store.get(address, address + 1);
    }

    @Override
    public List<Annotation> get(int start, int end) {
        return store.get(start, end);
    }

    @Override
    public OptionalInt getColor(Annotation annotation) {
        return OptionalInt.of(AnnotationColors.of(annotation, store).getRGB() & 0xFFFFFF);
    }

    @Override
    public void addListener(AnnotationListener listener) {
        store.addListener(listener);
    }

    @Override
    public void removeListener(AnnotationListener listener) {
        store.removeListener(listener);
    }
}
