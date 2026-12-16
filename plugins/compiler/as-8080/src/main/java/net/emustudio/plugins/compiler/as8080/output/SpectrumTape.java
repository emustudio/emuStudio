/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.output;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static net.emustudio.plugins.compiler.as8080.output.TzxTiming.Field.*;

final class SpectrumTape {
    private static final byte[] TZX_SIGNATURE = "ZXTape!\032".getBytes(StandardCharsets.US_ASCII);
    private static final int WORD_MAX = 0xffff;

    private SpectrumTape() {
    }

    static byte[] encodeCode(int loadAddress, byte[] code, String name, TzxTiming timing) {
        boolean turbo = timing != null && timing.turbo;
        if (code.length > (turbo ? WORD_MAX : WORD_MAX - 2)) {
            throw new IllegalArgumentException("The program is too large for one Spectrum tape CODE block");
        }
        byte[] header = headerPacket(3, name, code.length, loadAddress, 0x8000);
        byte[] data = packet(0xff, code);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        if (timing == null) {
            writeTapBlock(bytes, header);
            writeTapBlock(bytes, data);
        } else {
            bytes.writeBytes(TZX_SIGNATURE);
            bytes.write(1);
            bytes.write(20);
            writeStandardBlock(bytes, timing.get(PAUSE), header);
            if (turbo) {
                writeTurboBlock(bytes, timing, data);
            } else {
                writeStandardBlock(bytes, timing.get(PAUSE), data);
            }
        }
        return bytes.toByteArray();
    }

    static byte[] encodeTapBlock(int headerType, String name, int parameter2, int parameter3,
                                 int dataFlag, byte[] payload) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        if (headerType >= 0) {
            writeTapBlock(bytes, headerPacket(headerType, name, payload.length, parameter2, parameter3));
        }
        writeTapBlock(bytes, packet(dataFlag, payload));
        return bytes.toByteArray();
    }

    private static byte[] headerPacket(int type, String name, int size, int parameter2, int parameter3) {
        ByteArrayOutputStream header = new ByteArrayOutputStream(17);
        header.write(type);
        byte[] tapeName = new byte[10];
        Arrays.fill(tapeName, (byte) ' ');
        int[] characters = name.codePoints().limit(tapeName.length).toArray();
        for (int i = 0; i < characters.length; i++) {
            int character = characters[i];
            tapeName[i] = (byte) (character >= 32 && character <= 126 ? character : '?');
        }
        header.writeBytes(tapeName);
        writeWord(header, size);
        writeWord(header, parameter2);
        writeWord(header, parameter3);
        return packet(0, header.toByteArray());
    }

    static byte[] packet(int flag, byte[] payload) {
        byte[] bytes = new byte[payload.length + 2];
        bytes[0] = (byte) flag;
        System.arraycopy(payload, 0, bytes, 1, payload.length);
        int checksum = flag;
        for (byte value : payload) {
            checksum ^= value & 0xff;
        }
        bytes[bytes.length - 1] = (byte) checksum;
        return bytes;
    }

    private static void writeTapBlock(ByteArrayOutputStream bytes, byte[] packet) {
        writeWord(bytes, packet.length);
        bytes.writeBytes(packet);
    }

    private static void writeStandardBlock(ByteArrayOutputStream bytes, int pause, byte[] packet) {
        bytes.write(0x10);
        writeWord(bytes, pause);
        writeTapBlock(bytes, packet);
    }

    private static void writeTurboBlock(ByteArrayOutputStream bytes, TzxTiming timing, byte[] packet) {
        if (timing.get(TONE_COUNT) > 0) {
            bytes.write(0x12);
            writeWord(bytes, timing.get(TONE_LENGTH));
            writeWord(bytes, timing.get(TONE_COUNT));
        }
        bytes.write(0x11);
        writeWord(bytes, timing.get(PILOT_LENGTH));
        writeWord(bytes, timing.get(SYNC1_LENGTH));
        writeWord(bytes, timing.get(SYNC2_LENGTH));
        writeWord(bytes, timing.get(ZERO_LENGTH));
        writeWord(bytes, timing.get(ONE_LENGTH));
        writeWord(bytes, timing.get(PILOT_COUNT));
        bytes.write(8);
        writeWord(bytes, timing.get(PAUSE));
        writeWord(bytes, packet.length);
        bytes.write(packet.length >>> 16);
        bytes.writeBytes(packet);
    }

    private static void writeWord(ByteArrayOutputStream bytes, int value) {
        bytes.write(value);
        bytes.write(value >>> 8);
    }
}
