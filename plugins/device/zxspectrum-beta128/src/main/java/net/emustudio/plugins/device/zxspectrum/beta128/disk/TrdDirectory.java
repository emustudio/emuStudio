/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128.disk;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static net.emustudio.plugins.device.zxspectrum.beta128.disk.TrdImage.*;

/**
 * The TR-DOS directory and append-only allocation map. Deleted space is reclaimed by TR-DOS MOVE.
 */
public final class TrdDirectory {
    private static final int ENTRY_BYTES = 16;
    private static final int DELETED_ENTRY = 1;
    private static final int FIRST_DATA_SECTOR = SECTORS_PER_TRACK;
    private final TrdImage image;

    public TrdDirectory(TrdImage image) {
        this.image = image;
    }

    private static List<Entry> files(byte[] header) {
        List<Entry> files = new ArrayList<>();
        for (int offset = 0; offset < DIRECTORY_BYTES && header[offset] != 0; offset += ENTRY_BYTES) {
            if (header[offset] != DELETED_ENTRY) {
                files.add(new Entry(header, offset));
            }
        }
        return files;
    }

    private static Entry requireFile(byte[] header, String name, Character type) throws IOException {
        List<Entry> matches = files(header).stream().filter(entry -> entry.matches(name, type))
                .collect(Collectors.toList());
        if (matches.size() != 1) {
            throw new IOException(matches.isEmpty() ? "TR-DOS file not found: " + name
                    : "More than one file has this name. Specify --type.");
        }
        return matches.get(0);
    }

    private static int sectorFrom(byte[] header, int sectorOffset, int trackOffset) throws IOException {
        int sector = Byte.toUnsignedInt(header[sectorOffset]);
        if (sector >= SECTORS_PER_TRACK) {
            throw new IOException("Invalid sector in TR-DOS directory");
        }
        return Byte.toUnsignedInt(header[trackOffset]) * SECTORS_PER_TRACK + sector;
    }

    public String label() throws IOException {
        return TrdFile.text(header(), LABEL, 8);
    }

    public int freeSectors() throws IOException {
        return word(header(), FREE_SECTORS);
    }

    public List<Entry> files() throws IOException {
        return files(header());
    }

    public TrdFile read(String name, Character type) throws IOException {
        byte[] header = header();
        Entry file = requireFile(header, name, type);
        int first = file.startSector(header);
        checkExtent(first, file.sectors);
        byte[] data = image.readFileData(first * SECTOR_SIZE, file.sectors * SECTOR_SIZE);
        return new TrdFile(Arrays.copyOfRange(header, file.offset, file.offset + TrdFile.METADATA_BYTES), data);
    }

    public void add(TrdFile file) throws IOException {
        byte[] header = header();
        String name = TrdFile.text(file.metadata, 0, 8);
        char type = (char) Byte.toUnsignedInt(file.metadata[8]);
        List<Entry> files = files(header);
        if (files.stream().anyMatch(entry -> entry.matches(name, type))) {
            throw new IOException("TR-DOS file already exists: " + name + "." + type);
        }
        int directorySlot = Byte.toUnsignedInt(header[FILE_COUNT]) * ENTRY_BYTES;
        if (directorySlot >= DIRECTORY_BYTES || header[directorySlot] != 0) {
            throw new IOException("TR-DOS directory is full or its file count is invalid");
        }
        int sectors = Byte.toUnsignedInt(file.metadata[13]);
        int free = word(header, FREE_SECTORS);
        int first = sectorFrom(header, FIRST_FREE_SECTOR, FIRST_FREE_TRACK);
        checkExtent(first, sectors);
        if (free < sectors) {
            throw new IOException("TRD image has insufficient free space");
        }
        for (Entry entry : files) {
            if (entry.startSector(header) + entry.sectors > first) {
                throw new IOException("TR-DOS free space overlaps an existing file");
            }
        }

        image.write(first * SECTOR_SIZE, file.sectors);
        System.arraycopy(file.metadata, 0, header, directorySlot, TrdFile.METADATA_BYTES);
        header[directorySlot + 14] = (byte) (first % SECTORS_PER_TRACK);
        header[directorySlot + 15] = (byte) (first / SECTORS_PER_TRACK);
        int next = first + sectors;
        header[FIRST_FREE_SECTOR] = (byte) (next % SECTORS_PER_TRACK);
        header[FIRST_FREE_TRACK] = (byte) (next / SECTORS_PER_TRACK);
        header[FILE_COUNT]++;
        putWord(header, FREE_SECTORS, free - sectors);
        saveHeader(header);
    }

    public void remove(String name, Character type) throws IOException {
        byte[] header = header();
        Entry file = requireFile(header, name, type);
        header[file.offset] = DELETED_ENTRY;
        header[DELETED_COUNT]++;
        saveHeader(header);
    }

    private byte[] header() throws IOException {
        return image.read(0, SYSTEM_SECTOR_END);
    }

    private void saveHeader(byte[] header) throws IOException {
        image.write(0, header);
        image.flush();
    }

    private void checkExtent(int first, int sectors) throws IOException {
        if (first < FIRST_DATA_SECTOR || first + sectors > image.geometry().sectorCount()) {
            throw new IOException("Invalid TR-DOS file extent or insufficient free space");
        }
    }

    public static final class Entry {
        public final String name;
        public final char type;
        public final int start;
        public final int length;
        public final int sectors;
        private final int offset;

        private Entry(byte[] header, int offset) {
            this.offset = offset;
            name = TrdFile.text(header, offset, 8);
            type = (char) Byte.toUnsignedInt(header[offset + 8]);
            start = word(header, offset + 9);
            length = word(header, offset + 11);
            sectors = Byte.toUnsignedInt(header[offset + 13]);
        }

        private int startSector(byte[] header) throws IOException {
            return sectorFrom(header, offset + 14, offset + 15);
        }

        private boolean matches(String name, Character type) {
            return this.name.equals(name) && (type == null || this.type == type);
        }
    }
}
