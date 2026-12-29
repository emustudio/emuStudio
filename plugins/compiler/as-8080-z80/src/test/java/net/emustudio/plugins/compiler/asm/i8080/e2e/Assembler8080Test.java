/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080.e2e;

import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.e2e.AbstractCompilerTest;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class Assembler8080Test extends AbstractCompilerTest {
    public Assembler8080Test() {
        super(Dialect.I8080);
    }

    @Test
    public void nestedIncludesAreRelativeToTheIncludingFile() throws Exception {
        Path root = folder.newFile("main.asm").toPath();
        Path first = Files.createDirectory(root.resolveSibling("one")).resolve("part.inc");
        Path second = Files.createDirectory(first.resolveSibling("two")).resolve("part.inc");
        Path absolute = root.resolveSibling(File.separatorChar == '/' ? "literal\\backslash.inc" : "absolute.inc");
        String rootText = "; 🚀\r\ninclude 'one/part.inc'\r\n";
        String firstText = "include \"two\\part.inc\"\r\n";
        String secondText = "include '" + absolute + "'\r\n";
        String absoluteText = "nop\r\n";

        Files.writeString(root, rootText);
        Files.writeString(first, firstText);
        Files.writeString(second, secondText);
        Files.writeString(absolute, absoluteText);

        compile(root);

        assertEquals(absolute, sourceAt(0).getFile());
    }

    @Test
    public void testVersionIsKnown() {
        assertNotEquals("(unknown)", compiler.getDescriptor().getVersion());
    }

    @Test
    public void testCopyrightIsKnown() {
        assertNotEquals("(unknown)", compiler.getDescriptor().getCopyright());
    }

    @Test
    public void testCompilationAddsSourceCodeAnnotations() {
        compile("nop\nmov a,b");

        assertEquals(1, sourceAt(0).getLine());
        assertEquals(2, sourceAt(1).getLine());
    }

    @Test
    public void compilationPublishesResolvedLabelsAlongsideMappings() {
        compile("constant equ 1\nstart:\nnop\nnext: mov a,b");

        assertEquals("start", annotationsAt(0).stream().filter(entry -> entry.kind == Annotations.Kind.LABEL)
                .findFirst().orElseThrow().text);
        assertEquals("next", annotationsAt(1).stream().filter(entry -> entry.kind == Annotations.Kind.LABEL)
                .findFirst().orElseThrow().text);
        assertEquals(2, annotations().stream().filter(entry -> entry.kind == Annotations.Kind.LABEL).count());
        assertEquals(2, annotations().stream().filter(entry -> entry.kind == Annotations.Kind.SOURCE).count());
    }

    @Test
    public void successiveCompilationsPublishIndependentMappings() {
        compile("first: nop\nmov a,b");
        CompiledProgram<ByteCode> first = compiledProgram();

        compile("nop");

        assertEquals(1, annotationsAt(0).size());
        assertTrue(annotationsAt(1).isEmpty());
    }

    @Test
    public void failedCompilationClearsThePublishedBuild() {
        compile("first: nop\nmov a,b");
        CompiledProgram<ByteCode> first = compiledProgram();

        assertThrows(RuntimeException.class, () -> compile("rst 10"));

        assertTrue(context.getCompiledProgram().isEmpty());
    }

    @Test
    public void testForwardAbsoluteJump() {
        compile(
                "now: mov a,b\n" +
                        "cpi 'C'\n" +
                        "jz ler\n" +
                        "ler: mov m, a"
        );

        assertProgram(
                0x78, 0xFE, 0x43, 0xCA, 0x06, 0x00, 0x77
        );
    }

    @Test
    public void testBackwardAbsoluteJump() {
        compile(
                "now: mov a,b\n" +
                        "cpi 'C'\n" +
                        "jz now\n" +
                        "ler: mov m, a"
        );

        assertProgram(
                0x78, 0xFE, 0x43, 0xCA, 0x00, 0x00, 0x77
        );
    }

    @Test
    public void testCallBackward() {
        compile(
                "dcx sp\n" +
                        "now: mov a,b\n" +
                        "cpi 'C'\n" +
                        "call now\n" +
                        "ler: mov m, a"
        );

        assertProgram(
                0x3B, 0x78, 0xFE, 0x43, 0xCD, 0x01, 0x00, 0x77
        );
    }

    @Test
    public void testCallForward() {
        compile(
                "dcx sp\n" +
                        "now: mov a,b\n" +
                        "cpi 'C'\n" +
                        "call ler\n" +
                        "ler: mov m, a"
        );

        assertProgram(
                0x3B, 0x78, 0xFE, 0x43, 0xCD, 0x07, 0x00, 0x77
        );
    }

    @Test(expected = Exception.class)
    public void testRSTtooBigArgument() {
        compile("rst 10");
    }

    @Test
    public void testDCXwithLXI() {
        compile(
                "dcx sp\n"
                        + "lxi h, text\n"
                        + "text:\n"
                        + "db 'ahoj'"
        );

        assertProgram(
                0x3B, 0x21, 0x04, 0, 'a', 'h', 'o', 'j'
        );
    }

    @Test
    public void testINthenJMP() {
        compile(
                "jmp sample\n"
                        + "in 10h\n"
                        + "sample:\n"
                        + "mov a, b\n"
        );

        assertProgram(
                0xC3, 0x5, 0, 0xDB, 0x10, 0x78
        );
    }

    @Test
    public void testGetChar() {
        compile(
                "jmp sample\n"
                        + "getchar:\n"
                        + "in 10h\n"
                        + "ani 1\n"
                        + "jz getchar\n"
                        + "in 11h\n"
                        + "out 11h\n"
                        + "ret\n"
                        + "sample:\n"
                        + "mov a, b"
        );

        assertProgram(
                0xC3, 0x0F, 0, 0xDB, 0x10, 0xE6, 1, 0xCA, 0x03, 0, 0xDB, 0x11, 0xD3, 0x11, 0xC9, 0x78
        );
    }
}
