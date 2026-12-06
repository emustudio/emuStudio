/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class XtKeyboardScriptTest {
    @Rule
    public final TemporaryFolder files = new TemporaryFolder();

    @Test
    public void translatesTextUsingTheXtKeyboardLayout() throws IOException {
        Path script = Files.writeString(files.newFile().toPath(), "aB: \\x3B\\xBB\\\\");

        assertCodes(script, 0x1e, 0x9e, 0x2a, 0x30, 0xb0, 0xaa, 0x2a, 0x27, 0xa7, 0xaa,
                0x39, 0xb9, 0x3b, 0xbb, 0x2b, 0xab);
    }

    @Test
    public void everyPrintableAsciiCharacterProducesAKeystroke() throws IOException {
        StringBuilder text = new StringBuilder();
        for (char character = ' '; character <= '~'; character++) {
            if (character == '\\') text.append('\\');
            text.append(character);
        }
        Path script = Files.writeString(files.newFile().toPath(), text);

        int keys = 0;
        for (byte code : XtKeyboardScript.read(script)) {
            if (code > 0 && code != 0x2a) keys++;
            assertNotEquals(0, code);
        }
        assertEquals(95, keys);
    }

    @Test
    public void translatesLineEndingsAndControlEscapes() throws IOException {
        Path script = Files.writeString(files.newFile().toPath(), "\r\n\n\r\t\\n\\r\\t\\b\\e");

        assertCodes(script, 0x1c, 0x9c, 0x1c, 0x9c, 0x1c, 0x9c, 0x0f, 0x8f,
                0x1c, 0x9c, 0x1c, 0x9c, 0x0f, 0x8f, 0x0e, 0x8e, 0x01, 0x81);
    }

    @Test
    public void reportsMalformedEscapesAndNonAsciiInput() throws IOException {
        Path script = files.newFile("keys.txt").toPath();
        for (String invalid : new String[]{"a\\", "a\\q", "a\\x1", "a\\x1G"}) {
            Files.writeString(script, invalid);
            IOException error = assertThrows(IOException.class, () -> XtKeyboardScript.read(script));
            assertTrue(error.getMessage().contains("keys.txt at character 2"));
        }
        Files.write(script, new byte[]{(byte) 0x9c});
        IOException error = assertThrows(IOException.class, () -> XtKeyboardScript.read(script));
        assertTrue(error.getMessage().contains("keys.txt must contain ASCII text"));
    }

    private static void assertCodes(Path script, int... expected) throws IOException {
        byte[] codes = new byte[expected.length];
        for (int i = 0; i < expected.length; i++) codes[i] = (byte) expected[i];
        assertArrayEquals(codes, XtKeyboardScript.read(script));
    }
}
