/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.e2e;

import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.plugins.compiler.asm.Dialect;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

public class CompiledProgramTest extends AbstractCommonTest {
    public CompiledProgramTest(Dialect dialect) {
        super(dialect);
    }

    @Test
    public void commentsOfDirectivesAreAtTheBytesTheyEmit() {
        compile("dup 2, i\ndb i ; index\nedup\nalign 4 ; pad\ndisp 8000h\nmoved: nop ; moved\nent");

        assertEquals(List.of("0-1 index", "2-3 pad", "4-5 moved"), annotations(Annotations.Kind.COMMENT).stream()
                .map(annotation -> annotation.start + "-" + annotation.end + " " + annotation.text)
                .collect(Collectors.toList()));
    }

    @Test
    public void testEmptyProgramHasNoEntryPoint() throws Exception {
        compile("; nothing\n");

        CompiledProgram<ByteCode> program = context.getCompiledProgram().orElseThrow();
        assertTrue(program.getEntryPoint().isEmpty());
        assertTrue(program.getPayload().getBlocks().isEmpty());
    }

    @Test
    public void testIncludeLoopIsAnError() throws Exception {
        Path included = folder.getRoot().toPath().resolve("loop.inc");
        Files.writeString(included, "include 'loop.inc'\n", StandardCharsets.UTF_8);

        assertThrows(Exception.class, () -> compile("include 'loop.inc'\n"));

        assertTrue(firstError().getText().contains("Infinite include loop"));
    }
}
