/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.ssem;

import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.payload.Artifact;
import net.emustudio.emulib.plugin.compiler.payload.ByteBlock;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.application.settings.PluginSettings;
import org.easymock.Capture;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class SSEMCompilerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private SSEMCompiler compiler;
    private CompilerContext<ByteCode> compilerContext;
    protected Optional<CompiledProgram<ByteCode>> publishedProgram = Optional.empty();

    @Before
    public void setUp() {
        Capture<CompilerContext<ByteCode>> registered = newCapture();
        ContextPool pool = createMock(ContextPool.class);
        pool.register(eq(0L), capture(registered), eq(CompilerContext.class));
        replay(pool);
        ApplicationApi applicationApi = createMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(pool).anyTimes();
        replay(applicationApi);

        compiler = new SSEMCompiler(0L, applicationApi, PluginSettings.UNAVAILABLE);
        compilerContext = registered.getValue();
        compilerContext.addPublicationListener((program, loadable) -> publishedProgram = Optional.of(program));
    }

    private Path compile(String content) throws IOException {
        Path sourceFile = Files.writeString(folder.newFile().toPath(), content);
        Path outputFile = folder.newFile().toPath();

        compiler.compile(sourceFile, Optional.of(outputFile));
        return sourceFile;
    }

    private CompiledProgram<ByteCode> compiledProgram() {
        return publishedProgram.orElseThrow();
    }

    private void assertProgram(int... bytes) {
        ByteCode byteCode = compiledProgram().getPayload();
        List<ByteBlock> blocks = byteCode.getBlocks();
        byte[] expected = new byte[bytes.length];
        for (int offset = 0; offset < bytes.length; offset++) {
            expected[offset] = (byte) bytes[offset];
        }
        assertEquals(1, blocks.size());
        assertEquals(0, blocks.get(0).getAddress());
        byte[] actual = blocks.get(0).getData();
        assertEquals(128, actual.length);
        assertArrayEquals(expected, Arrays.copyOf(actual, bytes.length));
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
    public void testSTO() throws Exception {
        compile("00 STO 22\n");
        assertProgram(0x68, 0x6, 0, 0);
    }

    @Test
    public void mapsInstructionsAtWordStartAddressesAcrossCompilations() throws Exception {
        Path source = compile("02 start\n01 NUM 5\n02   STP\n03 BNUM 10\n");

        assertEquals(SourceCodePosition.ColumnUnit.CODE_POINT, compiler.getSourcePositionColumnUnit());
        List<MemoryAnnotations.Entry> mappings = compiledProgram().getSourceMappings();
        assertEquals(1, mappings.size());
        MemoryAnnotations.Entry stop = mappings.get(0);
        assertEquals(8, stop.start);
        assertEquals("source", stop.kind);
        assertEquals(SourceCodePosition.of(3, 5, source.toString()), stop.source);

        compile("00 STP");

        List<MemoryAnnotations.Entry> nextMappings = compiledProgram().getSourceMappings();
        assertEquals(1, nextMappings.size());
        assertEquals(0, nextMappings.get(0).start);
        assertEquals(8, mappings.get(0).start);
    }

    @Test
    public void testLDN() throws Exception {
        compile("00 LDN 29");
        assertProgram(0xB8, 0x2, 0, 0);
    }

    @Test
    public void testSUB() throws Exception {
        compile("00 SUB 30");
        assertProgram(0x78, 0x1, 0, 0);
    }

    @Test
    public void testSTP() throws Exception {
        compile("00 STP");
        assertProgram(0, 0x7, 0, 0);
    }

    @Test
    public void testJMP() throws Exception {
        compile("00 JMP 10");
        // JMP opcode=0, operand=10
        // instruction = reverseBits(10 & 0x1F, 32) | ((0 & 0x07) << 16)
        // reverseBits(10, 32) = reverseBits(01010, 32) = 0x50000000
        assertProgram(0x50, 0, 0, 0);
    }

    @Test
    public void testJPR() throws Exception {
        compile("00 JPR 10");
        // JPR opcode=4, operand=10
        assertProgram(0x50, 0x4, 0, 0);
    }

    @Test
    public void testCMP() throws Exception {
        compile("00 CMP");
        // CMP opcode=3, operand=0
        assertProgram(0, 0x3, 0, 0);
    }

    @Test
    public void testNUM() throws Exception {
        compile("00 NUM 5");
        // NUM writes reverseBits(5, 32)
        // reverseBits(5, 32) = reverseBits(00000101, 32) = 0xA0000000
        assertProgram(0xA0, 0, 0, 0);
    }

    @Test
    public void testBNUM() throws Exception {
        compile("00 BNUM 100");
        // BNUM writes operand directly (not reversed)
        // binary 100 = 4
        assertProgram(0, 0, 0, 4);
    }

    @Test
    public void testStartLine() throws Exception {
        compile("02 start\n00 STP");

        assertEquals(8, compiledProgram().getEntryPoint().orElseThrow());
        assertProgram(0, 0x7, 0, 0);
    }

    @Test
    public void testCreateLexer() {
        assertNotNull(compiler.createLexer());
    }

    @Test
    public void testGetDescription() {
        assertNotNull(compiler.getPluginDescriptor().description());
        assertFalse(compiler.getPluginDescriptor().description().isEmpty());
    }

    @Test
    public void testGetSourceFileTypes() {
        assertFalse(compiler.getSourceFileTypes().isEmpty());
        assertEquals(List.of("ssem"), compiler.getSourceFileTypes().get(0).getExtensions());
    }

    @Test
    public void testCompileWithMultipleInstructions() throws Exception {
        compile("00 LDN 10\n01 SUB 20\n02 STP");
    }

    @Test
    public void testCompileWithComments() throws Exception {
        compile("00 STP -- this is a comment");
        assertProgram(0, 0x7, 0, 0);
    }

    @Test
    public void testCompileWithHexOperand() throws Exception {
        compile("00 LDN 0x1D");
        // LDN opcode=2, operand=0x1D=29
        assertProgram(0xB8, 0x2, 0, 0);
    }

    @Test(expected = Exception.class)
    public void testCompileInvalidSyntax() throws Exception {
        compile("stp");
    }

    @Test(expected = Exception.class)
    public void testCompileDuplicateLine() throws Exception {
        compile("00 STP\n00 LDN 1");
    }

    @Test(expected = Exception.class)
    public void testCompileLineOutOfBounds() throws Exception {
        compile("99 STP");
    }

    @Test(expected = Exception.class)
    public void testCompileOperandOutOfBounds() throws Exception {
        compile("00 LDN 99");
    }

    @Test
    public void standaloneCompilationKeepsTheEntryWordInTheArtifact() throws Exception {
        SSEMCompiler standalone = new SSEMCompiler(0L, ApplicationApi.UNAVAILABLE, PluginSettings.UNAVAILABLE);
        Path source = Files.writeString(folder.newFile("program.ssem").toPath(), "02 start\n00 STP");
        Path output = source.resolveSibling("explicit.bssem");

        standalone.compile(source, Optional.of(output));

        byte[] image = Files.readAllBytes(output);
        assertEquals(132, image.length);
        ByteBuffer words = ByteBuffer.wrap(image);
        assertEquals(2, words.getInt());
        assertEquals(0x00070000, words.getInt());
    }

    @Test
    public void defaultOutputIsPublishedWithTheSsemFormat() throws Exception {
        Path source = Files.writeString(folder.newFile("program.ssem").toPath(), "00 STP\n");

        compiler.compile(source, Optional.empty());

        CompiledProgram<ByteCode> program = compiledProgram();
        assertTrue(program.getEntryPoint().isEmpty());
        List<Artifact> artifacts = program.getArtifacts();
        assertEquals(1, artifacts.size());
        assertEquals(source.resolveSibling("program.bssem"), artifacts.get(0).getPath());
        assertEquals(List.of("bssem"), artifacts.get(0).getFormat().getExtensions());
        assertTrue(Files.isRegularFile(artifacts.get(0).getPath()));
    }
}
