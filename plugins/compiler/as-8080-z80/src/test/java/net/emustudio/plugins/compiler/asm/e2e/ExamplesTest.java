/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.e2e;

import net.emustudio.plugins.compiler.asm.Dialect;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertTrue;

public class ExamplesTest extends AbstractCommonTest {
    private final static Path STANDARD_LIBRARY = Path.of("src/main/files/stdlib");

    public ExamplesTest(Dialect dialect) {
        super(dialect);
    }

    @Test
    public void examplesCompileWithTheStandardLibrary() throws IOException {
        Path examples = Path.of("src/main/examples", (dialect == Dialect.I8080) ? "8080" : "z80");
        int compiled = 0;
        try (DirectoryStream<Path> sources = Files.newDirectoryStream(examples, "*.asm")) {
            for (Path example : sources) {
                Path output = folder.getRoot().toPath().resolve(example.getFileName() + ".hex");
                assertTrue(example + ": " + messages, compiler.compile(example, output, List.of(STANDARD_LIBRARY)));
                compiled++;
            }
        }
        assertTrue(compiled > 0);
    }
}
