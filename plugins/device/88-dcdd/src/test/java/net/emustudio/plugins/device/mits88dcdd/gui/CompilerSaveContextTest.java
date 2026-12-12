/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.gui;

import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.payload.Artifact;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.payload.ByteBlock;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

import static org.junit.Assert.*;

public class CompilerSaveContextTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void comPayloadUsesImmutableBuildBytesAfterExportDisappears() throws IOException {
        byte[] sourceBytes = {0x3E, 0x41, (byte) 0xC9};
        Path export = temporary.newFile("hello.hex").toPath();
        ByteCode code = new ByteCode(0x0100, sourceBytes);
        CompiledProgram<ByteCode> build = new CompiledProgram<>(code, OptionalInt.of(0x0100), List.of(), Map.of(),
                SourceCodePosition.ColumnUnit.UNKNOWN, List.of(new Artifact(export, new FileType("Intel HEX", "hex"))));
        sourceBytes[0] = 0;
        Files.delete(export);

        byte[] result = CompilerSaveContext.comBytes(build);

        assertArrayEquals(new byte[]{0x3E, 0x41, (byte) 0xC9}, result);
    }

    @Test
    public void comPayloadRejectsGapsMismatchedEntryAndAddressOverflow() {
        ByteCode sparse = new ByteCode(List.of(new ByteBlock(0x0100, new byte[]{1}), new ByteBlock(0x0102, new byte[]{3})));
        ByteCode relocated = new ByteCode(0x0200, new byte[]{1});
        ByteCode oversized = new ByteCode(0x0100, new byte[0xFF01]);

        assertNull(CompilerSaveContext.comBytes(build(sparse, 0x0100)));
        assertNull(CompilerSaveContext.comBytes(build(relocated, 0x0100)));
        assertNull(CompilerSaveContext.comBytes(build(relocated, 0x0200)));
        assertNull(CompilerSaveContext.comBytes(build(oversized, 0x0100)));
    }

    private static CompiledProgram<ByteCode> build(ByteCode code, int entryPoint) {
        return new CompiledProgram<>(code, OptionalInt.of(entryPoint), List.of(), Map.of(),
                SourceCodePosition.ColumnUnit.UNKNOWN, List.of());
    }
}
