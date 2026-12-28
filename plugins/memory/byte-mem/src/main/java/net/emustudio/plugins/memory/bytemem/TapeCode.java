/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem;

import net.emustudio.emulib.io.FileLoader;

import java.io.IOException;
import java.util.Arrays;
import java.util.Set;

/**
 * Finds CODE files on a ZX Spectrum tape (TAP or TZX).
 * <p>
 * Only CODE files have a load address. BASIC programs, arrays and data without a header are skipped.
 */
final class TapeCode implements FileLoader.Listener {
    private static final int STANDARD_DATA = 0x10;
    private static final int TURBO_DATA = 0x11;
    // Tone, pause, group start and end, stop in 48K mode, signal level, descriptions, and glue.
    // Jumps and loops are not here, because a tape with them can be endless.
    private static final Set<Integer> BLOCKS_WITHOUT_DATA = Set.of(
            0x12, 0x20, 0x21, 0x22, 0x2A, 0x2B, 0x30, 0x31, 0x32, 0x33, 0x35, 0x5A
    );
    private static final int FLAG_HEADER = 0;
    private static final int FLAG_DATA = 0xFF;
    private static final int TYPE_CODE = 3;

    private final Destination destination;
    private FileLoader.SpectrumHeader header; // of the CODE file whose data should follow
    private boolean found;

    TapeCode(Destination destination) {
        this.destination = destination;
    }

    @Override
    public void onBlock(FileLoader.Block block) throws IOException {
        if (BLOCKS_WITHOUT_DATA.contains(block.getId())) {
            return;
        }
        if (block.getId() != STANDARD_DATA && block.getId() != TURBO_DATA) {
            throw new IOException(String.format("TZX block 0x%02X cannot be loaded into the memory", block.getId()));
        }
        byte[] packet = block.getData();
        if (packet.length < 2 || block.getUsedBitsInLastByte() != 8) {
            throw new IOException("The tape has an incomplete block");
        }
        if (!block.hasValidChecksum()) {
            throw new IOException("The tape has a block with a wrong checksum");
        }
        int flag = packet[0] & 0xFF;
        if (flag == FLAG_HEADER) {
            header = block.getSpectrumHeader()
                    .orElseThrow(() -> new IOException("The tape has a header of a wrong size"));
            if (header.getType() != TYPE_CODE) {
                header = null;
            }
        } else if (flag == FLAG_DATA && header != null) {
            byte[] data = Arrays.copyOfRange(packet, 1, packet.length - 1);
            if (data.length != header.getDataLength()) {
                throw new IOException("CODE '" + header.getFileName().trim() + "' on the tape has " + data.length
                        + " bytes, but its header says " + header.getDataLength());
            }
            destination.add(header.getParameter1(), data);
            header = null;
            found = true;
        }
    }

    @Override
    public void onFileEnd() throws IOException {
        if (!found) {
            throw new IOException("The tape has no CODE with a load address");
        }
    }

    interface Destination {
        void add(int address, byte[] data) throws IOException;
    }
}
