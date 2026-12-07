/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcserial;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RawSerialFilesTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void readsAndDrainsBinaryDataAndRewindsInputOnReset() throws Exception {
        byte[] rawData = {0, (byte) 0xf0, (byte) 0xff};
        var input = Files.write(folder.newFile().toPath(), rawData);
        var output = folder.getRoot().toPath().resolve("output.bin");

        try (var files = new RawSerialFiles(input, output, "Test COM")) {
            for (byte rawByte : rawData) assertTrue(files.write(rawByte & 0xff));
            assertEquals(0, files.read());
            assertEquals(0xf0, files.read());
            assertEquals(0xff, files.read());
            assertEquals(-1, files.read());

            files.reset();

            assertEquals(0, files.read());
        }

        assertArrayEquals(rawData, Files.readAllBytes(output));
    }
}
