/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class UserAnnotationsTest {
    private final MemoryAnnotations engine = new MemoryAnnotations();
    private final UserAnnotations annotations = new UserAnnotations(8, engine);

    @Test
    public void userAndCompilerOwnersChangeIndependently() {
        annotations.add(new UserAnnotations.Entry(1, "user", "CODE"));
        engine.put(new MemoryAnnotations.Entry(10, 1, 1, 2, "source", "old", null));
        engine.put(new MemoryAnnotations.Entry(99, 1, 0, 2, "custom:region", "external", null));

        engine.replaceOwner(10, List.of(new MemoryAnnotations.Entry(10, 2, 2, 3, "source", "new", null)));
        UserAnnotations.Entry user = annotations.get(1);
        annotations.remove(user);

        assertEquals("user", user.label);
        assertNull(annotations.get(1));
        assertTrue(annotations.entries().isEmpty());
        assertNull(engine.get(10, 1));
        assertEquals("new", engine.get(10, 2).text);
        assertEquals("external", engine.get(99, 1).text);
    }

    @Test
    public void updateReplacesOnlyTheAnnotationWithThatIdentity() {
        UserAnnotations.Entry first = annotations.add(new UserAnnotations.Entry(0, "first", "CODE"));
        UserAnnotations.Entry second = annotations.add(new UserAnnotations.Entry(0, "second", "DATA"));

        annotations.update(new UserAnnotations.Entry(first.id, 1, 2, "updated", "CODE"));

        assertEquals("updated", annotations.get(1).label);
        assertEquals(first.id, annotations.get(1).id);
        assertEquals("second", annotations.get(0).label);
        assertEquals(second.id, annotations.get(0).id);
        assertEquals(2, annotations.entries().size());
    }

    @Test
    public void rangeAnnotationCoversEveryCellInside() {
        UserAnnotations.Entry entry = annotations.add(new UserAnnotations.Entry(-1, 3, 5, "shared", "CODE"));

        assertTrue(engine.at(4).stream().anyMatch(annotation -> annotation.ownerId == UserAnnotations.OWNER
                && annotation.entryId == entry.id));
        assertEquals("CODE", engine.get(UserAnnotations.OWNER, entry.id).kind);
    }

    @Test
    public void invalidKindsAndRangesAreRejectedWithoutChanges() {
        List<UserAnnotations.Entry> invalid = List.of(
                new UserAnnotations.Entry(0, "", "FUNCTION"),
                new UserAnnotations.Entry(0, "", "UNKNOWN"),
                new UserAnnotations.Entry(8, "", "CODE"),
                new UserAnnotations.Entry(-1, 3, 9, "outside", "CODE"));

        for (UserAnnotations.Entry entry : invalid)
            assertThrows(IllegalArgumentException.class, () -> annotations.add(entry));

        assertTrue(annotations.entries().isEmpty());
    }
}
