/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.net.URISyntaxException;
import java.util.Objects;

public class PseudoOrgTest extends AbstractCommonTest {
    public PseudoOrgTest(Dialect dialect) {
        super(dialect);
    }

    private String sampleFile;
    private String sample2File;

    @Before
    public void setup() throws URISyntaxException {
        sampleFile = new File(Objects.requireNonNull(getClass().getResource("/" + dialect.name().toLowerCase() + "/sample.asm").toURI())).getAbsolutePath();
        sample2File = new File(Objects.requireNonNull(getClass().getResource("/" + dialect.name().toLowerCase() + "/sample2.asm").toURI())).getAbsolutePath();
    }

    @Test
    public void testORGwithInclude() {
        compile(
                "org 3\n"
                        + "call sample\n"
                        + "include '" + sampleFile + "'\n"
        );
        assertProgram(0, 0, 0, 0xCD, 6, 0, 0x3E, 0, 0xC9);
    }

    @Test
    public void testORGwithDoubleInclude() {
        compile(
                "org 3\n"
                        + "call sample\n"
                        + "include '" + sample2File + "'\n"
                        + "include '" + sampleFile + "'\n"
        );
        assertProgram(0, 0, 0, 0xCD, 0x09, 0, 0x3E, 0, 0xC9, 0x3E, 0, 0xC9);
    }
}
