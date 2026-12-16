/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.output;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.payload.Artifact;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE;

final class SourceExports {
    private static final int NO_AUTORUN = 0x8000;
    private static final int DATA_FLAG = 0xff;
    private static final int MAX_TAPE_PAYLOAD = 0xffff - 2;

    private SourceExports() {
    }

    static List<Export> prepare(Path entrySource, Path output, ProgramImage image, List<SaveRequest> saves,
                                Set<Path> inputs) throws IOException {
        Path primary = canonicalTarget(output);
        List<Path> inputFiles = new ArrayList<>();
        for (Path input : inputs) {
            Path file = canonicalTarget(input);
            if (sameTarget(file, primary)) {
                throw new IllegalArgumentException("Compiler output would overwrite input file: " + input);
            }
            inputFiles.add(file);
        }

        Path directory = entrySource.toAbsolutePath().getParent();
        Map<Path, Boolean> tapeTargets = new HashMap<>();
        List<Export> exports = new ArrayList<>();
        for (SaveRequest save : saves) {
            try {
                if (save.filename.isBlank()) {
                    throw new IllegalArgumentException("SAVE requires a filename");
                }
                Path path = directory.resolve(save.filename);
                Path target = canonicalTarget(path);
                if (sameTarget(target, primary)) {
                    throw new IllegalArgumentException("SAVE target also names the compiler output: " + path);
                }
                for (Path input : inputFiles) {
                    if (sameTarget(target, input)) {
                        throw new IllegalArgumentException("SAVE would overwrite input file: " + path);
                    }
                }
                if (Files.isDirectory(path) || !Files.isDirectory(target.getParent())) {
                    throw new IllegalArgumentException("Invalid SAVE destination: " + path);
                }
                boolean tape = save.kind != SaveRequest.Kind.BIN;
                for (Map.Entry<Path, Boolean> existing : tapeTargets.entrySet()) {
                    if (tape != existing.getValue() && sameTarget(target, existing.getKey())) {
                        throw new IllegalArgumentException("SAVE BIN and SAVE TAP share a target: " + path);
                    }
                }
                tapeTargets.putIfAbsent(target, tape);
                exports.add(prepareExport(image, save, target));
            } catch (IllegalArgumentException | IOException failure) {
                throw new CompileException(save.position, failure.getMessage(), failure);
            }
        }
        return exports;
    }

    private static Path canonicalTarget(Path path) throws IOException {
        Path absolute = path.toAbsolutePath();
        if (Files.exists(absolute)) {
            return absolute.toRealPath();
        }
        Path parent = absolute.getParent();
        return parent != null && Files.exists(parent)
                ? parent.toRealPath().resolve(absolute.getFileName()) : absolute.normalize();
    }

    private static boolean sameTarget(Path a, Path b) throws IOException {
        return a.equals(b) || (Files.exists(a) && Files.exists(b) && Files.isSameFile(a, b));
    }

    private static Export prepareExport(ProgramImage image, SaveRequest save, Path path) {
        if (save.kind == SaveRequest.Kind.EMPTY) {
            return new Export(path, save, 0, 0, 0, 0);
        }
        int start = save.operand(0, -1);
        if (start < 0 || start > 0xffff) {
            throw new IllegalArgumentException("SAVE start address must be in 0..65535");
        }
        boolean tape = save.kind != SaveRequest.Kind.BIN;
        int length = save.operand(1, image.lengthFrom(start));
        if (tape && (length <= 0 || length > MAX_TAPE_PAYLOAD)) {
            throw new IllegalArgumentException("SAVE TAP length must be in 1.." + MAX_TAPE_PAYLOAD);
        }
        image.validateRange(start, length, tape);

        int parameter2 = 0;
        int parameter3 = 0;
        switch (save.kind) {
            case BASIC:
                parameter2 = save.operand(2, NO_AUTORUN);
                parameter3 = save.operand(3, length);
                if (parameter2 != NO_AUTORUN) {
                    unsigned(parameter2, 0x3fff, "BASIC autorun line");
                }
                unsigned(parameter3, length, "BASIC length without variables");
                break;
            case CODE:
                parameter2 = unsigned(save.operand(2, start), 0xffff, "CODE load address");
                parameter3 = unsigned(save.operand(3, 0x8000), 0xffff, "CODE header parameter");
                break;
            case NUMBERS:
            case CHARS:
                int letter = Character.toUpperCase(save.operand(2, 'A'));
                if (letter < 'A' || letter > 'Z') {
                    throw new IllegalArgumentException("SAVE TAP array variable must be a letter A..Z");
                }
                int tag = save.kind == SaveRequest.Kind.CHARS ? 0xc0 : 0x80;
                parameter2 = (tag | (letter - 'A' + 1)) << 8;
                parameter3 = 0x8000;
                break;
            case HEADLESS:
                parameter2 = unsigned(save.operand(2, DATA_FLAG), DATA_FLAG, "HEADLESS flag");
                break;
            default:
                break;
        }
        return new Export(path, save, start, length, parameter2, parameter3);
    }

    private static int unsigned(int value, int maximum, String operand) {
        if (value < 0 || value > maximum) {
            throw new IllegalArgumentException(operand + " must be in 0.." + maximum);
        }
        return value;
    }

    static final class Export {
        private final Path path;
        private final SaveRequest save;
        private final int start;
        private final int length;
        private final int parameter2;
        private final int parameter3;

        private Export(Path path, SaveRequest save, int start, int length, int parameter2, int parameter3) {
            this.path = path;
            this.save = save;
            this.start = start;
            this.length = length;
            this.parameter2 = parameter2;
            this.parameter3 = parameter3;
        }

        Artifact write(ProgramImage image) {
            try {
                if (save.kind == SaveRequest.Kind.EMPTY) {
                    Files.write(path, new byte[0]);
                    return new Artifact(path, OutputFormat.TAP.fileType);
                }
                byte[] payload = image.range(start, length);
                if (save.kind == SaveRequest.Kind.BIN) {
                    Files.write(path, payload);
                    return new Artifact(path, OutputFormat.BIN.fileType);
                }
                int flag = save.kind == SaveRequest.Kind.HEADLESS ? parameter2 : DATA_FLAG;
                byte[] data = SpectrumTape.encodeTapBlock(save.kind.headerType, save.tapeName, parameter2,
                        parameter3, flag, payload);
                Files.write(path, data, CREATE, APPEND);
                return new Artifact(path, OutputFormat.TAP.fileType);
            } catch (IOException failure) {
                throw new CompileException(save.position, "Could not write SAVE target " + path + ": "
                        + failure.getMessage(), failure);
            }
        }
    }
}
