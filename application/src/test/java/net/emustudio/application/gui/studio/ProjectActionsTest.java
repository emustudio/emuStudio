/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.studio;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.editor.TabbedEditor;
import net.emustudio.application.project.Project;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.swing.SwingDisplay;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.ui.Dialogs;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.Container;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class ProjectActionsTest extends AbstractSwingTest {
    private final static List<FileType> SOURCES = List.of(new FileType("Assembler", "asm"));

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private final Dialogs dialogs = mock(Dialogs.class);
    private final AppSettings settings = new AppSettings(Config.inMemory(), RunMode.GUI);
    private final List<CompilerListener> listeners = new ArrayList<>();
    private final List<Path> compiled = new ArrayList<>();
    private final List<List<Path>> searched = new ArrayList<>();
    private final List<CompilerMessage> messages = new ArrayList<>();
    private TabbedEditor editor;
    private ProjectActions projects;
    private EditorPanel panel;

    @Before
    public void setUp() {
        Compiler compiler = mock(Compiler.class);
        when(compiler.getSourceFileTypes()).thenReturn(SOURCES);
        when(compiler.getOutputFileTypes()).thenReturn(List.of(new FileType("Intel HEX", "hex")));
        doAnswer(call -> listeners.add(call.getArgument(0))).when(compiler).addCompilerListener(any());
        doAnswer(call -> listeners.remove(call.<CompilerListener>getArgument(0))).when(compiler).removeCompilerListener(any());
        when(compiler.compile(any(), any(), anyList())).thenAnswer(call -> {
            compiled.add(call.getArgument(0));
            searched.add(call.getArgument(2));
            messages.forEach(message -> List.copyOf(listeners).forEach(listener -> listener.onMessage(message)));
            return messages.isEmpty();
        });
        VirtualComputer computer = mock(VirtualComputer.class);
        when(computer.getCompiler()).thenReturn(Optional.of(compiler));

        panel = onEdt(() -> {
            editor = new TabbedEditor(dialogs, compiler);
            projects = new ProjectActions(dialogs, settings, editor, SOURCES);
            return new EditorPanel(dialogs, new PluginWindows(new SwingDisplay()), editor, computer,
                    new ProgramLoaders(mock(EmulationController.class)), projects);
        });
    }

    @After
    public void tearDown() {
        if (panel != null) {
            runOnEdt(panel::dispose);
        }
    }

    @Test
    public void closingProjectClosesTabsInsideItsFolderHoweverTheyWereOpened() throws Exception {
        Path folder = temp.newFolder("game").toPath();
        Path inside = file(folder.resolve("src/main.asm"), "nop");
        Path outside = file(temp.getRoot().toPath().resolve("other/x.asm"), "hlt");
        Path sibling = file(temp.getRoot().toPath().resolve("game2/y.asm"), "hlt");
        Project project = Project.create(folder);
        runOnEdt(() -> {
            assertTrue(editor.openFile(inside));
            assertTrue(editor.openFile(outside));
            assertTrue(editor.openFile(sibling));
            editor.newFile();
            assertTrue(projects.open(project));
        });
        assertEquals(Optional.of(folder.resolve(Project.FILE_NAME)), settings.getLastProject());

        assertTrue(onEdt(projects::close));

        assertEquals(List.of("x.asm", "y.asm", "Untitled"), tabTitles());
        assertTrue(projects.getProject().isEmpty());
        assertEquals(Optional.empty(), settings.getLastProject());
    }

    @Test
    public void cancellingSaveKeepsProjectAndAllItsTabs() throws Exception {
        Path folder = temp.newFolder("game").toPath();
        Path first = file(folder.resolve("a.asm"), "nop");
        Path second = file(folder.resolve("b.asm"), "nop");
        when(dialogs.ask(anyString(), anyString())).thenReturn(Dialogs.Answer.CANCEL);
        Project project = Project.create(folder);
        runOnEdt(() -> {
            assertTrue(projects.open(project));
            assertTrue(editor.openFile(first));
            assertTrue(editor.openFile(second));
        });
        typeInto(first);

        assertFalse(onEdt(projects::close));

        assertEquals(List.of("a.asm*", "b.asm"), tabTitles());
        assertEquals(folder, projects.getProject().orElseThrow().getFolder());
        assertEquals(Optional.of(folder.resolve(Project.FILE_NAME)), settings.getLastProject());
    }

    @Test
    public void openingAnotherProjectClosesTabsOfTheFirstOneAndOpensItsMain() throws Exception {
        Path first = temp.newFolder("first").toPath();
        Path second = temp.newFolder("second").toPath();
        Path firstFile = file(first.resolve("a.asm"), "nop");
        Path secondMain = file(second.resolve("src/main.asm"), "nop");
        Files.writeString(second.resolve(Project.FILE_NAME), "main = \"src/main.asm\"\n");
        Project firstProject = Project.create(first);
        Project secondProject = Project.open(second.resolve(Project.FILE_NAME));
        runOnEdt(() -> {
            assertTrue(projects.open(firstProject));
            assertTrue(editor.openFile(firstFile));
            assertTrue(projects.open(secondProject));
        });

        assertEquals(List.of("main.asm"), tabTitles());
        assertEquals(secondMain, editor.getCurrentFile().map(File::toPath).orElseThrow());
        assertEquals(second, projects.getProject().orElseThrow().getFolder());
        assertEquals(List.of(second, settingsStdlib()), projects.searchFolders());
    }

    @Test
    public void lastProjectIsReopenedOnlyIfItIsValidAndTheUserWantsIt() throws Exception {
        Path folder = temp.newFolder("game").toPath();
        Project.create(folder);
        settings.setLastProject(folder.resolve(Project.FILE_NAME));
        settings.setLastProjectReopened(false);
        runOnEdt(projects::reopenLastProject);
        assertTrue(projects.getProject().isEmpty());

        settings.setLastProjectReopened(true);
        Files.writeString(folder.resolve(Project.FILE_NAME), "main = 1\n");
        runOnEdt(projects::reopenLastProject);
        assertTrue(projects.getProject().isEmpty());

        Files.writeString(folder.resolve(Project.FILE_NAME), "name = \"Game\"\n");
        runOnEdt(projects::reopenLastProject);
        assertEquals("Game", projects.getProject().orElseThrow().getName());
    }

    @Test
    public void compileUsesMainWhenAnotherTabIsActiveAndSavesOnlyFilesWithPath() throws Exception {
        Path folder = temp.newFolder("game").toPath();
        Path main = file(folder.resolve("src/main.asm"), "nop");
        Path other = file(folder.resolve("lib/io.inc"), "nop");
        Files.writeString(folder.resolve(Project.FILE_NAME), "main = \"src/main.asm\"\n");
        Project project = Project.open(folder.resolve(Project.FILE_NAME));
        runOnEdt(() -> assertTrue(projects.open(project)));
        typeInto(other);
        runOnEdt(editor::newFile);
        typeIntoActiveTab(); // the active tab is untitled and changed

        compile();

        assertEquals(List.of(main), compiled);
        assertEquals(List.of(List.of(folder, settingsStdlib())), searched);
        assertEquals("nop\nx", Files.readString(other));
        verify(dialogs, never()).saveFile(anyString(), any(), anyList());
        assertEquals("Save & Compile src/main.asm", panel.compile.getValue(Action.SHORT_DESCRIPTION));
    }

    @Test
    public void compileAsksForMissingMainAndStoresIt() throws Exception {
        Path folder = temp.newFolder("game").toPath();
        Path chosen = file(folder.resolve("src/start.asm"), "nop");
        when(dialogs.openFile(anyString(), eq(folder), eq(SOURCES))).thenReturn(Optional.of(chosen));
        Project project = Project.create(folder);
        runOnEdt(() -> assertTrue(projects.open(project)));

        compile();

        assertEquals(List.of(chosen), compiled);
        assertEquals(Optional.of(chosen), Project.open(folder.resolve(Project.FILE_NAME)).getMain());
        assertEquals("Save & Compile src/start.asm", panel.compile.getValue(Action.SHORT_DESCRIPTION));
    }

    @Test
    public void compileUsesMainFromTheProjectFileEditedAfterOpening() throws Exception {
        Path folder = temp.newFolder("game").toPath();
        file(folder.resolve("old.asm"), "nop");
        Path main = file(folder.resolve("new.asm"), "nop");
        Path projectFile = file(folder.resolve(Project.FILE_NAME), "main = \"old.asm\"\n");
        Project project = Project.open(projectFile);
        runOnEdt(() -> assertTrue(projects.open(project)));

        Files.writeString(projectFile, "main = \"new.asm\"\n");
        compile();

        assertEquals(List.of(main), compiled);
        assertEquals("Save & Compile new.asm", panel.compile.getValue(Action.SHORT_DESCRIPTION));

        Files.writeString(projectFile, "main = \n");
        compile();

        assertEquals(List.of(main), compiled);
        verify(dialogs).showError(contains("not valid TOML"), anyString());
    }

    @Test
    public void failedCompilationOpensTheFileWithTheFirstError() throws Exception {
        Path main = file(temp.getRoot().toPath().resolve("main.asm"), "include \"io.inc\"\n");
        Path include = file(temp.getRoot().toPath().resolve("io.inc"), "nop\nbad\n");
        messages.add(new CompilerMessage(CompilerMessage.Type.ERROR, "bad", new SourceCodePosition(include, 2, 1)));
        messages.add(new CompilerMessage(CompilerMessage.Type.ERROR, "worse", new SourceCodePosition(main, 1, 0)));
        runOnEdt(() -> assertTrue(editor.openFile(main)));

        compile();

        assertEquals(List.of(main), compiled);
        assertEquals(List.of(List.of(settingsStdlib())), searched);
        assertEquals(include, editor.getCurrentFile().map(File::toPath).orElseThrow());
        assertEquals(new SourceCodePosition(include, 2, 1), onEdt(() -> editor.currentSourcePosition().orElseThrow()));
    }

    private void compile() {
        runOnEdt(() -> panel.compile.actionPerformed(null));
    }

    private static Path settingsStdlib() {
        return ConfigFiles.getStandardLibraryPath();
    }

    private void typeInto(Path file) {
        runOnEdt(() -> assertTrue(editor.openFile(file)));
        typeIntoActiveTab();
    }

    private void typeIntoActiveTab() {
        runOnEdt(() -> {
            Container tab = (Container) ((JTabbedPane) editor.getView()).getSelectedComponent();
            findComponent(tab, JTextArea.class, area -> true).append("\nx");
        });
    }

    private List<String> tabTitles() {
        return onEdt(() -> {
            JTabbedPane tabs = (JTabbedPane) editor.getView();
            List<String> titles = new ArrayList<>();
            for (int i = 0; i < tabs.getTabCount(); i++) {
                titles.add(tabs.getTitleAt(i));
            }
            return titles;
        });
    }

    private static Path file(Path path, String text) throws IOException {
        Files.createDirectories(path.getParent());
        return Files.writeString(path, text);
    }
}
