/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.e2e.AbstractCompilerTest;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.Assert.*;

public class SplitOriginsTest extends AbstractCompilerTest {
    public SplitOriginsTest() {
        super(Dialect.I8080);
    }

    @Test
    public void hexDataRecordUsesTheLoadAddressForDisplacedCode() throws Exception {
        String source = "org 8000h\ndisp 0f000h\njmp 0f000h\nent\nnop";

        Path hexFile = compile(source);

        assertEquals(List.of(":04800000C300F000C9", ":00000001FF"), Files.readAllLines(hexFile));
    }
}
