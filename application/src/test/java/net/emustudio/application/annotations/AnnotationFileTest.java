/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.annotations;

import net.emustudio.emulib.application.annotations.Annotation;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static net.emustudio.emulib.application.annotations.Annotations.Kind.COMMENT;
import static org.junit.Assert.*;

public class AnnotationFileTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testOnlyUserCommentsAreSavedAndReadBack() throws Exception {
        AnnotationStore saved = new AnnotationStore();
        saved.setUserComment(0x10, "smyčka = A: B");
        saved.setUserComment(0x20, "end");
        saved.forPlugin(1).add(0x30, 0x31, COMMENT, "of a plugin");
        Path file = folder.getRoot().toPath().resolve("a.properties");
        AnnotationFile.save(file, saved);

        AnnotationStore opened = new AnnotationStore();
        opened.setUserComment(0x10, "old");
        opened.setUserComment(0x40, "other");

        assertEquals(0, AnnotationFile.load(file, opened, 0x100));
        assertEquals(Optional.of("smyčka = A: B"), opened.getUserComment(0x10));
        assertEquals(Optional.of("end"), opened.getUserComment(0x20));
        assertEquals(Optional.of("other"), opened.getUserComment(0x40));
        assertEquals(3, opened.getAll(COMMENT).size());
    }

    @Test
    public void testOverlappingRangesAndColorsAreReadBack() throws Exception {
        AnnotationStore saved = new AnnotationStore();
        saved.add(Annotation.ofUser(0x10, 0x20, COMMENT, "routine"), new Color(0x0A64FF));
        saved.add(Annotation.ofUser(0x10, 0x11, COMMENT, "entry"));
        Path file = folder.getRoot().toPath().resolve("a.properties");
        AnnotationFile.save(file, saved);

        AnnotationStore opened = new AnnotationStore();
        assertEquals(0, AnnotationFile.load(file, opened, 0x100));

        List<Annotation> comments = opened.getUserComments(0x10);
        assertEquals(List.of("entry", "routine"),
                comments.stream().map(Annotation::getText).collect(Collectors.toList()));
        assertEquals(Optional.empty(), opened.getColor(comments.get(0)));
        assertEquals(Optional.of(new Color(0x0A64FF)), opened.getColor(comments.get(1)));
        assertEquals(1, opened.getUserComments(0x1F).size());
    }

    @Test
    public void testInvalidCommentsAreSkipped() throws Exception {
        AnnotationStore opened = new AnnotationStore();

        assertEquals(4, AnnotationFile.load(write(List.of(
                "annotation.0.address=1", "annotation.0.end=2", "annotation.0.label=good",
                "annotation.1.address=255", "annotation.1.end=257", "annotation.1.label=behind the memory",
                "annotation.2.address=x", "annotation.2.end=2", "annotation.2.label=not a number",
                "annotation.3.address=3", "annotation.3.label=without end",
                "annotation.4.address=4", "annotation.4.end=5", "annotation.4.color=reddish"
        )), opened, 256));

        assertEquals(1, opened.getAll(COMMENT).size());
        assertEquals(Optional.of("good"), opened.getUserComment(1));
    }

    @Test
    public void testFileWithoutAnnotationsIsRejected() throws Exception {
        Path file = write(List.of("color=red"));

        assertThrows(IOException.class, () -> AnnotationFile.load(file, new AnnotationStore(), 256));
    }

    private Path write(List<String> lines) throws IOException {
        return Files.write(folder.newFile().toPath(), lines);
    }
}
