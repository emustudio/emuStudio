/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.e2e.AbstractCompilerTest;
import org.junit.Before;
import org.junit.Test;

import java.util.Objects;

public class IncludeTest extends AbstractCompilerTest {
    public IncludeTest() {
        super(Dialect.Z80);
    }

    private String sampleFile;
    private String sample2File;

    @Before
    public void setup() {
        sampleFile = Objects.requireNonNull(getClass().getResource("/z80/sample.asm")).getFile();
        sample2File = Objects.requireNonNull(getClass().getResource("/z80/sample2.asm")).getFile();
    }

    @Test
    public void testDoubleIncludeAndForwardCall() {
        compile(
                "call sample2\n"
                        + "include '" + sampleFile + "'\n"
                        + "include '" + sample2File + "'\n"
        );

        assertProgram(
                0xCD, 0x06, 0x00, 0x3E, 0, 0xC9, 0x3E, 0, 0xC9
        );
    }

    @Test
    public void testIncludeAndJMPafter() {
        compile(
                "jp next\n"
                        + "include '" + sampleFile + "'\n"
                        + "next:\n"
                        + "ld a, b\n"
        );

        assertProgram(
                0xC3, 0x06, 0, 0x3E, 0, 0xC9, 0x78
        );
    }

    @Test
    public void testDoubleIncludeAndJMPafter() {
        compile(
                "jp next\n"
                        + "include '" + sampleFile + "'\n"
                        + "include '" + sample2File + "'\n"
                        + "next:\n"
                        + "ld a, b\n"
        );

        assertProgram(
                0xC3, 0x09, 0, 0x3E, 0, 0xC9, 0x3E, 0, 0xC9, 0x78
        );
    }
}
