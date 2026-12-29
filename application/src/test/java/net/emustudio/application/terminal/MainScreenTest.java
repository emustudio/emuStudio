/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.terminal;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.cmdline.Utils;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.debugging.DebuggerState;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.ui.ExtendedDialogs;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.ui.AbstractContainer;
import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.ButtonWidget;
import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.EditorText;
import net.emustudio.application.ui.EditorWidget;
import net.emustudio.application.ui.LabelWidget;
import net.emustudio.application.ui.ListBoxWidget;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.SectionWidget;
import net.emustudio.application.ui.SplitWidget;
import net.emustudio.application.ui.TableWidget;
import net.emustudio.application.ui.TabsWidget;
import net.emustudio.application.ui.TextFieldWidget;
import net.emustudio.application.ui.ToolbarWidget;
import net.emustudio.application.ui.WindowWidget;
import net.emustudio.application.virtualcomputer.TestPlugins;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.Style;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class MainScreenTest {
    private static final long TIMEOUT_MILLIS = 10_000;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final StubDisplay display = new StubDisplay();
    private final PluginWindows windows = new PluginWindows(display);
    private final ExtendedDialogs dialogs = mock(ExtendedDialogs.class);
    private final AppSettings appSettings = new AppSettings(Config.inMemory(), RunMode.GUI);
    private final EmulationController controller = new EmulationController();
    private final AnnotationStore annotations = new AnnotationStore();
    private final DebuggingImpl debugging = new DebuggingImpl(annotations);
    private final ProgramLoaders programLoaders = new ProgramLoaders(controller);
    private ComputerConfig config;
    private VirtualComputer computer;
    private MainScreen screen;
    private WindowWidget window;

    @Before
    public void setUp() throws Exception {
        config = TestPlugins.computer(folder.getRoot().toPath());
        computer = Utils.loadComputer(
                appSettings, config, dialogs, controller, annotations, debugging, programLoaders, windows
        );
    }

    @After
    public void tearDown() {
        if (screen != null) {
            screen.dispose();
        }
        controller.close();
        computer.close();
        config.close();
    }

    @Test
    public void testCompiledProgramIsLoadedToMemoryAndShownInTheListing() throws Exception {
        build(Optional.of(source("mvi a, 2ah", "hlt")));
        assertEquals("Program", tabs().getTabs().get(tabs().getSelected()).getTitle());

        compileAndLoad();

        await(() -> {
            int row = listingRowOf("mvi a, ");
            return row >= 0 && row + 1 < listing().getRowCount()
                    && "hlt".equals(listing().getCell(row + 1, instructionColumn()).getText());
        });
        verifyNoInteractions(dialogs);
    }

    @Test
    public void testStepMovesTheCurrentInstructionAndMarksChangedWatches() throws Exception {
        build(Optional.of(source("mvi a, 2ah", "hlt")));
        compileAndLoad();
        TextFieldWidget expression = find(section("Watches"), TextFieldWidget.class).get(0);
        expression.userEdited("dec(a)");
        expression.userEnter();
        TableWidget watches = find(section("Watches"), TableWidget.class).get(0);
        await(() -> watches.getRowCount() == 1 && "0".equals(watches.getCell(0, 1).getText()));
        assertEquals("", expression.getText());
        await(() -> currentInstruction().startsWith("mvi a, "));

        button("Step").userPressed();

        await(() -> "42".equals(watches.getCell(0, 1).getText()) && currentInstruction().equals("hlt"));
        // The CPU reports its new state sooner than the controller reports that the emulation stopped
        await(() -> watches.getCell(0, 1).getStyle().contains(Style.BOLD));
        assertTrue(button("Step").isEnabled());
    }

    @Test
    public void testCompileAndLoadKeysWorkOnTheDebuggerTab() throws Exception {
        build(Optional.of(source("mvi a, 2ah", "hlt")));
        ListBoxWidget<?> messages = find(tabs().getTabs().get(1).getPanel(), ListBoxWidget.class).get(0);
        tabs().userSelected(0);
        assertFalse(press(Key.of(Key.Code.F3).withShift()));

        assertTrue(press(Key.of(Key.Code.F3)));
        assertEquals(1, tabs().getSelected());
        assertTrue(button("Load").isEnabled());

        tabs().userSelected(0);
        assertTrue(press(Key.of(Key.Code.F3).withShift()));
        assertEquals(1, tabs().getSelected());
        await(() -> formatted(messages).contains("Loaded to memory. The next reset starts the program at 0x0000."));
        assertFalse(press(Key.of(Key.Code.F5)));
    }

    @Test
    public void testOpeningTheBreakpointColumnTogglesTheBreakpoint() {
        build(Optional.empty());
        TableWidget listing = listing();
        await(() -> currentRow() >= 0);
        int row = currentRow();

        listing.userOpened(row, 0);
        await(() -> "*".equals(listing.getCell(row, 0).getText()));
        assertTrue(annotations.contains(0, Annotations.Kind.BREAKPOINT));

        listing.userOpened(row, 0);
        await(() -> "".equals(listing.getCell(row, 0).getText()));
        assertFalse(annotations.contains(0, Annotations.Kind.BREAKPOINT));
    }

    @Test
    public void testRunAndPauseSwitchTheMachineControl() throws Exception {
        build(Optional.of(source("jmp 0")));
        compileAndLoad();
        LabelWidget state = find(toolbar(), LabelWidget.class).get(0);

        button("Run").userPressed();
        await(() -> button("Pause").isEnabled() && !button("Run").isEnabled() && listing().getRowCount() == 0);
        assertEquals(CPU.RunState.STATE_RUNNING.toString(), state.getText());
        assertFalse(button("Step").isEnabled());

        button("Pause").userPressed();
        await(() -> button("Run").isEnabled() && !button("Pause").isEnabled() && currentRow() >= 0);
        assertEquals(CPU.RunState.STATE_STOPPED_BREAK.toString(), state.getText());
    }

    @Test
    public void testOpeningAPluginShowsItsWindow() {
        build(Optional.empty());
        ListBoxWidget<?> plugins = find(section("Plugin windows"), ListBoxWidget.class).get(0);
        assertEquals(List.of("Byte memory", "MITS 88-SIO"), formatted(plugins));

        plugins.userOpened(1);

        assertEquals(List.of("MITS 88-SIO"),
                display.shown.stream().map(WindowWidget::getTitle).collect(Collectors.toList()));
    }

    @Test
    public void testCompilingSavesTheEditedText() throws Exception {
        Path file = source("mvi a, 2ah", "hlt");
        build(Optional.of(file));
        editor().insert("nop\n");
        assertTrue(editor().isDirty());

        compileAndLoad();

        assertFalse(editor().isDirty());
        assertEquals("nop", Files.readAllLines(file).get(0));
        await(() -> listingRowOf("nop") >= 0);
        verifyNoInteractions(dialogs);
    }

    @Test
    public void testCompilingReadsAFileChangedByAnotherProgram() throws Exception {
        Path file = source("hlt");
        build(Optional.of(file));
        source("nop", "hlt");
        changeTime(file);

        button("Compile").userPressed();

        assertEquals("nop", editor().getLine(0));
        assertTrue(button("Load").isEnabled());
    }

    @Test
    public void testSavingAsksBeforeItOverwritesAFileChangedByAnotherProgram() throws Exception {
        Path file = source("hlt");
        build(Optional.of(file));
        editor().insert("nop\n");
        source("other");
        changeTime(file);
        when(dialogs.ask(anyString(), anyString())).thenReturn(Dialogs.Answer.NO, Dialogs.Answer.YES);

        button("Save").userPressed();
        assertEquals(List.of("other"), Files.readAllLines(file));
        assertTrue(editor().isDirty());

        button("Save").userPressed();
        assertEquals(List.of("nop", "hlt"), Files.readAllLines(file));
        assertFalse(editor().isDirty());
    }

    @Test
    public void testFirstErrorIsShownInTheText() throws Exception {
        build(Optional.of(source("hlt", " mvi a, unknown1", " mvi a, unknown2")));

        button("Compile").userPressed();

        assertEquals(1, editor().getCaret().getLine());
        assertFalse(button("Load").isEnabled());
        ListBoxWidget<?> messages = messages();
        int selected = messages.getItems().indexOf(messages.getSelected().orElseThrow());
        assertTrue(formatted(messages).get(selected).contains("unknown1"));

        editor().moveTo(new EditorText.Position(0, 0), false);
        messages.userOpened(selected);
        assertEquals(1, editor().getCaret().getLine());
    }

    @Test
    public void testUntitledTextIsSavedToAChosenFileInUtf8() throws Exception {
        build(Optional.empty());
        editor().insert("; č\n");
        button("Compile").userPressed();
        assertTrue(editor().isDirty());

        Path file = folder.getRoot().toPath().resolve("new.asm");
        when(dialogs.saveFile(anyString(), any(), any())).thenReturn(Optional.of(file));
        button("Save as").userPressed();
        assertEquals(List.of("; č"), Files.readAllLines(file));
        assertFalse(editor().isDirty());
    }

    @Test
    public void testFileInAnotherEncodingIsKept() throws Exception {
        Path file = folder.getRoot().toPath().resolve("latin.asm");
        Files.write(file, new byte[]{';', (byte) 0xE9});
        build(Optional.of(file));
        assertEquals(";é", editor().getLine(0));

        editor().insert(";");
        button("Save").userPressed();

        assertArrayEquals(new byte[]{';', ';', (byte) 0xE9}, Files.readAllBytes(file));
    }

    @Test
    public void testSavingKeepsTheSameFile() throws Exception {
        Path file = source("hlt");
        // The link sees the new content only if the file was not replaced; a new file would lose the owner and ACL
        Path sameFile = Files.createLink(file.resolveSibling("same"), file);
        build(Optional.of(file));

        editor().insert("nop ");
        button("Save").userPressed();

        assertEquals(List.of("nop hlt"), Files.readAllLines(sameFile));
    }

    @Test
    public void testShorterContentLeavesNothingFromTheOriginal() throws Exception {
        Path file = source("mvi a, 5");

        try (SeekableByteChannel channel = Files.newByteChannel(file, READ, WRITE)) {
            SourceEditor.overwrite(channel, "hlt".getBytes(UTF_8));
        }

        assertEquals("hlt", Files.readString(file));
    }

    @Test
    public void testOriginalContentIsPutBackWhenDiskGetsFull() throws Exception {
        Path file = source("hlt");
        byte[] original = Files.readAllBytes(file);

        try (SeekableByteChannel channel = new FullDiskChannel(Files.newByteChannel(file, READ, WRITE), 6)) {
            assertThrows(IOException.class, () -> SourceEditor.overwrite(channel, "nop\nnop\nnop".getBytes(UTF_8)));
        }

        assertArrayEquals(original, Files.readAllBytes(file));
    }

    @Test
    public void testSavingKeepsSymbolicLinkAndPermissions() throws Exception {
        Path file = source("hlt");
        assumeTrue(Files.getFileStore(file).supportsFileAttributeView("posix"));
        Set<PosixFilePermission> permissions = PosixFilePermissions.fromString("rwx------");
        Files.setPosixFilePermissions(file, permissions);
        Path link = Files.createSymbolicLink(file.resolveSibling("link.asm"), file);
        build(Optional.of(link));

        editor().insert("nop ");
        button("Save").userPressed();

        assertTrue(Files.isSymbolicLink(link));
        assertEquals(List.of("nop hlt"), Files.readAllLines(file));
        assertEquals(permissions, Files.getPosixFilePermissions(file));
    }

    @Test
    public void testReadOnlyFileIsNotReplaced() throws Exception {
        Path file = source("hlt");
        byte[] original = Files.readAllBytes(file);
        assumeTrue(file.toFile().setReadOnly() && !Files.isWritable(file));
        build(Optional.of(file));

        editor().insert("nop ");
        button("Save").userPressed();

        assertArrayEquals(original, Files.readAllBytes(file));
        verify(dialogs).showError(contains("Could not save the file"), anyString());
    }

    @Test
    public void testQuitAsksWhenTheTextIsNotSaved() {
        build(Optional.empty());
        window.show();
        editor().insert("a");
        when(dialogs.ask(anyString(), anyString())).thenReturn(Dialogs.Answer.CANCEL, Dialogs.Answer.NO);

        button("Quit").userPressed();
        assertTrue(window.isOpen());

        button("Quit").userPressed();
        assertFalse(window.isOpen());
    }

    @Test
    public void testApplicationWindowsAreShown() {
        build(Optional.empty());
        for (String button : List.of("Breakpoints", "Symbols", "Settings", "Computer")) {
            display.shown.clear();
            button(button).userPressed();
            assertEquals(button, 1, display.shown.size());
        }
        button("About").userPressed();
        verify(dialogs).showInfo(contains("emuStudio"), anyString());
    }

    @Test
    public void testFrequencyChangesTheCpu() {
        build(Optional.empty());
        CPUContext cpu = computer.findContext(computer.getCPU().orElseThrow(), CPUContext.class).orElseThrow();
        TextFieldWidget frequency = find(section("CPU"), TextFieldWidget.class).get(0);

        frequency.userEdited("3 MHz");
        frequency.userEnter();

        assertEquals(3000, cpu.getTargetFrequencyKHz(), 0);
    }

    @Test
    public void testQuitClosesTheWindow() {
        build(Optional.empty());
        window.show();
        assertTrue(window.isOpen());

        button("Quit").userPressed();

        assertFalse(window.isOpen());
        screen.dispose();
        screen.dispose();
    }

    private void build(Optional<Path> inputFile) {
        screen = new MainScreen(
                computer, controller, annotations, debugging,
                DebuggerState.open(ConfigFiles.getDebuggerStatePath(config), annotations, 0, true),
                programLoaders, appSettings, dialogs, windows, Runnable::run, inputFile
        );
        window = (WindowWidget) windows.window("emuStudio");
        screen.build(window);
        await(() -> button("Reset").isEnabled() && button("Step").isEnabled());
    }

    private EditorText editor() {
        return find(window, EditorWidget.class).get(0).getText();
    }

    private ListBoxWidget<?> messages() {
        return find(tabs().getTabs().get(1).getPanel(), ListBoxWidget.class).get(0);
    }

    private static void changeTime(Path file) throws IOException {
        Files.setLastModifiedTime(file, FileTime.fromMillis(Files.getLastModifiedTime(file).toMillis() + 5000));
    }

    private boolean press(Key key) {
        return window.userKey(new KeyEvent(key, KeyEvent.NO_CHARACTER, true));
    }

    private void compileAndLoad() {
        button("Compile").userPressed();
        ListBoxWidget<?> messages = find(tabs().getTabs().get(1).getPanel(), ListBoxWidget.class).get(0);
        assertTrue(button("Load").isEnabled());
        button("Load").userPressed();
        await(() -> formatted(messages).contains("Loaded to memory. The next reset starts the program at 0x0000."));
        controller.reset().join();
    }

    private Path source(String... lines) throws IOException {
        Path file = folder.getRoot().toPath().resolve("program.asm");
        Files.write(file, List.of(lines));
        return file;
    }

    private ButtonWidget button(String text) {
        return find(window, ButtonWidget.class).stream()
                .filter(b -> b.getText().equals(text))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No button " + text));
    }

    private ToolbarWidget toolbar() {
        return find(window, ToolbarWidget.class).get(0);
    }

    private TabsWidget tabs() {
        return find(window, TabsWidget.class).get(0);
    }

    private TableWidget listing() {
        return find(tabs().getTabs().get(0).getPanel(), TableWidget.class).get(0);
    }

    private SectionWidget section(String title) {
        return find(window, SectionWidget.class).stream()
                .filter(s -> s.getTitle().equals(title))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No section " + title));
    }

    private int currentRow() {
        TableWidget listing = listing();
        return IntStream.range(0, listing.getRowCount())
                .filter(row -> listing.getCell(row, 1).getStyle().contains(Style.HIGHLIGHT))
                .findFirst()
                .orElse(-1);
    }

    private String currentInstruction() {
        int row = currentRow();
        return (row < 0) ? "" : listing().getCell(row, instructionColumn()).getText();
    }

    private int listingRowOf(String instructionPrefix) {
        TableWidget listing = listing();
        int column = instructionColumn();
        return IntStream.range(0, listing.getRowCount())
                .filter(row -> listing.getCell(row, column).getText().startsWith(instructionPrefix))
                .findFirst()
                .orElse(-1);
    }

    private int instructionColumn() {
        TableWidget listing = listing();
        return IntStream.range(0, listing.getColumns().size())
                .filter(column -> listing.getColumns().get(column).getName().equals("Instruction"))
                .findFirst()
                .orElseThrow();
    }

    private static <T> List<String> formatted(ListBoxWidget<T> list) {
        return list.getItems().stream().map(list::format).collect(Collectors.toList());
    }

    private static <T> List<T> find(AbstractWidget<?> root, Class<T> type) {
        List<T> found = new ArrayList<>();
        collect(root, type, found);
        return found;
    }

    private static <T> void collect(Object widget, Class<T> type, List<T> found) {
        if (type.isInstance(widget)) {
            found.add(type.cast(widget));
        }
        if (widget instanceof AbstractContainer) {
            ((AbstractContainer<?>) widget).getChildren().forEach(child -> collect(child, type, found));
        } else if (widget instanceof ToolbarWidget) {
            ((ToolbarWidget) widget).getItems().forEach(item -> collect(item, type, found));
        } else if (widget instanceof SplitWidget) {
            collect(((SplitWidget) widget).getFirst(), type, found);
            collect(((SplitWidget) widget).getSecond(), type, found);
        } else if (widget instanceof TabsWidget) {
            ((TabsWidget) widget).getTabs().forEach(tab -> collect(tab.getPanel(), type, found));
        }
    }

    private static void await(BooleanSupplier condition) {
        long deadline = System.currentTimeMillis() + TIMEOUT_MILLIS;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) {
                fail("Timed out");
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("Interrupted");
            }
        }
    }

    private static final class StubDisplay implements Display {
        final List<WindowWidget> shown = new ArrayList<>();

        @Override
        public boolean canShowWindows() {
            return true;
        }

        @Override
        public boolean isUIThread() {
            return true;
        }

        @Override
        public boolean canShowComponents() {
            return true;
        }

        @Override
        public synchronized void show(WindowWidget window) {
            if (!window.getTitle().equals("emuStudio")) {
                shown.add(window);
            }
        }

        @Override
        public void close(WindowWidget window) {
            window.closed();
        }

        @Override
        public void sync() {
        }
    }

    /**
     * File on a disk with no space for more bytes than the capacity.
     */
    private static final class FullDiskChannel implements SeekableByteChannel {
        private final SeekableByteChannel channel;
        private final int capacity;

        private FullDiskChannel(SeekableByteChannel channel, int capacity) {
            this.channel = channel;
            this.capacity = capacity;
        }

        @Override
        public int write(ByteBuffer source) throws IOException {
            int free = capacity - (int) channel.position();
            if (free <= 0) {
                throw new IOException("No space left on device");
            }
            ByteBuffer fitting = source.slice().limit(Math.min(free, source.remaining()));
            int written = channel.write(fitting);
            source.position(source.position() + written);
            return written;
        }

        @Override
        public int read(ByteBuffer target) throws IOException {
            return channel.read(target);
        }

        @Override
        public long position() throws IOException {
            return channel.position();
        }

        @Override
        public SeekableByteChannel position(long position) throws IOException {
            channel.position(position);
            return this;
        }

        @Override
        public long size() throws IOException {
            return channel.size();
        }

        @Override
        public SeekableByteChannel truncate(long size) throws IOException {
            channel.truncate(size);
            return this;
        }

        @Override
        public boolean isOpen() {
            return channel.isOpen();
        }

        @Override
        public void close() throws IOException {
            channel.close();
        }
    }
}
