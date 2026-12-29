/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.Annotations.Kind;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.*;

public class DebuggerStateTest {
    private static final int SIZE = 0x100;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private Path file;

    @Before
    public void setUp() {
        file = folder.getRoot().toPath().resolve("debugger").resolve("Altair.toml");
    }

    @Test
    public void testChangesOfUserAreRestored() {
        String text = "Slučka \"main\"\n# second line \\ end";
        AnnotationStore annotations = new AnnotationStore();
        try (DebuggerState state = DebuggerState.open(file, annotations, SIZE, true)) {
            state.setWatches(List.of("hex(pc)", "a + \"x\""));
            annotations.setUserBreakpoint(0xFF, true);
            annotations.add(Annotation.ofUser(16, 32, Kind.COMMENT, text), new Color(0x0A64FF));
            annotations.setUserComment(5, "no color");
        }

        AnnotationStore restored = new AnnotationStore();
        try (DebuggerState state = DebuggerState.open(file, restored, SIZE, true)) {
            assertEquals(List.of("hex(pc)", "a + \"x\""), state.getWatches());
        }

        assertTrue(restored.contains(0xFF, Kind.BREAKPOINT));
        Annotation comment = restored.getUserComments(31).get(0);
        assertEquals(16, comment.getStart());
        assertEquals(32, comment.getEnd());
        assertEquals(text, comment.getText());
        assertEquals(Optional.of(new Color(0x0A64FF)), restored.getColor(comment));
        assertEquals(Optional.empty(), restored.getColor(restored.getUserComments(5).get(0)));
    }

    @Test
    public void testAnnotationsOfPluginsAreNotSaved() {
        AnnotationStore annotations = new AnnotationStore();
        try (DebuggerState ignored = DebuggerState.open(file, annotations, SIZE, true)) {
            annotations.add(Annotation.ofPlugin(1, 0, 1, Kind.COMMENT, "plugin", null));
            annotations.add(Annotation.ofPlugin(1, 0, 1, Kind.BREAKPOINT, "", null));
        }
        assertFalse(Files.exists(file));
    }

    @Test
    public void testChangeIsSavedWithoutClosing() throws Exception {
        AnnotationStore annotations = new AnnotationStore();
        try (DebuggerState ignored = DebuggerState.open(file, annotations, SIZE, true)) {
            annotations.setUserBreakpoint(3, true);
            for (int i = 0; i < 100 && !Files.exists(file); i++) {
                Thread.sleep(100);
            }
            assertTrue(Files.exists(file));
        }
    }

    @Test
    public void testFileIsDeletedWithLastItem() {
        AnnotationStore annotations = new AnnotationStore();
        try (DebuggerState ignored = DebuggerState.open(file, annotations, SIZE, true)) {
            annotations.setUserBreakpoint(3, true);
        }
        assertTrue(Files.exists(file));

        try (DebuggerState ignored = DebuggerState.open(file, annotations, SIZE, true)) {
            annotations.setUserBreakpoint(3, false);
        }
        assertFalse(Files.exists(file));
    }

    @Test
    public void testInvalidItemsAreSkipped() throws IOException {
        write("watches = [\"a\", 5]\n"
                + "breakpoints = [-1, \"x\", 1, 256]\n"
                + "[[annotations]]\naddress = 250\nend = 257\ntext = \"behind\"\n"
                + "[[annotations]]\ntext = \"no address\"\n"
                + "[[annotations]]\naddress = 2\ntext = \"ok\"\n");
        AnnotationStore annotations = new AnnotationStore();

        try (DebuggerState state = DebuggerState.open(file, annotations, SIZE, true)) {
            assertEquals(List.of("a"), state.getWatches());
        }

        assertEquals(1, annotations.getAll(Kind.BREAKPOINT).size());
        assertTrue(annotations.contains(1, Kind.BREAKPOINT));
        assertEquals(1, annotations.getAll(Kind.COMMENT).size());
        assertEquals(Optional.of("ok"), annotations.getUserComment(2));
    }

    @Test
    public void testUnreadableFileIsBackedUp() throws IOException {
        write("watches = [");
        AnnotationStore annotations = new AnnotationStore();

        try (DebuggerState state = DebuggerState.open(file, annotations, SIZE, true)) {
            assertEquals(List.of(), state.getWatches());
            annotations.setUserBreakpoint(1, true);
        }

        assertEquals("watches = [", Files.readString(file.resolveSibling("Altair.toml.bak")));
        assertTrue(Files.readString(file).contains("breakpoints"));
    }

    private void write(String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    @Test
    public void testNothingIsReadOrSavedUntilItIsTurnedOn() throws Exception {
        AnnotationStore annotations = new AnnotationStore();
        try (DebuggerState state = DebuggerState.open(file, annotations, SIZE, true)) {
            state.setWatches(List.of("a"));
        }
        String saved = Files.readString(file);

        try (DebuggerState state = DebuggerState.open(file, annotations, SIZE, false)) {
            assertEquals(List.of(), state.getWatches());
            state.setWatches(List.of("b"));
        }
        assertEquals(saved, Files.readString(file));

        try (DebuggerState state = DebuggerState.open(file, annotations, SIZE, false)) {
            state.setWatches(List.of("b"));
            state.setSaving(true);
        }
        assertEquals("watches = [\"b\"]", Files.readString(file).trim());
    }

    @Test
    public void testWaitingChangesAreNotSavedAfterSavingIsTurnedOff() throws Exception {
        write("watches = [\"a\"]\n");
        AnnotationStore annotations = new AnnotationStore();
        try (DebuggerState state = DebuggerState.open(file, annotations, SIZE, true)) {
            state.setWatches(List.of("b"));
            state.setSaving(false);
            annotations.setUserBreakpoint(1, true);
        }
        assertEquals("watches = [\"a\"]\n", Files.readString(file));
    }
}
