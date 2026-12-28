/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.annotations;

import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.AnnotationListener;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Annotations of one virtual computer. Plugins see it through {@link #forPlugin(long)}, which adds the owner; emuStudio uses
 * it directly and can remove any annotation.
 * <p>
 * {@link #contains(int, Annotations.Kind)} reads a bitmap for each kind, so it needs no lock and allocates nothing. Other
 * reads and all changes lock the store. Listeners are called after the change, without the lock.
 */
@ThreadSafe
public class AnnotationStore {
    private static final Logger LOGGER = LoggerFactory.getLogger(AnnotationStore.class);

    private final Object lock = new Object();
    // indexed by the ordinal of the kind; contains() is called before every instruction, and a map is slower
    private final AddressBitmap[] bitmaps = new AddressBitmap[Annotations.Kind.values().length];
    private final List<AnnotationListener> listeners = new CopyOnWriteArrayList<>();

    @GuardedBy("lock")
    private final NavigableMap<Integer, List<Annotation>> byStart = new TreeMap<>();
    // lengths of all annotations, to find the ones which reach an address
    @GuardedBy("lock")
    private final NavigableMap<Integer, Integer> lengths = new TreeMap<>();
    // colors which the user chose; plugins know nothing about them
    @GuardedBy("lock")
    private final Map<Annotation, Color> colors = new IdentityHashMap<>();

    public AnnotationStore() {
        for (int i = 0; i < bitmaps.length; i++) {
            bitmaps[i] = new AddressBitmap();
        }
    }

    /**
     * @param pluginId ID of the plugin
     * @return annotations as the plugin sees them; what it adds belongs to it
     */
    public Annotations forPlugin(long pluginId) {
        return new PluginAnnotations(this, pluginId);
    }

    /**
     * @param annotation annotation of a plugin or of the user
     * @return the annotation
     */
    public Annotation add(Annotation annotation) {
        return add(annotation, null);
    }

    /**
     * @param annotation annotation of a plugin or of the user
     * @param color      color which the user chose, or null
     * @return the annotation
     */
    public Annotation add(Annotation annotation, Color color) {
        synchronized (lock) {
            insert(annotation, color);
        }
        notify(List.of(), List.of(annotation));
        return annotation;
    }

    /**
     * Removes an annotation of anybody.
     *
     * @param annotation annotation; nothing happens if it is not in the store
     */
    public void remove(Annotation annotation) {
        List<Annotation> removed;
        synchronized (lock) {
            removed = delete(annotation.getStart(), annotation.getEnd(), a -> a == annotation);
        }
        notify(removed, List.of());
    }

    /**
     * Removes all annotations which match.
     *
     * @param filter which annotations to remove
     * @return removed annotations
     */
    public List<Annotation> removeIf(Predicate<Annotation> filter) {
        List<Annotation> removed;
        synchronized (lock) {
            removed = delete(0, Integer.MAX_VALUE, filter);
        }
        notify(removed, List.of());
        return removed;
    }

    /**
     * Replaces an annotation; the new one has the same color.
     *
     * @see #replace(Annotation, Annotation, Color)
     */
    public Annotation replace(Annotation old, Annotation replacement) {
        return replace(old, replacement, getColor(old).orElse(null));
    }

    /**
     * Replaces an annotation. Listeners see that the old one was removed and the new one added. An address which both
     * annotations contain keeps its kind all the time.
     *
     * @param old         annotation in the store
     * @param replacement new annotation
     * @param color       color which the user chose, or null
     * @return the new annotation
     * @throws IllegalArgumentException if the old annotation is not in the store
     */
    public Annotation replace(Annotation old, Annotation replacement, Color color) {
        Objects.requireNonNull(replacement);
        List<Annotation> removed;
        synchronized (lock) {
            if (overlapping(old.getStart(), old.getEnd()).stream().noneMatch(a -> a == old)) {
                throw new IllegalArgumentException("The annotation was already removed: " + old);
            }
            insert(replacement, color);
            removed = delete(old.getStart(), old.getEnd(), a -> a == old);
        }
        notify(removed, List.of(replacement));
        return replacement;
    }

    /**
     * Adds a breakpoint of the user at an address, or removes the breakpoints of the user which contain it. Breakpoints
     * of plugins stay.
     *
     * @param address address
     * @param present true to add, false to remove
     * @return true if something changed
     * @throws IllegalArgumentException if the address is negative
     */
    public boolean setUserBreakpoint(int address, boolean present) {
        Annotation added = null;
        List<Annotation> removed = List.of();
        synchronized (lock) {
            if (!present) {
                removed = delete(address, address + 1, a -> isUser(a, Annotations.Kind.BREAKPOINT));
            } else if (overlapping(address, address + 1).stream().noneMatch(a -> isUser(a, Annotations.Kind.BREAKPOINT))) {
                added = Annotation.ofUser(address, address + 1, Annotations.Kind.BREAKPOINT, "");
                insert(added, null);
            }
        }
        notify(removed, (added == null) ? List.of() : List.of(added));
        return added != null || !removed.isEmpty();
    }

    /**
     * @param address address
     * @return text of the comment which the user wrote at the address
     */
    public Optional<String> getUserComment(int address) {
        synchronized (lock) {
            return userComment(address).map(Annotation::getText);
        }
    }

    /**
     * @param address address
     * @return comments of the user which contain the address, the one with the fewest addresses first
     */
    public List<Annotation> getUserComments(int address) {
        if (!contains(address, Annotations.Kind.COMMENT)) {
            return List.of();
        }
        return get(address, address + 1).stream()
                .filter(a -> isUser(a, Annotations.Kind.COMMENT))
                .sorted(Comparator.comparingInt(AnnotationStore::length))
                .collect(Collectors.toUnmodifiableList());
    }

    /**
     * @return color which the user chose for the annotation
     */
    public Optional<Color> getColor(Annotation annotation) {
        synchronized (lock) {
            return Optional.ofNullable(colors.get(annotation));
        }
    }

    /**
     * Writes, changes or removes the comment of the user at an address. A changed comment keeps its last address and color.
     *
     * @param address address
     * @param text    text of the comment; a blank one removes the comment
     * @throws IllegalArgumentException if the address is negative
     */
    public void setUserComment(int address, String text) {
        Optional<Annotation> old;
        Annotation added = null;
        synchronized (lock) {
            old = userComment(address);
            if (!text.isBlank()) {
                int end = old.map(Annotation::getEnd).orElse(address + 1);
                added = Annotation.ofUser(address, end, Annotations.Kind.COMMENT, text);
                insert(added, old.map(colors::get).orElse(null));
            }
            old.ifPresent(a -> delete(address, address + 1, b -> b == a));
        }
        notify(old.map(List::of).orElse(List.of()), (added == null) ? List.of() : List.of(added));
    }

    /**
     * Tells whether an address has an annotation of a kind. It takes constant time, does not lock and does not allocate.
     *
     * @param address address
     * @param kind    kind
     * @return true if there is at least one such annotation; false for an invalid address
     */
    public boolean contains(int address, Annotations.Kind kind) {
        return kind != null && bitmaps[kind.ordinal()].get(address);
    }

    /**
     * @param start first address
     * @param end   address after the last one
     * @return annotations which contain any address of the range, ordered by their start
     */
    public List<Annotation> get(int start, int end) {
        synchronized (lock) {
            return List.copyOf(overlapping(start, end));
        }
    }

    /**
     * @param address address
     * @return position in the source code from which the address was compiled. If more of them contain the address, it is
     * the one with the fewest addresses.
     */
    public Optional<SourceCodePosition> findSource(int address) {
        return get(address, address + 1).stream()
                .filter(a -> a.getKind() == Annotations.Kind.SOURCE && a.getSource().isPresent())
                .min(Comparator.comparingInt(AnnotationStore::length))
                .flatMap(Annotation::getSource);
    }

    /**
     * @param kind kind
     * @return all annotations of the kind, ordered by their start
     */
    public List<Annotation> getAll(Annotations.Kind kind) {
        synchronized (lock) {
            return byStart.values().stream()
                    .flatMap(List::stream)
                    .filter(a -> a.getKind() == kind)
                    .collect(Collectors.toUnmodifiableList());
        }
    }

    public void addListener(AnnotationListener listener) {
        listeners.add(Objects.requireNonNull(listener));
    }

    public void removeListener(AnnotationListener listener) {
        listeners.remove(listener);
    }

    @GuardedBy("lock")
    private Optional<Annotation> userComment(int address) {
        if (address < 0) {
            return Optional.empty();
        }
        List<Annotation> sameStart = byStart.getOrDefault(address, List.of());
        return sameStart.stream().filter(a -> isUser(a, Annotations.Kind.COMMENT)).findFirst();
    }

    private static boolean isUser(Annotation annotation, Annotations.Kind kind) {
        return annotation.getKind() == kind && annotation.getPluginId().isEmpty();
    }

    @GuardedBy("lock")
    private void insert(Annotation annotation, Color color) {
        byStart.computeIfAbsent(annotation.getStart(), start -> new ArrayList<>(1)).add(annotation);
        lengths.merge(length(annotation), 1, Integer::sum);
        if (color != null) {
            colors.put(annotation, color);
        }
        bitmaps[annotation.getKind().ordinal()].set(annotation.getStart(), annotation.getEnd());
    }

    @GuardedBy("lock")
    private List<Annotation> delete(int start, int end, Predicate<Annotation> filter) {
        List<Annotation> removed = new ArrayList<>();
        for (Annotation annotation : overlapping(start, end)) {
            if (filter.test(annotation)) {
                List<Annotation> sameStart = byStart.get(annotation.getStart());
                sameStart.removeIf(a -> a == annotation);
                if (sameStart.isEmpty()) {
                    byStart.remove(annotation.getStart());
                }
                lengths.computeIfPresent(length(annotation), (length, count) -> (count == 1) ? null : count - 1);
                colors.remove(annotation);
                removed.add(annotation);
            }
        }
        removed.forEach(this::unsetBits);
        return removed;
    }

    @GuardedBy("lock")
    private void unsetBits(Annotation removed) {
        int start = removed.getStart();
        int end = removed.getEnd();
        BitSet covered = new BitSet();
        for (Annotation other : overlapping(start, end)) {
            if (other.getKind() == removed.getKind()) {
                covered.set(Math.max(other.getStart(), start) - start, Math.min(other.getEnd(), end) - start);
            }
        }
        bitmaps[removed.getKind().ordinal()].replace(start, end, covered);
    }

    @GuardedBy("lock")
    private List<Annotation> overlapping(int start, int end) {
        if (byStart.isEmpty() || end <= start) {
            return List.of();
        }
        long from = Math.max(0, (long) start - lengths.lastKey() + 1);
        List<Annotation> result = new ArrayList<>();
        for (List<Annotation> sameStart : byStart.subMap((int) from, true, end, false).values()) {
            for (Annotation annotation : sameStart) {
                if (annotation.getEnd() > start) {
                    result.add(annotation);
                }
            }
        }
        return result;
    }

    private static int length(Annotation annotation) {
        return annotation.getEnd() - annotation.getStart();
    }

    private void notify(List<Annotation> removed, List<Annotation> added) {
        for (AnnotationListener listener : listeners) {
            try {
                removed.forEach(listener::removed);
                added.forEach(listener::added);
            } catch (RuntimeException e) {
                LOGGER.error("Annotation listener failed", e);
            }
        }
    }
}
