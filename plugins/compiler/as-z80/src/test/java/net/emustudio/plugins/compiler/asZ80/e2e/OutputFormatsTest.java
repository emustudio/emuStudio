/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.e2e;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.*;

public class OutputFormatsTest extends AbstractCompilerTest {
    @Test
    public void prlPreservesRelocationThroughForwardEquatesAndNestedMacroExpressions() throws Exception {
        Path source = folder.newFile("macro.asm").toPath();
        Path output = source.resolveSibling("macro.rsx");
        Files.writeString(source, String.join("\n", "org 0100h",
                "emit macro address", "dw address + 1", "db (address - (anchor - anchor)) >> 8", "endm",
                "emit alias", "call 5", "anchor: nop", "alias equ anchor"));

        compiler.compile(source, Optional.of(output));

        byte[] file = Files.readAllBytes(output);
        assertEquals(7, file[1]);
        assertArrayEquals(new byte[]{7, 1, 1, (byte) 0xcd, 5, 0, 0, 0x60},
                Arrays.copyOfRange(file, 256, file.length));
    }

    @Test
    public void prlRelocatesRepeatedHighByteInitializers() throws Exception {
        Path source = folder.newFile("block.asm").toPath();
        Path output = source.resolveSibling("block.rsx");
        Files.writeString(source, String.join("\n", "org 0100h", "block 4, 17, target >> 8", "target: ret"));

        compiler.compile(source, Optional.of(output));

        assertArrayEquals(new byte[]{17, 1, 1, 1, (byte) 0xc9, 0x70},
                Arrays.copyOfRange(Files.readAllBytes(output), 256, 262));
    }

    @Test
    public void prlKeepsRelativeBranchesInvariantAndHonorsAnExplicitPrlPath() throws Exception {
        Path source = folder.newFile("branches.asm").toPath();
        Files.writeString(source, String.join("\n", "org 0100h", "entry: jr target + 1",
                "db target shr 8", "dw $", "target: nop", "jr entry", "ret"));
        Path output = source.resolveSibling("explicit.prl");

        compiler.compile(source, Optional.of(output));

        byte[] file = Files.readAllBytes(output);
        assertEquals(9, file[1]);
        assertArrayEquals(new byte[]{0x18, 4, 1, 3, 1, 0, 0x18, (byte) 0xf8, (byte) 0xc9},
                Arrays.copyOfRange(file, 256, 265));
        assertArrayEquals(new byte[]{0x28, 0}, Arrays.copyOfRange(file, 265, file.length));
        assertFalse(Files.exists(source.resolveSibling("branches.rsx")));
        assertEquals(Integer.valueOf(0x100), programLocation());
        assertEquals(Byte.valueOf((byte) 0x18), compiledBytes().get(0x100));
        assertTrue(mappingsAt(0x105).stream().anyMatch(entry -> "target".equals(entry.text)));
    }

    @Test
    public void eachFormatPublishesTheSamePhysicalBytesAndSourceMappings() throws Exception {
        Path source = folder.newFile("program.asm").toPath();
        Files.writeString(source, "org 0100h\nentry: nop\nret\n");

        for (String extension : List.of("hex", "bin", "tap", "tzx", "rsx")) {
            Path output = source.resolveSibling("program." + extension);

            compiler.compile(source, Optional.of(output));

            assertTrue(extension, Files.isRegularFile(output));
            assertEquals(Integer.valueOf(0x100), programLocation());
            assertEquals(Byte.valueOf((byte) 0x00), compiledBytes().get(0x100));
            assertEquals(Byte.valueOf((byte) 0xc9), compiledBytes().get(0x101));
            assertTrue(mappingsAt(0x100).stream().anyMatch(entry -> "entry".equals(entry.text)));
        }
    }

    @Test
    public void gappedTapeOutputKeepsTheDestinationAndCompilerStateUntouched() throws Exception {
        Path source = folder.newFile("gapped.asm").toPath();
        Files.writeString(source, "org 08000h\nentry: nop\norg 08002h\nret\n");
        Path output = folder.newFile("existing.tap").toPath();
        byte[] original = {42};
        Files.write(output, original);
        List<String> errors = captureErrors();

        assertThrows(CompileException.class, () -> compiler.compile(source, Optional.of(output)));

        assertTrue(errors.toString(), errors.get(0).contains("contiguous program"));
        assertArrayEquals(original, Files.readAllBytes(output));
        assertNull(programLocation());
        assertTrue(mappings().isEmpty());
    }

    @Test
    public void prlRejectsDifferentAssemblyAndLoadAddressesEvenWhenOverwritten() throws Exception {
        Path source = folder.newFile("displaced.asm").toPath();
        Files.writeString(source, "org 0100h\ndisp 0200h\nnop\nent\norg 0100h\nret\n");
        Path output = source.resolveSibling("displaced.rsx");
        List<String> errors = captureErrors();

        assertThrows(CompileException.class, () -> compiler.compile(source, Optional.of(output)));

        assertTrue(errors.toString(), errors.get(0).contains("matching assembly and load addresses"));
        assertFalse(Files.exists(output));
        assertNull(programLocation());
        assertTrue(mappings().isEmpty());
    }

    @Test
    public void prlRejectsAByteThatChangesByMoreThanOnePerPage() throws Exception {
        Path source = folder.newFile("nonlinear.asm").toPath();
        Files.writeString(source, "org 0100h\nentry: db entry >> 7\n");
        Path output = source.resolveSibling("nonlinear.rsx");
        List<String> errors = captureErrors();

        assertThrows(CompileException.class, () -> compiler.compile(source, Optional.of(output)));

        assertTrue(errors.toString(), errors.get(0).contains("cannot be represented by PRL"));
        assertFalse(Files.exists(output));
        assertNull(programLocation());
    }

    private List<String> captureErrors() {
        List<String> errors = new ArrayList<>();
        compiler.addCompilerListener(message -> {
            if (message.getType() == CompilerMessage.Type.ERROR) {
                errors.add(message.getFormattedMessage());
            }
        });
        return errors;
    }
}
