/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.Assert.*;

public class OutputFormatsTest extends AbstractCommonTest {
    public OutputFormatsTest(Dialect dialect) {
        super(dialect);
    }

    @Test
    public void prlPreservesRelocationThroughForwardEquatesAndNestedMacroExpressions() throws Exception {
        Path source = folder.newFile("macro.asm").toPath();
        Path output = source.resolveSibling("macro.rsx");
        Files.writeString(source, String.join("\n", "org 0100h",
                "emit macro address", "dw address + 1", "db (address - (anchor - anchor)) >> 8", "endm",
                "emit alias", "call 5", "anchor: nop", "alias equ anchor"));

        compile(source, output);

        byte[] file = Files.readAllBytes(output);
        assertEquals(7, file[1]);
        assertArrayEquals(new byte[]{7, 1, 1, (byte) 0xcd, 5, 0, 0, 0x60},
                Arrays.copyOfRange(file, 256, file.length));
    }
}
