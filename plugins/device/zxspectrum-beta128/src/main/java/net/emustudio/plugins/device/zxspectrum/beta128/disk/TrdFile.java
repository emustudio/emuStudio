/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128.disk;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.WRITE;
import static net.emustudio.plugins.device.zxspectrum.beta128.disk.TrdImage.SECTOR_SIZE;
import static net.emustudio.plugins.device.zxspectrum.beta128.disk.TrdImage.putWord;
import static net.emustudio.plugins.device.zxspectrum.beta128.disk.TrdImage.word;

/** TR-DOS file metadata and its complete allocated sectors, including any padding. */
public final class TrdFile {
    static final int METADATA_BYTES = 14;
    private static final int HOBETA_HEADER_BYTES = 17;
    private static final int MAX_BYTES = 255 * SECTOR_SIZE;

    final byte[] metadata;
    final byte[] sectors;

    TrdFile(byte[] metadata, byte[] sectors) {
        this.metadata = metadata;
        this.sectors = sectors;
    }

    public static TrdFile readHobeta(Path path) throws IOException {
        byte[] file = readBounded(path, HOBETA_HEADER_BYTES + MAX_BYTES);
        if (file.length < HOBETA_HEADER_BYTES) {
            throw new IOException("Incomplete Hobeta header");
        }
        int sectorCount = Byte.toUnsignedInt(file[14]);
        int dataLength = file.length - HOBETA_HEADER_BYTES;
        int allocatedBytes = sectorCount * SECTOR_SIZE;
        if (file[13] != 0 || dataLength > allocatedBytes
                || (dataLength != allocatedBytes && dataLength != word(file, 11)) || file[0] == 0 || file[0] == 1) {
            throw new IOException("Invalid Hobeta file header");
        }
        if (word(file, 15) != checksum(file)) {
            throw new IOException("Invalid Hobeta checksum");
        }
        byte[] metadata = Arrays.copyOf(file, METADATA_BYTES);
        metadata[13] = (byte) sectorCount;
        return new TrdFile(metadata, Arrays.copyOfRange(file, HOBETA_HEADER_BYTES, HOBETA_HEADER_BYTES + allocatedBytes));
    }

    public static TrdFile readCode(Path path, String name, int address) throws IOException {
        if (name.isBlank()) {
            throw new IOException("Enter a TR-DOS filename for the CODE file");
        }
        byte[] source = readBounded(path, MAX_BYTES);
        if (source.length == 0 || address < 0 || address > 65536 - source.length) {
            throw new IOException("CODE data must fit at the load address and occupy 1–255 sectors");
        }
        int sectorCount = (source.length + SECTOR_SIZE - 1) / SECTOR_SIZE;
        byte[] metadata = Arrays.copyOf(textField(name, 8), METADATA_BYTES);
        metadata[8] = 'C';
        putWord(metadata, 9, address);
        putWord(metadata, 11, source.length);
        metadata[13] = (byte) sectorCount;
        return new TrdFile(metadata, Arrays.copyOf(source, sectorCount * SECTOR_SIZE));
    }

    private static byte[] readBounded(Path path, int maximum) throws IOException {
        if (!Files.isRegularFile(path)) {
            throw new IOException("Input is missing or is not a regular file: " + path);
        }
        try (InputStream input = Files.newInputStream(path)) {
            byte[] data = input.readNBytes(maximum + 1);
            if (data.length > maximum) {
                throw new IOException("Input exceeds the maximum size for a TR-DOS file");
            }
            return data;
        }
    }

    public void writeHobeta(Path path) throws IOException {
        byte[] output = new byte[HOBETA_HEADER_BYTES + sectors.length];
        System.arraycopy(metadata, 0, output, 0, 13);
        output[14] = metadata[13];
        putWord(output, 15, checksum(output));
        System.arraycopy(sectors, 0, output, HOBETA_HEADER_BYTES, sectors.length);
        Files.write(path, output, CREATE_NEW, WRITE);
    }

    static byte[] textField(String value, int width) throws IOException {
        if (value.length() > width || !value.chars().allMatch(c -> c >= 32 && c <= 126)) {
            throw new IOException("Expected at most " + width + " printable ASCII characters");
        }
        byte[] field = new byte[width];
        Arrays.fill(field, (byte) ' ');
        byte[] text = value.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(text, 0, field, 0, text.length);
        return field;
    }

    static String text(byte[] data, int offset, int length) {
        return new String(data, offset, length, StandardCharsets.ISO_8859_1).stripTrailing();
    }

    private static int checksum(byte[] bytes) {
        int sum = 0;
        for (int i = 0; i < 15; i++) {
            sum += Byte.toUnsignedInt(bytes[i]) * 257 + i;
        }
        return sum & 0xFFFF;
    }
}
