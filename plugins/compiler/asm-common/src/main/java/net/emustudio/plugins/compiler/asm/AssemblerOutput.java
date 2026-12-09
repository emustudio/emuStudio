/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.compiler.Compiler.OutputFormat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.NavigableMap;

public final class AssemblerOutput {
    static final String FORMAT_KEY = "outputFormat";
    static final String TAPE_NAME_KEY = "tapeName";
    private static final int PRL_ORIGIN = 0x100;
    private static final int PRL_HEADER_SIZE = 256;

    private AssemblerOutput() {
    }

    public static void write(Path path, OutputFormat format, ProgramImage image, PluginSettings settings)
            throws IOException {
        if (format == OutputFormat.HEX) {
            image.writeHex(path);
            return;
        }
        byte[] bytes = binaryImage(image.getCode());
        switch (format) {
            case BIN:
                Files.write(path, bytes);
                break;
            case TAP:
            case TZX:
                requireContiguous(format, image, bytes.length);
                Files.write(path, SpectrumTape.encodeCode(image.findProgramLocation(), bytes, tapeName(path, settings),
                        format == OutputFormat.TZX ? TzxTiming.read(settings) : null));
                break;
            case PRL:
                requireContiguous(format, image, bytes.length);
                Files.write(path, prl(image, bytes));
                break;
            default:
                throw new IllegalArgumentException("Unsupported assembler output format " + format);
        }
    }

    private static byte[] binaryImage(NavigableMap<Integer, Byte> code) {
        if (code.isEmpty()) {
            return new byte[0];
        }
        int start = code.firstKey();
        byte[] bytes = new byte[code.lastKey() - start + 1];
        for (Map.Entry<Integer, Byte> entry : code.entrySet()) {
            bytes[entry.getKey() - start] = entry.getValue();
        }
        return bytes;
    }

    private static void requireContiguous(OutputFormat format, ProgramImage image, int length) {
        if (length == 0 || image.getCode().size() != length) {
            throw new IllegalArgumentException(format + " requires a nonempty contiguous program");
        }
    }

    private static String tapeName(Path path, PluginSettings settings) {
        return settings.getString(TAPE_NAME_KEY).filter(name -> !name.isBlank()).orElseGet(() -> {
            String filename = path.getFileName().toString();
            int dot = filename.lastIndexOf('.');
            return dot > 0 ? filename.substring(0, dot) : filename;
        });
    }

    private static byte[] prl(ProgramImage image, byte[] code) {
        if (image.findProgramLocation() != PRL_ORIGIN || !image.addressesMatch()) {
            throw new IllegalArgumentException("PRL requires matching assembly and load addresses starting at 0100h");
        }
        if (!image.referencesMatch()) {
            throw new IllegalArgumentException("PRL address reference is outside the program image");
        }
        byte[] prl = new byte[PRL_HEADER_SIZE + code.length + (code.length + 7) / 8];
        prl[1] = (byte) code.length;
        prl[2] = (byte) (code.length >>> 8);
        System.arraycopy(code, 0, prl, PRL_HEADER_SIZE, code.length);
        int bitmap = PRL_HEADER_SIZE + code.length;
        for (int i = 0; i < code.length; i++) {
            if (image.relocates(PRL_ORIGIN + i)) {
                prl[bitmap + i / 8] |= (byte) (0x80 >>> (i % 8));
            }
        }
        return prl;
    }
}
