/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.e2e;

import net.emustudio.cpu.testsuite.memory.ByteMemoryStub;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.compiler.asZ80.AssemblerZ80;
import org.junit.Before;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;

public abstract class AbstractCompilerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    protected AssemblerZ80 compiler;
    protected ByteMemoryStub memoryStub;
    protected MemoryAnnotations annotations;
    protected Integer programLocation;
    private int errorCount;

    @Before
    public void setUp() throws Exception {
        annotations = new MemoryAnnotations();
        memoryStub = new ByteMemoryStub(Numbers.Strategy.LITTLE_ENDIAN);

        ContextPool contextPool = createNiceMock(ContextPool.class);
        expect(contextPool.getMemory(0, Byte.class)).andReturn(memoryStub).anyTimes();
        replay(contextPool);

        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(contextPool);
        expect(applicationApi.getAnnotations()).andAnswer(() -> annotations).anyTimes();
        applicationApi.setProgramLocation(anyInt());
        expectLastCall().andAnswer(() -> {
            programLocation = getCurrentArgument(0);
            return null;
        }).anyTimes();
        replay(applicationApi);

        errorCount = 0;
        compiler = new AssemblerZ80(0L, applicationApi, PluginSettings.UNAVAILABLE);
        compiler.addCompilerListener(message -> {
            if (message.getType() != CompilerMessage.Type.INFO) {
                System.out.println(message);
            }
            if (message.getType() == CompilerMessage.Type.ERROR) {
                errorCount++;
            }
        });
        compiler.initialize();
    }

    protected Path compile(String content) {
        try {
            File sourceFile = folder.newFile();
            Files.write(sourceFile.toPath(), content.getBytes(), StandardOpenOption.WRITE);

            File outputFile = folder.newFile();
            compiler.compile(sourceFile.toPath(), Optional.of(outputFile.toPath()));
            if (errorCount > 0) {
                throw new RuntimeException("Compilation failed with " + errorCount + " errors");
            }
            return outputFile.toPath();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    protected void assertProgram(int... bytes) {
        for (int i = 0; i < bytes.length; i++) {
            assertEquals(
                    String.format("[addr=%x] expected=%x, but was=%x", i, bytes[i], memoryStub.read(i)),
                    (byte) bytes[i], memoryStub.read(i).byteValue()
            );
        }
        for (int i = bytes.length; i < memoryStub.getSize(); i++) {
            assertEquals(
                    String.format("[addr=%x] expected=%x, but was=%x", i, 0, memoryStub.read(i)),
                    0, memoryStub.read(i).byteValue()
            );
        }
    }

    protected void assertProgramWithStart(int startAddress, int... bytes) {
        for (int i = 0; i < bytes.length; i++) {
            assertEquals(
                    String.format("[addr=%x] expected=%x, but was=%x", startAddress + i, bytes[i], memoryStub.read(startAddress + i)),
                    (byte) bytes[i], memoryStub.read(startAddress + i).byteValue()
            );
        }
        for (int i = bytes.length + startAddress; i < memoryStub.getSize(); i++) {
            assertEquals(
                    String.format("[addr=%x] expected=%x, but was=%x", i, 0, memoryStub.read(i)),
                    0, memoryStub.read(i).byteValue()
            );
        }
    }
}
