/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.rasp;

import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.Optional;
import java.util.OptionalInt;

import static net.emustudio.programs.RaspOpcodes.*;
import static org.junit.Assert.*;

public class CompilerTest extends AbstractCompilerTest {

    @Test
    public void mapsTheLastInstructionWrittenAtEachOpcodeAddress() throws Exception {
        Path source = compile("org 21\nHALT\norg 20\n    LOAD =2\norg 22\nHALT\norg 22\n  HALT\n");

        var program = latestProgram();
        Map<Integer, SourceCodePosition> mappings = program.getSourceMappings().stream()
                .collect(Collectors.toMap(entry -> entry.start, entry -> entry.source));
        assertEquals(SourceCodePosition.ColumnUnit.CODE_POINT, program.getSourcePositionColumnUnit());
        assertProgram(4, 2, HALT);
        assertEquals(Map.of(20, SourceCodePosition.of(4, 4, source.toString()),
                22, SourceCodePosition.of(8, 2, source.toString())), mappings);
    }

    @Test
    public void testJmpInstruction() throws Exception {
        compile(
                "org 22\n" +
                        "START: jmp HERE\n" +
                        "jmp START\n" +
                        "HERE: halt"
        );

        assertProgram(
                null,
                null,
                15,
                26,
                15,
                22,
                18
        );
    }

    @Test(expected = Exception.class)
    public void testNonExistingLabel() throws Exception {
        compile("jmp hahaha");
    }

    @Test(expected = Exception.class)
    public void testAlreadyDefinedLabel() throws Exception {
        compile("label:\nlabel:");
    }

    @Test
    public void testREAD() throws Exception {
        compile("READ 5");
        assertProgram(READ, 5);
    }

    @Test
    public void testWRITE() throws Exception {
        compile("WRITE =3\nWRITE 4");
        assertProgram(2, 3, 3, 4);
    }

    @Test
    public void testLOAD() throws Exception {
        compile("LOAD =6\nLOAD 7");
        assertProgram(4, 6, 5, 7);
    }

    @Test
    public void testSTORE() throws Exception {
        compile("STORE 111111112");
        assertProgram(6, 111111112);
    }

    @Test
    public void testADD() throws Exception {
        compile("ADD =2\nADD 99");
        assertProgram(7, 2, 8, 99);
    }

    @Test
    public void testSUB() throws Exception {
        compile("SUB =3\nSUB 229");
        assertProgram(9, 3, 10, 229);
    }

    @Test
    public void testMUL() throws Exception {
        compile("MUL =-5\nMUL 229");
        assertProgram(11, -5, 12, 229);
    }

    @Test
    public void testDIV() throws Exception {
        compile("DIV =0\nDIV 229");
        assertProgram(13, 0, 14, 229);
    }

    @Test
    public void testJMP() throws Exception {
        compile("here: JMP here");
        assertProgram(JMP, 20);
    }

    @Test
    public void testJMP_ForwardReference() throws Exception {
        compile("JMP here\nhere:HALT");
        assertProgram(JMP, 22, HALT);
    }

    @Test
    public void testJZ() throws Exception {
        compile("JZ here\nhere:HALT");
        assertProgram(JZ, 22, HALT);
    }

    @Test
    public void testJGTZ() throws Exception {
        compile("JGTZ here\nhere:HALT");
        assertProgram(JGTZ, 22, HALT);
    }

    @Test
    public void testHALT() throws Exception {
        compile("halt");
        assertProgram(HALT);
    }

    @Test(expected = Exception.class)
    public void testNegativeRegistersAreNotSupported() throws Exception {
        compile("STORE -2");
    }

    @Test
    public void testVersionIsKnown() {
        assertNotEquals("(unknown)", compiler.getPluginDescriptor().version());
    }

    @Test
    public void testCopyrightIsKnown() {
        assertNotEquals("(unknown)", compiler.getPluginDescriptor().copyright());
    }

    @Test
    public void testGetDescription() {
        assertNotNull(compiler.getPluginDescriptor().description());
        assertFalse(compiler.getPluginDescriptor().description().isEmpty());
    }

    @Test
    public void testGetSourceFileTypes() {
        assertNotNull(compiler.getSourceFileTypes());
        assertFalse(compiler.getSourceFileTypes().isEmpty());
        assertEquals(List.of("rasp"), compiler.getSourceFileTypes().get(0).getExtensions());
    }

    @Test
    public void testCreateLexer() {
        LexicalAnalyzer lexer = compiler.createLexer();
        assertNotNull(lexer);
    }

    @Test
    public void testHexNumber1() throws Exception {
        compile("READ 0x0A");
        assertProgram(READ, 10);
    }

    @Test
    public void testHexNumber2() throws Exception {
        compile("READ 0Ah");
        assertProgram(READ, 10);
    }

    @Test
    public void testOctalNumber() throws Exception {
        compile("READ 12o");
        assertProgram(READ, 10);
    }

    @Test
    public void testOctalNumberWithQ() throws Exception {
        compile("READ 12q");
        assertProgram(READ, 10);
    }

    @Test
    public void testBinaryNumber() throws Exception {
        compile("READ 1010b");
        assertProgram(READ, 10);
    }

    @Test
    public void testDecimalWithSuffix() throws Exception {
        compile("READ 10d");
        assertProgram(READ, 10);
    }

    @Test
    public void testDecimalWithUpperCaseSuffix() throws Exception {
        compile("READ 10D");
        assertProgram(READ, 10);
    }

    @Test
    public void publishesTypedWordsInputsLabelAndEntryPoint() throws Exception {
        String source = "<INPUT> 1 2 3\norg 30\nstart: HALT";

        compile(source);

        assertEquals(Map.of(30, HALT), latestPayload().cells);
        assertEquals(List.of(1, 2, 3), latestPayload().inputs);
        assertEquals("START", latestPayload().labels.get(30));
        assertEquals(OptionalInt.of(30), latestProgram().getEntryPoint());
    }

    @Test
    public void testInputDirectiveWithHexValues() throws Exception {
        compile("<INPUT> 0xA 0xB\nHALT");
        assertProgram(HALT);
    }

    @Test
    public void testComment() throws Exception {
        compile("; this is a comment\nHALT");
        assertProgram(HALT);
    }

    @Test
    public void testCommentWithHash() throws Exception {
        compile("# this is also a comment\nHALT");
        assertProgram(HALT);
    }

    @Test
    public void testEmptyProgram() throws Exception {
        compile("");
    }

    @Test
    public void testMultipleInstructions() throws Exception {
        compile("READ 1\nWRITE =2\nHALT");
        assertProgram(READ, 1, 2, 2, HALT);
    }

    @Test
    public void testLabelOnSameLineAsInstruction() throws Exception {
        compile("start: READ 1\nHALT");
        assertProgram(READ, 1, HALT);
    }

    @Test(expected = Exception.class)
    public void testSyntaxError() throws Exception {
        compile("INVALID_INSTRUCTION 5");
    }

    @Test(expected = Exception.class)
    public void testNegativeRegisterInRead() throws Exception {
        compile("READ -1");
    }

    @Test(expected = Exception.class)
    public void testNegativeRegisterInLoad() throws Exception {
        compile("LOAD -1");
    }

    @Test(expected = Exception.class)
    public void testNegativeRegisterInAdd() throws Exception {
        compile("ADD -1");
    }

    @Test(expected = Exception.class)
    public void testNegativeRegisterInWrite() throws Exception {
        compile("WRITE -1");
    }

    @Test(expected = Exception.class)
    public void testNegativeRegisterInSub() throws Exception {
        compile("SUB -1");
    }

    @Test(expected = Exception.class)
    public void testNegativeRegisterInMul() throws Exception {
        compile("MUL -1");
    }

    @Test(expected = Exception.class)
    public void testNegativeRegisterInDiv() throws Exception {
        compile("DIV -1");
    }

    @Test
    public void testNegativeConstantInLoadIsAllowed() throws Exception {
        compile("LOAD =-5");
        assertProgram(4, -5);
    }

    @Test
    public void testNegativeConstantInAddIsAllowed() throws Exception {
        compile("ADD =-3");
        assertProgram(7, -3);
    }

    @Test
    public void testCompileWithoutSpecifyingOutput() throws Exception {
        File sourceFile = folder.newFile("test-rasp.rasp");
        Files.writeString(sourceFile.toPath(), "HALT");

        compiler.compile(sourceFile.toPath(), Optional.empty());

        assertTrue(sourceFile.getParentFile().toPath().resolve("test-rasp.brasp").toFile().exists());
    }

    @Test
    public void createsAnArtifactWithoutAnApplicationContext() throws Exception {
        CompilerRASP standalone = new CompilerRASP(0L, ApplicationApi.UNAVAILABLE, PluginSettings.UNAVAILABLE);
        Path source = folder.newFile("standalone.rasp").toPath();
        Path output = folder.newFile().toPath();
        Files.writeString(source, "HALT");

        standalone.compile(source, Optional.of(output));

        assertTrue(Files.size(output) > 0);
    }

    @Test
    public void testOrgDirective() throws Exception {
        compile("org 30\nHALT");
        // HALT should be at address 30, so relative to memStart=20, it's at offset 10
        assertEquals(Integer.valueOf(HALT), latestPayload().cells.get(30));
    }

    @Test
    public void testInputDirectiveWithBinaryValues() throws Exception {
        compile("<INPUT> 1010b 11b\nHALT");
        assertProgram(HALT);
    }

    @Test
    public void testInputDirectiveWithOctalValues() throws Exception {
        compile("<INPUT> 12o 7q\nHALT");
        assertProgram(HALT);
    }

    @Test
    public void testConstantHexInWrite() throws Exception {
        compile("WRITE =0xA");
        assertProgram(2, 10);
    }

    @Test
    public void testConstantHexInSub() throws Exception {
        compile("SUB =0xF");
        assertProgram(9, 15);
    }

    @Test
    public void testConstantHexInDiv() throws Exception {
        compile("DIV =0x2");
        assertProgram(13, 2);
    }

    @Test
    public void testConstantHexInMul() throws Exception {
        compile("MUL =0x3");
        assertProgram(11, 3);
    }
}
