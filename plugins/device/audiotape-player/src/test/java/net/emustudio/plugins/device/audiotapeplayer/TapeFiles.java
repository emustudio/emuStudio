/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Creates tape images for tests.
 */
final class TapeFiles {

    private TapeFiles() {
    }

    /**
     * Writes a TAP file with one block.
     *
     * @param file file
     * @param flag flag of the block
     * @param data data of the block
     * @return file
     * @throws IOException if the file cannot be written
     */
    static Path writeTap(Path file, int flag, int... data) throws IOException {
        ByteArrayOutputStream tap = new ByteArrayOutputStream();
        int length = data.length + 2;
        tap.write(length);
        tap.write(length >>> 8);
        tap.write(flag);
        int checksum = flag;
        for (int value : data) {
            tap.write(value);
            checksum ^= value;
        }
        tap.write(checksum);
        return Files.write(file, tap.toByteArray());
    }
}
