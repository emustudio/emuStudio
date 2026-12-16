/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.output;

import net.emustudio.emulib.io.FileType;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

enum OutputFormat {
    HEX("Intel HEX", "hex"),
    BIN("Raw binary", "bin"),
    TAP("ZX Spectrum TAP", "tap"),
    TZX("ZX Spectrum TZX", "tzx"),
    PRL("CP/M Plus page-relocatable RSX", "rsx", "prl");

    static final List<FileType> FILE_TYPES = Arrays.stream(values())
            .map(format -> format.fileType)
            .collect(Collectors.toUnmodifiableList());

    final FileType fileType;

    OutputFormat(String description, String... extensions) {
        fileType = new FileType(description, extensions);
    }

    static OutputFormat forPath(Path path) {
        return Arrays.stream(values())
                .filter(format -> format.fileType.matches(path))
                .findFirst().orElse(HEX);
    }
}
