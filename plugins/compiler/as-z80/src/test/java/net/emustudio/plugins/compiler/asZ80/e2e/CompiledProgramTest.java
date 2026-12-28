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
package net.emustudio.plugins.compiler.asZ80.e2e;

import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class CompiledProgramTest extends AbstractCompilerTest {
    private final List<Added> added = new ArrayList<>();

    private static final class Added {
        final int start;
        final int end;
        final Annotations.Kind kind;
        final String text;
        final SourceCodePosition source;

        Added(Object[] arguments) {
            this.start = (Integer) arguments[0];
            this.end = (Integer) arguments[1];
            this.kind = (Annotations.Kind) arguments[2];
            this.text = (String) arguments[3];
            this.source = (SourceCodePosition) arguments[4];
        }

        @Override
        public String toString() {
            return kind + "[" + start + "," + end + ") '" + text + "' " + source;
        }
    }

    @Before
    public void recordAnnotations() {
        annotations = createNiceMock(Annotations.class);
        expect(annotations.add(anyInt(), anyInt(), anyObject(), anyString(), anyObject())).andAnswer(() -> {
            added.add(new Added(getCurrentArguments()));
            return null;
        }).anyTimes();
        replay(annotations);
    }

    private List<Added> annotations(Annotations.Kind kind) {
        return added.stream().filter(a -> a.kind == kind).collect(Collectors.toList());
    }

    private static void assertAnnotation(Added annotation, int start, int end, String text, Path file, int line) {
        assertEquals(annotation.toString(), start, annotation.start);
        assertEquals(annotation.toString(), end, annotation.end);
        assertEquals(annotation.toString(), text, annotation.text);
        assertEquals(annotation.toString(), file, annotation.source.getFile());
        assertEquals(annotation.toString(), line, annotation.source.getLine());
    }

    @Test
    public void testProgramHasByteCodeAndEntryPoint() throws Exception {
        compile("org 100h\nld a,b\nhalt\norg 200h\ndb 1,2\n");

        CompiledProgram<ByteCode> program = context.getCompiledProgram().orElseThrow();
        assertEquals(output, program.getOutputFile());
        assertEquals(0x100, program.getEntryPoint().orElseThrow());
        List<ByteCode.Block> blocks = program.getPayload().getBlocks();
        assertEquals(2, blocks.size());
        assertEquals(0x100, blocks.get(0).getAddress());
        assertArrayEquals(new byte[]{0x78, 0x76}, blocks.get(0).getData());
        assertEquals(0x200, blocks.get(1).getAddress());
        assertArrayEquals(new byte[]{1, 2}, blocks.get(1).getData());
        assertEquals(List.of(":0201000078760F", ":020200000102F9", ":00000001FF"), Files.readAllLines(output));
    }

    @Test
    public void testEmptyProgramHasNoEntryPoint() throws Exception {
        compile("; nothing\n");

        CompiledProgram<ByteCode> program = context.getCompiledProgram().orElseThrow();
        assertTrue(program.getEntryPoint().isEmpty());
        assertTrue(program.getPayload().getBlocks().isEmpty());
    }

    @Test
    public void testFailedCompilationHasNoProgram() {
        assertThrows(Exception.class, () -> compile("jp nowhere\n"));

        assertTrue(context.getCompiledProgram().isEmpty());
        assertTrue(added.isEmpty());
    }

    @Test
    public void testLabelsSourceLinesAndCommentsAreAnnotated() throws Exception {
        compile("; full-line comments are not annotated\n" +
                "org 10h\n" +
                "start: ld a, 1 ; load one\n" +
                "loop:  ; wait\n" +
                "  jp loop\n" +
                "text: db 'ab' /* text */\n");

        List<Added> labels = annotations(Annotations.Kind.LABEL);
        assertEquals(labels.toString(), 3, labels.size());
        assertAnnotation(labels.get(0), 0x10, 0x11, "start", source, 3);
        assertAnnotation(labels.get(1), 0x12, 0x13, "loop", source, 4);
        assertAnnotation(labels.get(2), 0x15, 0x16, "text", source, 6);

        List<Added> lines = annotations(Annotations.Kind.SOURCE);
        assertEquals(lines.toString(), 3, lines.size());
        assertAnnotation(lines.get(0), 0x10, 0x12, "start: ld a, 1 ; load one", source, 3);
        assertEquals(7, lines.get(0).source.getColumn());
        assertAnnotation(lines.get(1), 0x12, 0x15, "jp loop", source, 5);
        assertAnnotation(lines.get(2), 0x15, 0x17, "text: db 'ab' /* text */", source, 6);

        List<Added> comments = annotations(Annotations.Kind.COMMENT);
        assertEquals(comments.toString(), 3, comments.size());
        assertAnnotation(comments.get(0), 0x12, 0x13, "wait", source, 4);
        assertAnnotation(comments.get(1), 0x10, 0x11, "load one", source, 3);
        assertAnnotation(comments.get(2), 0x15, 0x16, "text", source, 6);
    }

    @Test
    public void testMacroCodeIsAnnotatedWithTheMacroSource() throws Exception {
        compile("twice macro\n" +
                "  inc a ; increment\n" +
                "  inc a\n" +
                "endm\n" +
                "twice\n" +
                "twice\n");

        assertProgram(0x3C, 0x3C, 0x3C, 0x3C);
        List<Added> lines = annotations(Annotations.Kind.SOURCE);
        assertEquals(lines.toString(), 4, lines.size());
        assertAnnotation(lines.get(0), 0, 1, "inc a ; increment", source, 2);
        assertAnnotation(lines.get(1), 1, 2, "inc a", source, 3);
        assertAnnotation(lines.get(2), 2, 3, "inc a ; increment", source, 2);
        assertAnnotation(lines.get(3), 3, 4, "inc a", source, 3);
        assertEquals(2, annotations(Annotations.Kind.COMMENT).size());
    }

    @Test
    public void testIncludedCodeIsAnnotatedWithTheIncludedFile() throws Exception {
        Path dir = Files.createDirectories(folder.getRoot().toPath().resolve("lib"));
        Path included = dir.resolve("io.inc");
        Files.writeString(included, "; io\nputc: out (11h), a ; print\n  ret\n", StandardCharsets.UTF_8);

        compile("call putc\ninclude 'lib/io.inc'\n");

        assertProgram(0xCD, 3, 0, 0xD3, 0x11, 0xC9);
        assertAnnotation(annotations(Annotations.Kind.LABEL).get(0), 3, 4, "putc", included, 2);
        List<Added> lines = annotations(Annotations.Kind.SOURCE);
        assertEquals(lines.toString(), 3, lines.size());
        assertAnnotation(lines.get(0), 0, 3, "call putc", source, 1);
        assertAnnotation(lines.get(1), 3, 5, "putc: out (11h), a ; print", included, 2);
        assertAnnotation(lines.get(2), 5, 6, "ret", included, 3);
        assertAnnotation(annotations(Annotations.Kind.COMMENT).get(0), 3, 4, "print", included, 2);
    }

    @Test
    public void testIncludesAreRelativeToTheIncludingFile() throws Exception {
        Path dir = Files.createDirectories(folder.getRoot().toPath().resolve("lib"));
        Files.writeString(dir.resolve("a.inc"), "include 'b.inc'\nnop\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("b.inc"), "halt\n", StandardCharsets.UTF_8);

        compile("include 'lib\\a.inc'\n");

        assertProgram(0x76, 0);
    }

    @Test
    public void testErrorInIncludedFileHasItsPosition() throws Exception {
        Path included = folder.getRoot().toPath().resolve("wrong.inc");
        Files.writeString(included, "nop\n\n  ld a,\n", StandardCharsets.UTF_8);

        assertThrows(Exception.class, () -> compile("nop\ninclude 'wrong.inc'\n"));

        SourceCodePosition position = firstError().getPosition().orElseThrow();
        assertEquals(included, position.getFile());
        assertEquals(3, position.getLine());
    }

    @Test
    public void testSemanticErrorHasPosition() {
        assertThrows(Exception.class, () -> compile("nop\n  jp nowhere\n"));

        SourceCodePosition position = firstError().getPosition().orElseThrow();
        assertEquals(source, position.getFile());
        assertEquals(2, position.getLine());
        assertEquals(5, position.getColumn());
    }

    @Test
    public void testSyntaxErrorHasPosition() {
        assertThrows(Exception.class, () -> compile("nop\nld a,\n"));

        SourceCodePosition position = firstError().getPosition().orElseThrow();
        assertEquals(source, position.getFile());
        assertEquals(2, position.getLine());
        assertFalse(Files.exists(output));
    }

    @Test
    public void testTooBigNumberIsAnError() {
        assertThrows(Exception.class, () -> compile("nop\nld hl, 99999999999\n"));

        CompilerMessage error = firstError();
        assertEquals(2, error.getPosition().orElseThrow().getLine());
    }

    @Test
    public void testIncludeLoopIsAnError() throws Exception {
        Path included = folder.getRoot().toPath().resolve("loop.inc");
        Files.writeString(included, "include 'loop.inc'\n", StandardCharsets.UTF_8);

        assertThrows(Exception.class, () -> compile("include 'loop.inc'\n"));

        assertTrue(firstError().getText().contains("Infinite include loop"));
    }
}
