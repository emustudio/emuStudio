/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.brainduck;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import org.junit.Test;

import java.nio.file.Path;
import java.util.Optional;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class InstructionTest extends AbstractCompilerTest {

    @Test
    public void testVersionIsKnown() {
        assertNotEquals("(unknown)", compiler.getPluginDescriptor().version());
    }

    @Test
    public void testCopyrightIsKnown() {
        assertNotEquals("(unknown)", compiler.getPluginDescriptor().copyright());
    }

    @Test
    public void testCompile() throws Exception {
        compile(
                ";><+-.,[]"
        );

        assertProgram(
                0, 1, 2, 3, 4, 5, 6, 7, 8
        );
    }

    @Test
    public void mapsEveryInstructionByteToItsOwnSourceColumn() throws Exception {
        Path source = compile("Description + ignored\n  >+\n  .;\n");

        assertEquals(SourceCodePosition.ColumnUnit.CODE_POINT, compiler.getSourcePositionColumnUnit());
        assertProgram(1, 3, 5, 0);
        assertEquals(4, compiledProgram().getSourceMappings().size());
        assertEquals("source", mappingsAt(1).get(0).kind);
        assertEquals(SourceCodePosition.of(2, 3, source.toString()), mappingsAt(1).get(0).source);
        assertEquals(SourceCodePosition.of(3, 2, source.toString()), mappingsAt(2).get(0).source);

        compile(";");

        assertTrue(mappingsAt(1).isEmpty());
    }

    @Test
    public void testCompileProgramWithComments() throws Exception {
        compile(
                "Code:   Pseudo code:\n" +
                        ">>      Move the pointer to cell2\n" +
                        "[-]     Set cell2 to 0 \n" +
                        "<<      Move the pointer back to cell0\n" +
                        "[       While cell0 is not 0\n" +
                        "  -       Subtract 1 from cell0\n" +
                        "  >>      Move the pointer to cell2\n" +
                        "  +       Add 1 to cell2\n" +
                        "  <<      Move the pointer back to cell0\n" +
                        "]       End while"
        );

        assertProgram(
                1, 1, 7, 4, 8, 2, 2, 7, 4, 1, 1, 3, 2, 2, 8
        );
    }

    @Test
    public void commentOnlyProgramPublishesNoInstructionBytes() throws Exception {
        compile("So this is the comment and program >>\n");

        CompiledProgram<ByteCode> program = compiledProgram();
        ByteCode byteCode = program.getPayload();
        assertTrue(byteCode.getBlocks().isEmpty());
        assertTrue(program.getEntryPoint().isEmpty());
    }

    @Test
    public void testCompileEmptyEol() throws Exception {
        compile(
                ";\n>"
        );

        assertProgram(
                0, 1
        );
    }

    @Test
    public void failedCompilationWithdrawsThePriorReplacementImage() throws Exception {
        compile(">>");
        CompiledProgram<ByteCode> original = compiledProgram();
        Path missing = folder.getRoot().toPath().resolve("missing.b");

        assertThrows(CompileException.class, () -> compiler.compile(missing, Optional.empty()));

        assertTrue(compilerContext.getPublishedProgram().isEmpty());
        ByteCode byteCode = original.getPayload();
        assertTrue(byteCode.replacesMemory());
        assertArrayEquals(new byte[]{1, 1}, byteCode.getBlocks().get(0).getData());
    }
}
