/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.e2e;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.*;

public class OutputFormatsTest extends AbstractCompilerTest {
    @Test
    public void prlPreservesRelocationThroughForwardEquatesAndNestedMacroExpressions() throws Exception {
        Path source = folder.newFile("macro.asm").toPath();
        Path output = source.resolveSibling("macro.rsx");
        Files.writeString(source, String.join("\n", "org 0100h",
                "emit macro address", "dw address + 1", "db (address - (anchor - anchor)) >> 8", "endm",
                "emit alias", "call 5", "anchor: nop", "alias equ anchor"));

        compiler.compile(source, Optional.of(output));

        byte[] file = Files.readAllBytes(output);
        assertEquals(7, file[1]);
        assertArrayEquals(new byte[]{7, 1, 1, (byte) 0xcd, 5, 0, 0, 0x60},
                Arrays.copyOfRange(file, 256, file.length));
    }

    @Test
    public void prlRelocatesReferencesWithoutChangingConstantsAndLabelDifferences() throws Exception {
        Path source = folder.newFile("example.asm").toPath();
        Files.writeString(source, String.join("\n", "org 0100h", "start: call 5",
                "dw target + 1", "db target >> 8", "dw target - start",
                "dw alias", "dw 010ch", "target: nop", "alias equ target - 1"));
        Path output = source.resolveSibling("example.rsx");

        compiler.compile(source, Optional.of(output));

        byte[] file = Files.readAllBytes(output);
        byte[] expectedHeader = new byte[256];
        expectedHeader[1] = 13;
        assertArrayEquals(expectedHeader, Arrays.copyOfRange(file, 0, 256));
        byte[] body = Arrays.copyOfRange(file, 256, 269);
        assertArrayEquals(new byte[]{(byte) 0xcd, 5, 0, 0x0d, 1, 1, 0x0c, 0, 0x0b, 1, 0x0c, 1, 0}, body);
        byte[] bitmap = Arrays.copyOfRange(file, 269, file.length);
        assertArrayEquals(new byte[]{0x0c, 0x40}, bitmap);
        for (int i = 0; i < body.length; i++) {
            if ((bitmap[i / 8] & (0x80 >>> (i % 8))) != 0) {
                body[i] += 0x23;
            }
        }
        assertArrayEquals(new byte[]{(byte) 0xcd, 5, 0, 0x0d, 0x24, 0x24, 0x0c, 0, 0x0b, 0x24, 0x0c, 1, 0}, body);
        assertEquals(Integer.valueOf(0x100), programLocation());
        assertEquals(Byte.valueOf((byte) 1), compiledBytes().get(0x104));
        assertTrue(mappingsAt(0x10c).stream().anyMatch(entry -> "target".equals(entry.text)));
    }

    @Test
    public void prlRejectsRelocationInsideAnOpcodeBeforeWritingAnything() throws Exception {
        Path source = folder.newFile("bad.asm").toPath();
        Files.writeString(source, "org 0100h\nentry: rst entry >> 8\n");
        Path output = folder.getRoot().toPath().resolve("bad.prl");
        List<String> errors = new ArrayList<>();
        compiler.addCompilerListener(message -> {
            if (message.getType() == CompilerMessage.Type.ERROR) {
                errors.add(message.getFormattedMessage());
            }
        });

        assertThrows(CompileException.class, () -> compiler.compile(source, Optional.of(output)));

        assertEquals(1, errors.size());
        assertTrue(errors.toString(), errors.get(0).contains("page-invariant RST operand"));
        assertFalse(Files.exists(output));
        assertNull(programLocation());
        assertTrue(mappings().isEmpty());
    }
}
