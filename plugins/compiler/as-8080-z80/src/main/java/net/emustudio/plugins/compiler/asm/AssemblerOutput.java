/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm;

import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.io.SpectrumTape;
import net.emustudio.emulib.io.TzxTiming;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public final class AssemblerOutput {
    static final String TAPE_NAME_KEY = "tape_name";
    private static final String TURBO_KEY = "tzx_turbo";
    private static final Map<TzxTiming.Field, String> TIMING_KEYS = new EnumMap<>(Map.of(
            TzxTiming.Field.PAUSE, "tzx_pause_ms",
            TzxTiming.Field.PILOT_LENGTH, "tzx_pilot_pulse",
            TzxTiming.Field.PILOT_COUNT, "tzx_pilot_pulses",
            TzxTiming.Field.SYNC1_LENGTH, "tzx_sync1_pulse",
            TzxTiming.Field.SYNC2_LENGTH, "tzx_sync2_pulse",
            TzxTiming.Field.ZERO_LENGTH, "tzx_zero_pulse",
            TzxTiming.Field.ONE_LENGTH, "tzx_one_pulse",
            TzxTiming.Field.TONE_LENGTH, "tzx_tone_pulse",
            TzxTiming.Field.TONE_COUNT, "tzx_tone_pulses"
    ));
    private static final int NO_VARIABLES = 0x8000; // the second parameter of the header is not used for code
    private static final int PRL_ORIGIN = 0x100;
    private static final int PRL_HEADER_SIZE = 256;

    private AssemblerOutput() {
    }

    /**
     * Writes the output file and all files requested by SAVE. Everything is checked before the first file is written.
     *
     * @return written files; the output file is the first
     */
    static Set<Path> write(Path source, Path path, AssemblyResult result, PluginSettings settings) throws IOException {
        ProgramImage image = result.image;
        OutputFormat format = OutputFormat.forPath(path);
        List<SourceExports.Export> exports = SourceExports.prepare(source, path, result);
        if (format == OutputFormat.HEX) {
            image.writeHex(path);
        } else {
            Files.write(path, encode(path, format, image, settings));
        }
        Set<Path> written = new LinkedHashSet<>(List.of(path));
        for (SourceExports.Export export : exports) {
            written.add(export.write(image));
        }
        return written;
    }

    private static byte[] encode(Path path, OutputFormat format, ProgramImage image, PluginSettings settings) {
        NavigableMap<Integer, Byte> code = image.getCode();
        int start = image.findProgramLocation();
        int length = image.lengthFrom(start);
        if (format == OutputFormat.BIN) {
            return image.range(start, length);
        }
        if (length == 0 || code.size() != length) {
            throw new IllegalArgumentException(format + " requires a nonempty contiguous program");
        }
        byte[] bytes = image.range(start, length);
        switch (format) {
            case TAP:
            case TZX:
                String name = tapeName(path, settings);
                return format == OutputFormat.TAP
                        ? SpectrumTape.encodeTap(SpectrumTape.TYPE_CODE, name, start, NO_VARIABLES, bytes)
                        : SpectrumTape.encodeTzx(SpectrumTape.TYPE_CODE, name, start, NO_VARIABLES, bytes, timing(settings));
            case PRL:
                return prl(image, bytes);
            default:
                throw new IllegalArgumentException("Unsupported assembler output format " + format);
        }
    }

    private static TzxTiming timing(PluginSettings settings) {
        Map<TzxTiming.Field, Integer> values = new EnumMap<>(TzxTiming.Field.class);
        TIMING_KEYS.forEach((field, key) -> settings.getInt(key).ifPresent(value -> {
            if (!field.isValid(value)) {
                throw new IllegalArgumentException(key + " must be between " + field.getMinimum() + " and "
                        + TzxTiming.Field.MAXIMUM);
            }
            values.put(field, value);
        }));
        return new TzxTiming(settings.getBoolean(TURBO_KEY).orElse(false), values);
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
