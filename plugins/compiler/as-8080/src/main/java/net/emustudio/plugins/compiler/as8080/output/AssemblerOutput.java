/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.output;

import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.compiler.payload.Artifact;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;

public final class AssemblerOutput {
    static final String TAPE_NAME_KEY = "tapeName";
    private static final int PRL_ORIGIN = 0x100;
    private static final int PRL_HEADER_SIZE = 256;

    private AssemblerOutput() {
    }

    public static List<Artifact> write(Path source, Path path, ProgramImage image, PluginSettings settings,
                                       List<SaveRequest> saves, Set<Path> inputs) throws IOException {
        OutputFormat format = OutputFormat.forPath(path);
        List<SourceExports.Export> exports = SourceExports.prepare(source, path, image, saves, inputs);
        if (format == OutputFormat.HEX) {
            image.writeHex(path);
        } else {
            Files.write(path, encode(path, format, image, settings));
        }
        Map<Path, Artifact> artifacts = new LinkedHashMap<>();
        artifacts.put(path, new Artifact(path, format.fileType));
        for (SourceExports.Export export : exports) {
            Artifact artifact = export.write(image);
            artifacts.putIfAbsent(artifact.getPath(), artifact);
        }
        return List.copyOf(artifacts.values());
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
                return SpectrumTape.encodeCode(start, bytes, tapeName(path, settings),
                        format == OutputFormat.TZX ? TzxTiming.read(settings) : null);
            case PRL:
                return prl(image, bytes);
            default:
                throw new IllegalArgumentException("Unsupported assembler output format " + format);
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
