/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.annotations;

import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.AnnotationListener;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import org.junit.Test;

import java.awt.Color;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import static net.emustudio.emulib.application.annotations.Annotations.Kind.*;
import static org.junit.Assert.*;

public class AnnotationStoreTest {
    private static final long USER = -1;
    private static final int CALLS = 5_000_000;
    private static int sink;

    private final AnnotationStore store = new AnnotationStore();

    @Test
    public void testPluginRemovesOnlyItsOwnAnnotations() {
        Annotations compiler = store.forPlugin(1);
        Annotations cpu = store.forPlugin(2);
        Annotation label = compiler.add(0, 1, LABEL, "start");
        Annotation breakpoint = cpu.add(0, 1, BREAKPOINT, "");
        store.setUserBreakpoint(0, true);

        assertThrows(IllegalStateException.class, () -> cpu.remove(label));
        compiler.removeAll();

        assertEquals(2, store.get(0, 1).size());
        assertTrue(store.get(0, 1).contains(breakpoint));
        cpu.remove(breakpoint);
        assertEquals(List.of(USER), owners(store.get(0, 1)));
        assertTrue(compiler.contains(0, BREAKPOINT));
    }

    @Test
    public void testSourceWithFewestAddressesIsFound() {
        SourceCodePosition macro = new SourceCodePosition(Path.of("a.asm"), 1, 1);
        SourceCodePosition line = new SourceCodePosition(Path.of("a.asm"), 5, 1);
        Annotations compiler = store.forPlugin(1);
        compiler.add(0, 10, SOURCE, "", macro);
        compiler.add(4, 6, SOURCE, "", line);
        compiler.add(5, 6, SOURCE, "without position");

        assertEquals(Optional.of(macro), store.findSource(3));
        assertEquals(Optional.of(line), store.findSource(5));
        assertEquals(Optional.empty(), store.findSource(10));
    }

    @Test
    public void testOverlappingRangesKeepTheirAddresses() {
        Annotations plugin = store.forPlugin(1);
        Annotation first = plugin.add(0, 10, BREAKPOINT, "first");
        Annotation second = plugin.add(5, 15, BREAKPOINT, "second");
        Annotation wide = plugin.add(0, 1000, COMMENT, "wide");

        assertEquals(List.of(first, wide, second), plugin.get(7));
        assertEquals(List.of(wide), plugin.get(500));

        plugin.remove(first);
        assertFalse(plugin.contains(3, BREAKPOINT));
        assertTrue(plugin.contains(7, BREAKPOINT));
        assertTrue(plugin.contains(14, BREAKPOINT));
        assertFalse(plugin.contains(15, BREAKPOINT));
        assertTrue(plugin.contains(999, COMMENT));

        plugin.remove(wide);
        assertEquals(List.of(second), plugin.get(0, 1000));
        assertFalse(plugin.contains(3, COMMENT));
    }

    @Test
    public void testInvalidAddressesAreNotAnnotated() {
        store.forPlugin(1).add(0, 1, BREAKPOINT, "");

        assertFalse(store.contains(-1, BREAKPOINT));
        assertFalse(store.contains(Integer.MIN_VALUE, BREAKPOINT));
        assertFalse(store.contains(Integer.MAX_VALUE, BREAKPOINT));
        assertFalse(store.contains(0, null));
        assertTrue(store.forPlugin(1).get(-1).isEmpty());
    }

    @Test
    public void testUserChangesOnlyHisBreakpoints() {
        store.forPlugin(1).add(4, 6, BREAKPOINT, "");

        assertTrue(store.setUserBreakpoint(5, true));
        assertFalse(store.setUserBreakpoint(5, true));
        assertEquals(2, store.getAll(BREAKPOINT).size());
        assertTrue(store.setUserBreakpoint(5, false));
        assertFalse(store.setUserBreakpoint(4, false));

        assertEquals(List.of(1L), owners(store.getAll(BREAKPOINT)));
        assertTrue(store.contains(5, BREAKPOINT));
    }

    @Test
    public void testUserEditsOnlyHisComment() {
        store.forPlugin(1).add(4, 5, COMMENT, "from compiler");

        store.setUserComment(4, "first");
        store.setUserComment(4, "second");
        assertEquals(Optional.of("second"), store.getUserComment(4));
        assertEquals(List.of(1L, USER), owners(store.get(4, 5)));

        store.setUserComment(4, " ");
        assertEquals(Optional.empty(), store.getUserComment(4));
        assertEquals(List.of(1L), owners(store.get(4, 5)));
        assertTrue(store.contains(4, COMMENT));
    }

    @Test
    public void testChangedTextKeepsRangeAndColor() {
        Annotation range = store.add(Annotation.ofUser(4, 10, COMMENT, "first"), Color.RED);

        store.setUserComment(4, "second");

        Annotation changed = store.getUserComments(9).get(0);
        assertEquals("second", changed.getText());
        assertEquals(Optional.of(Color.RED), store.getColor(changed));
        assertEquals(Optional.empty(), store.getColor(range));
    }

    @Test
    public void testShortestCommentOfUserIsFirst() {
        Annotation wide = store.add(Annotation.ofUser(0, 100, COMMENT, "wide"));
        Annotation narrow = store.add(Annotation.ofUser(5, 10, COMMENT, "narrow"));
        store.forPlugin(1).add(5, 6, COMMENT, "of a plugin");

        assertEquals(List.of(narrow, wide), store.getUserComments(5));
        assertEquals(List.of(wide), store.getUserComments(10));
    }

    @Test
    public void testReplacedBreakpointIsNeverMissedByAnotherThread() throws Exception {
        Annotation breakpoint = store.add(Annotation.ofUser(5, 6, BREAKPOINT, "0"));
        List<String> events = new CopyOnWriteArrayList<>();
        store.addListener(new AnnotationListener() {
            @Override
            public void added(Annotation annotation) {
                events.add("added " + annotation.getText());
            }

            @Override
            public void removed(Annotation annotation) {
                events.add("removed " + annotation.getText());
            }
        });
        AtomicBoolean writing = new AtomicBoolean(true);
        AtomicBoolean missed = new AtomicBoolean();
        Thread cpu = new Thread(() -> {
            while (writing.get()) {
                if (!store.contains(5, BREAKPOINT)) {
                    missed.set(true);
                }
            }
        });
        cpu.start();
        for (int i = 1; i <= 20_000; i++) {
            breakpoint = store.replace(breakpoint, Annotation.ofUser(5, 6, BREAKPOINT, String.valueOf(i)));
            store.add(Annotation.ofUser(6, 7, BREAKPOINT, ""));
            store.removeIf(a -> a.getStart() == 6);
        }
        writing.set(false);
        cpu.join();

        assertFalse(missed.get());
        assertEquals(List.of("removed 0", "added 1"), events.subList(0, 2));
        assertEquals(List.of(breakpoint), store.getAll(BREAKPOINT));
    }

    @Test
    public void testContainsAllocatesNothingAndDoesNotSlowDown() {
        AnnotationStore few = new AnnotationStore();
        for (int page = 0; page < 16; page++) {
            few.forPlugin(1).add(page * 4096, page * 4096 + 1, BREAKPOINT, "");
        }
        AnnotationStore many = new AnnotationStore();
        Annotations compiler = many.forPlugin(1);
        for (int i = 0; i < 8_000; i++) {
            int address = (i * 8) % 0x10000;
            compiler.add(address, address + 3, SOURCE, "ld a, b");
            compiler.add(address, address + 1, LABEL, "l" + i);
            compiler.add(address + 1, address + 2, BREAKPOINT, "");
        }

        long fewNanos = fastest(few);
        long manyNanos = fastest(many);
        long allocated = allocatedBy(many);

        assertTrue("allocated " + allocated + " bytes", allocated < 1024);
        assertTrue("24,000 annotations: " + manyNanos + " ns, 16 annotations: " + fewNanos + " ns",
                manyNanos < 2 * fewNanos + 1_000_000);
    }

    private static long fastest(AnnotationStore store) {
        long best = Long.MAX_VALUE;
        for (int run = 0; run < 7; run++) {
            long start = System.nanoTime();
            sink += containsMany(store);
            best = Math.min(best, System.nanoTime() - start);
        }
        return best;
    }

    private static long allocatedBy(AnnotationStore store) {
        com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long threadId = Thread.currentThread().getId();
        sink += containsMany(store);
        long before = threads.getThreadAllocatedBytes(threadId);
        sink += containsMany(store);
        return threads.getThreadAllocatedBytes(threadId) - before;
    }

    private static int containsMany(AnnotationStore store) {
        int found = 0;
        for (int i = 0; i < CALLS; i++) {
            if (store.contains(i & 0xFFFF, BREAKPOINT)) {
                found++;
            }
        }
        return found;
    }

    private static List<Long> owners(List<Annotation> annotations) {
        return annotations.stream()
                .map(a -> a.getPluginId().isPresent() ? a.getPluginId().getAsLong() : USER)
                .collect(Collectors.toList());
    }
}
