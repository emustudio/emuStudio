/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.e2e;

import net.emustudio.emulib.application.annotations.MemoryAnnotations.Entry;
import net.emustudio.emulib.plugin.compiler.Compiler.IncludeReference;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;

public class Assembler8080Test extends AbstractCompilerTest {

    @Test
    public void editorAndCompilerResolveTheSameNestedIncludes() throws Exception {
        Path root = folder.newFile("main.asm").toPath();
        Path first = Files.createDirectory(root.resolveSibling("one")).resolve("part.inc");
        Path second = Files.createDirectory(first.resolveSibling("two")).resolve("part.inc");
        Path absolute = root.resolveSibling(File.separatorChar == '/' ? "literal\\backslash.inc" : "absolute.inc");
        String rootText = "; 🚀\r\ninclude 'one/part.inc'\r\n";
        String firstText = "include \"two\\part.inc\"\r\n";
        String secondText = "include '" + absolute + "'\r\n";
        String absoluteText = "nop\r\n";

        assertInclude(root, rootText + "db 'plain string'\r\ninclude 42\r\n", "one/part.inc", first);
        assertInclude(first, firstText, "two\\part.inc", second);
        assertInclude(second, secondText, absolute.toString(), absolute);

        Files.writeString(root, rootText);
        Files.writeString(first, firstText);
        Files.writeString(second, secondText);
        Files.writeString(absolute, absoluteText);
        Map<Path, String> reads = new LinkedHashMap<>();
        List<String> errors = new ArrayList<>();
        compiler.addCompilerListener(new CompilerListener() {
            @Override
            public void onSourceRead(Path path, String text) {
                reads.put(path, text);
            }

            @Override
            public void onMessage(CompilerMessage message) {
                if (message.getType() == CompilerMessage.Type.ERROR) errors.add(message.getFormattedMessage());
            }
        });
        compiler.compile(root, Optional.empty());

        assertEquals(List.of(), errors);
        assertEquals(List.of(root, first, second, absolute), List.copyOf(reads.keySet()));
        assertEquals(Map.of(root, rootText, first, firstText, second, secondText, absolute, absoluteText), reads);
        assertEquals(absolute.toString(), annotations.at(0).get(0).source.fileName);
    }

    private void assertInclude(Path source, String text, String filename, Path target) {
        List<IncludeReference> references = compiler.findIncludes(source, text);
        assertEquals(1, references.size());
        IncludeReference reference = references.get(0);
        assertEquals(filename, text.substring(reference.startOffset, reference.endOffset));
        assertEquals(target, reference.target);
    }

    @Test
    public void testVersionIsKnown() {
        assertNotEquals("(unknown)", compiler.getPluginDescriptor().version());
    }

    @Test
    public void testCopyrightIsKnown() {
        assertNotEquals("(unknown)", compiler.getPluginDescriptor().copyright());
    }

    @Test
    public void testCompilationAddsSourceCodeAnnotations() {
        compile("nop\nmov a,b");

        assertEquals(1, annotations.at(0).get(0).source.line);
        assertEquals(2, annotations.at(1).get(0).source.line);
    }

    @Test
    public void compilationPublishesResolvedLabelsAlongsideMappings() {
        compile("constant equ 1\nstart:\nnop\nnext: mov a,b");

        assertEquals("start", annotations.at(0).stream().filter(entry -> entry.kind.equals("label"))
                .findFirst().orElseThrow().text);
        assertEquals("next", annotations.at(1).stream().filter(entry -> entry.kind.equals("label"))
                .findFirst().orElseThrow().text);
        assertEquals(2, annotations.all().stream().filter(entry -> entry.kind.equals("label")).count());
        assertEquals(2, annotations.all().stream().filter(entry -> entry.kind.equals("source")).count());
    }

    @Test
    public void compilesWithoutAnnotationService() {
        annotations = null;

        compile("first: nop\nmov a,b");

        assertProgram(0x00, 0x78);
    }

    @Test
    public void recompilationReplacesCompilerMappingsAndKeepsUserAnnotations() {
        annotations.put(new Entry(-1, 1, 1, 2, "label", "user", null));
        compile("nop\nmov a,b");

        compile("nop");

        assertEquals(1, annotations.at(0).size());
        assertEquals("user", annotations.at(1).get(0).text);
        assertEquals(1, annotations.at(1).size());
    }

    @Test
    public void failedCompilationKeepsPreviousMappings() {
        compile("first: nop\nmov a,b");

        assertThrows(RuntimeException.class, () -> compile("rst 10"));

        assertEquals(2, annotations.at(1).get(0).source.line);
        assertEquals("first", annotations.at(0).stream().filter(entry -> entry.kind.equals("label"))
                .findFirst().orElseThrow().text);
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
