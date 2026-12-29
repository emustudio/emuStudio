/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.z80.e2e;

import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.io.IntelHEX;
import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.e2e.AbstractCompilerTest;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

public class SplitOriginsTest extends AbstractCompilerTest {
    public SplitOriginsTest() {
        super(Dialect.Z80);
    }

    @Test
    public void hexDataRecordUsesTheLoadAddressForDisplacedCode() throws Exception {
        String source = "org 8000h\ndisp 0f000h\njp 0f000h\nent\nnop";

        Path hexFile = compile(source);

        assertEquals(List.of(":04800000C300F000C9", ":00000001FF"), Files.readAllLines(hexFile));
    }

    @Test
    public void relativeBranchUsesLogicalDistanceWithinDisplacement() throws Exception {
        // Move the target logically while loading it immediately after JR.
        String source = String.join("\n",
                "org 20h",
                "disp 200h",
                "jr target",
                "org 208h",
                "target: halt",
                "ent");

        IntelHEX output = IntelHEX.parse(compile(source));

        assertEquals(Map.of(0x20, (byte) 0x18, 0x21, (byte) 6, 0x22, (byte) 0x76), output.getCode());
        assertEquals(Set.of("target"), labelsAt(0x22));
    }

    private Set<String> labelsAt(int address) {
        return annotationsAt(address).stream().filter(entry -> entry.kind == Annotations.Kind.LABEL)
                .map(entry -> entry.text).collect(Collectors.toSet());
    }
}
