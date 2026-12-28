/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.cpu.brainduck;

import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.AnnotationListener;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Annotations which notify listeners, so that tests can set breakpoints.
 */
final class FakeAnnotations implements Annotations {
    private final List<Annotation> annotations = new CopyOnWriteArrayList<>();
    private final List<AnnotationListener> listeners = new CopyOnWriteArrayList<>();

    Annotation setBreakpoint(int address) {
        return add(address, address + 1, Kind.BREAKPOINT, "");
    }

    @Override
    public Annotation add(int start, int end, Kind kind, String text) {
        return add(start, end, kind, text, null);
    }

    @Override
    public Annotation add(int start, int end, Kind kind, String text, SourceCodePosition source) {
        Annotation annotation = Annotation.ofPlugin(0, start, end, kind, text, source);
        annotations.add(annotation);
        listeners.forEach(listener -> listener.added(annotation));
        return annotation;
    }

    @Override
    public void remove(Annotation annotation) {
        if (annotations.remove(annotation)) {
            listeners.forEach(listener -> listener.removed(annotation));
        }
    }

    @Override
    public void removeAll() {
        annotations.forEach(this::remove);
    }

    @Override
    public boolean contains(int address, Kind kind) {
        for (Annotation annotation : annotations) {
            if (annotation.getKind() == kind && annotation.getStart() <= address && address < annotation.getEnd()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public List<Annotation> get(int address) {
        return get(address, address + 1);
    }

    @Override
    public List<Annotation> get(int start, int end) {
        List<Annotation> result = new ArrayList<>();
        for (Annotation annotation : annotations) {
            if (annotation.getStart() < end && start < annotation.getEnd()) {
                result.add(annotation);
            }
        }
        return result;
    }

    @Override
    public void addListener(AnnotationListener listener) {
        listeners.add(listener);
    }

    @Override
    public void removeListener(AnnotationListener listener) {
        listeners.remove(listener);
    }
}
