/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk.gui;

import org.junit.Test;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.NoSuchFileException;

import static org.junit.Assert.assertEquals;

public class ErrorTextTest {

    @Test
    public void testFileErrorsAreExplained() {
        assertEquals("access to a.dsk is denied", ErrorText.of(new AccessDeniedException("a.dsk")));
        assertEquals("a.dsk does not exist", ErrorText.of(new NoSuchFileException("a.dsk")));
        assertEquals("disk is full", ErrorText.of(new IOException("disk is full")));
    }
}
