/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.e2e;

import org.junit.Test;

import java.io.File;

public class IncludeTest extends AbstractCompilerTest {

    @Test
    public void testIncludeAndForwardCall() throws Exception {
        File includeFile = new File(getClass().getResource("/sample.asm").toURI());
        compile(
                "call sample\n"
                        + "include '" + includeFile.getAbsolutePath() + "'\n"
        );

        assertProgram(
                0xCD, 0x03, 0x00, 0x3E, 0, 0xC9
        );
    }

    @Test
    public void testCallDataInclude() throws Exception {
        File includeFile = new File(getClass().getResource("/sample.asm").toURI());
        compile(
                "call sample\n" +
                        "label: db 'hello'\n" +
                        "include '" + includeFile.getAbsolutePath() + "'\n"
        );
        assertProgram(
                0xCD, 0x08, 0x00, 'h', 'e', 'l', 'l', 'o', 0x3E, 0, 0xC9
        );
    }

    @Test
    public void testDoubleIncludeAndForwardCall() throws Exception {
        File first = new File(getClass().getResource("/sample.asm").toURI());
        File second = new File(getClass().getResource("/sample2.asm").toURI());
        compile(
                "call sample2\n"
                        + "include '" + first.getAbsolutePath() + "'\n"
                        + "include '" + second.getAbsolutePath() + "'\n"
        );

        assertProgram(
                0xCD, 06, 00, 0x3E, 0, 0xC9, 0x3E, 0, 0xC9
        );
    }

    @Test
    public void testIncludeAndBackwardCall() throws Exception {
        File includeFile = new File(getClass().getResource("/sample.asm").toURI());
        compile(
                "include '" + includeFile.getAbsolutePath() + "'\n"
                        + "call sample\n"
        );

        assertProgram(
                0x3E, 0, 0xC9, 0xCD, 0, 0
        );
    }

    @Test
    public void testDoubleIncludeAndBackwardCall() throws Exception {
        File first = new File(getClass().getResource("/sample.asm").toURI());
        File second = new File(getClass().getResource("/sample2.asm").toURI());
        compile(
                "include '" + first.getAbsolutePath() + "'\n"
                        + "include '" + second.getAbsolutePath() + "'\n"
                        + "call sample\n"
        );

        assertProgram(
                0x3E, 0, 0xC9, 0x3E, 0, 0xC9, 0xCD, 0, 0
        );
    }

    @Test
    public void testIncludeAndJMPafter() throws Exception {
        File includeFile = new File(getClass().getResource("/sample.asm").toURI());
        compile(
                "jp next\n"
                        + "include '" + includeFile.getAbsolutePath() + "'\n"
                        + "next:\n"
                        + "ld a, b\n"
        );

        assertProgram(
                0xC3, 0x06, 0, 0x3E, 0, 0xC9, 0x78
        );
    }

    @Test
    public void testDoubleIncludeAndJMPafter() throws Exception {
        File first = new File(getClass().getResource("/sample.asm").toURI());
        File second = new File(getClass().getResource("/sample2.asm").toURI());
        compile(
                "jp next\n"
                        + "include '" + first.getAbsolutePath() + "'\n"
                        + "include '" + second.getAbsolutePath() + "'\n"
                        + "next:\n"
                        + "ld a, b\n"
        );

        assertProgram(
                0xC3, 0x09, 0, 0x3E, 0, 0xC9, 0x3E, 0, 0xC9, 0x78
        );
    }

}
