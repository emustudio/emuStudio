/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.ram;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.plugins.compiler.ram.ast.Instruction;
import net.emustudio.programs.RamProgram;
import org.junit.Before;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;

public abstract class AbstractCompilerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    protected CompilerRAM compiler;
    protected CompilerContext<RamProgram> compilerContext;
    protected Optional<CompiledProgram<RamProgram>> publishedProgram = Optional.empty();

    @Before
    public void setUp() {
        ContextPool pool = createMock(ContextPool.class);
        pool.register(eq(0L), anyObject(), eq(CompilerContext.class));
        expectLastCall().andAnswer(() -> {
            compilerContext = getCurrentArgument(1);
            return null;
        });
        replay(pool);

        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(pool).anyTimes();
        replay(applicationApi);
        compiler = new CompilerRAM(0L, applicationApi, PluginSettings.UNAVAILABLE);
        compilerContext.addPublicationListener((program, loadable) -> publishedProgram = Optional.of(program));
    }

    protected Path compile(String content) throws Exception {
        Path sourceFile = folder.newFile().toPath();
        Files.writeString(sourceFile, content);
        Path outputFile = folder.newFile().toPath();

        compiler.compile(sourceFile, Optional.of(outputFile));
        return sourceFile;
    }

    protected CompiledProgram<RamProgram> latestProgram() {
        return publishedProgram.orElseThrow();
    }

    protected RamProgram latestPayload() {
        return latestProgram().getPayload();
    }

    protected void assertProgram(Instruction... program) {
        Map<Integer, Instruction> expected = new HashMap<>();
        for (int i = 0; i < program.length; i++) {
            if (program[i] != null) expected.put(i, program[i]);
        }
        assertEquals(expected, latestPayload().cells);
    }
}
