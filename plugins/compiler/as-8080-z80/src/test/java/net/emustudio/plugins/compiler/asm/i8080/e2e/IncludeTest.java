/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.i8080.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.e2e.AbstractCompilerTest;
import org.junit.Before;
import org.junit.Test;

import java.util.Objects;

public class IncludeTest extends AbstractCompilerTest {
    public IncludeTest() {
        super(Dialect.I8080);
    }

    private String sampleFile;
    private String sample2File;

    @Before
    public void setup() {
        sampleFile = Objects.requireNonNull(getClass().getResource("/i8080/sample.asm")).getFile();
        sample2File = Objects.requireNonNull(getClass().getResource("/i8080/sample2.asm")).getFile();
    }

    @Test
    public void testDoubleIncludeAndForwardCall() {
        compile(
                "call sample2\n"
                        + "include '" + sampleFile + "'\n"
                        + "include '" + sample2File + "'\n"
        );

        assertProgram(
                0xCD, 6, 0, 0x3E, 0, 0xC9, 0x3E, 0, 0xC9
        );
    }

    @Test
    public void testIncludeAndJMPafter() {
        compile(
                "jmp next\n"
                        + "include '" + sampleFile + "'\n"
                        + "next:\n"
                        + "mov a, b\n"
        );

        assertProgram(
                0xC3, 0x06, 0, 0x3E, 0, 0xC9, 0x78
        );
    }

    @Test
    public void testDoubleIncludeAndJMPafter() {
        compile(
                "jmp next\n"
                        + "include '" + sampleFile + "'\n"
                        + "include '" + sample2File + "'\n"
                        + "next:\n"
                        + "mov a, b\n"
        );

        assertProgram(
                0xC3, 0x09, 0, 0x3E, 0, 0xC9, 0x3E, 0, 0xC9, 0x78
        );
    }
}
