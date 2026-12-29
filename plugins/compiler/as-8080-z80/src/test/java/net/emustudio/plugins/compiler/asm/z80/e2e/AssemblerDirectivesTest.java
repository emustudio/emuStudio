/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80.e2e;

import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.e2e.AbstractCompilerTest;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.Assert.*;

public class AssemblerDirectivesTest extends AbstractCompilerTest {
    public AssemblerDirectivesTest() {
        super(Dialect.Z80);
    }

    private final List<CompilerMessage> errors = new ArrayList<>();

    private final List<String> warnings = new ArrayList<>();

    private static String lines(String... source) {
        return String.join("\n", source) + "\n";
    }

    @Before
    public void captureCompilation() {
        onMessage(CompilerMessage.Type.ERROR, message -> errors.add(message));
        onMessage(CompilerMessage.Type.WARNING, message -> warnings.add(message.getText()));
    }

    @Test
    public void forwardJumpUsesAddressSemanticsWhenTheSymbolTypeChanges() throws IOException {
        String source = lines("jr destination", "if select", "destination var target", "endif",
                "destination var 8", "org 8", "target: nop", "select equ 1");

        NavigableMap<Integer, Byte> code = assemble(source);

        assertEquals(Map.of(0, (byte) 0x18, 1, (byte) 0x06, 8, (byte) 0), code);
    }

    private NavigableMap<Integer, Byte> assemble(String source) throws IOException {
        return assemble(folder.newFile().toPath(), source);
    }

    private NavigableMap<Integer, Byte> assemble(Path input, String source) throws IOException {
        Path output = compileAt(input, source);
        assertTrue(errors.toString(), errors.isEmpty());
        return IntelHEX.parse(output).getCode();
    }

    private Path compileAt(Path input, String source) throws IOException {
        Path output = prepareAssembly(input, source);
        compile(input, output);
        return output;
    }

    private Path prepareAssembly(Path input, String source) throws IOException {
        errors.clear();
        warnings.clear();
        Files.writeString(input, source);
        return input.resolveSibling(input.getFileName() + ".hex");
    }
}
