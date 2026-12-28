/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import org.junit.Before;
import org.junit.Test;

import java.util.Objects;

public class IncludeTest extends AbstractCommonTest {
    public IncludeTest(Dialect dialect) {
        super(dialect);
    }

    private String sampleFile;
    private String sample2File;

    @Before
    public void setup() {
        sampleFile = Objects.requireNonNull(getClass().getResource("/" + dialect.name().toLowerCase() + "/sample.asm")).getFile();
        sample2File = Objects.requireNonNull(getClass().getResource("/" + dialect.name().toLowerCase() + "/sample2.asm")).getFile();
    }

    @Test
    public void testIncludeAndForwardCall() {
        compile(
                "call sample\n"
                        + "include '" + sampleFile + "'\n"
        );
        assertProgram(0xCD, 0x03, 0x00, 0x3E, 0, 0xC9);
    }

    @Test
    public void testCallDataInclude() {
        compile(
                "call sample\n" +
                        "label: db 'hello'\n" +
                        "include '" + sampleFile + "'\n"
        );
        assertProgram(
                0xCD, 0x08, 0x00, 'h', 'e', 'l', 'l', 'o', 0x3E, 0, 0xC9
        );
    }

    @Test
    public void testIncludeAndBackwardCall() {
        compile(
                "include '" + sampleFile + "'\n"
                        + "call sample\n"
        );

        assertProgram(
                0x3E, 0, 0xC9, 0xCD, 0, 0
        );
    }

    @Test
    public void testDoubleIncludeAndBackwardCall() {
        compile(
                "include '" + sampleFile + "'\n"
                        + "include '" + sample2File + "'\n"
                        + "call sample\n"
        );

        assertProgram(
                0x3E, 0, 0xC9, 0x3E, 0, 0xC9, 0xCD, 0, 0
        );
    }
}
