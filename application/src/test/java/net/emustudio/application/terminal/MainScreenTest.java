/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.terminal;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.cmdline.Utils;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.ExtendedDialogs;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.ui.AbstractContainer;
import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.ButtonWidget;
import net.emustudio.application.ui.Display;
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
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.Style;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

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
    private final ProgramLoaders programLoaders = new ProgramLoaders(controller::setProgramStart);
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
        build(Optional.of(source("01", "2A", "00")));
        assertEquals("Program", tabs().getTabs().get(tabs().getSelected()).getTitle());

        compileAndLoad();

        await(() -> {
            int row = listingRowOf("load a, ");
            return row >= 0 && row + 1 < listing().getRowCount()
                    && "halt".equals(listing().getText(row + 1, instructionColumn()));
        });
        verifyNoInteractions(dialogs);
    }

    @Test
    public void testStepMovesTheCurrentInstructionAndMarksChangedWatches() throws Exception {
        build(Optional.of(source("01", "2A", "00")));
        compileAndLoad();
        TextFieldWidget expression = find(section("Watches"), TextFieldWidget.class).get(0);
        expression.userEdited("dec(a)");
        expression.userEnter();
        TableWidget watches = find(section("Watches"), TableWidget.class).get(0);
        await(() -> watches.getRowCount() == 1 && "0".equals(watches.getText(0, 1)));
        assertEquals("", expression.getText());
        await(() -> currentInstruction().startsWith("load a, "));

        button("Step").userPressed();

        await(() -> "42".equals(watches.getText(0, 1)) && currentInstruction().equals("halt"));
        assertTrue(watches.getStyle(0, 1).contains(Style.BOLD));
        assertTrue(button("Step").isEnabled());
    }

    @Test
    public void testCompileAndLoadKeysWorkOnTheDebuggerTab() throws Exception {
        build(Optional.of(source("01", "2A", "00")));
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
        await(() -> "*".equals(listing.getText(row, 0)));
        assertTrue(annotations.contains(0, Annotations.Kind.BREAKPOINT));

        listing.userOpened(row, 0);
        await(() -> "".equals(listing.getText(row, 0)));
        assertFalse(annotations.contains(0, Annotations.Kind.BREAKPOINT));
    }

    @Test
    public void testRunAndPauseSwitchTheMachineControl() throws Exception {
        build(Optional.of(source("05", "00")));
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
        assertEquals(List.of("Test terminal"), formatted(plugins));

        plugins.userOpened(0);

        assertEquals(List.of("Test terminal"),
                display.shown.stream().map(WindowWidget::getTitle).collect(Collectors.toList()));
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
                computer, controller, annotations, debugging, programLoaders, appSettings, dialogs, inputFile
        );
        window = (WindowWidget) windows.window("emuStudio");
        screen.build(window);
        await(() -> button("Reset").isEnabled() && button("Step").isEnabled());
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
        Path file = folder.getRoot().toPath().resolve("program.exs");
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
                .filter(row -> listing.getStyle(row, 1).contains(Style.HIGHLIGHT))
                .findFirst()
                .orElse(-1);
    }

    private String currentInstruction() {
        int row = currentRow();
        return (row < 0) ? "" : listing().getText(row, instructionColumn());
    }

    private int listingRowOf(String instructionPrefix) {
        TableWidget listing = listing();
        int column = instructionColumn();
        return IntStream.range(0, listing.getRowCount())
                .filter(row -> listing.getText(row, column).startsWith(instructionPrefix))
                .findFirst()
                .orElse(-1);
    }

    private int instructionColumn() {
        TableWidget listing = listing();
        return IntStream.range(0, listing.getColumnCount())
                .filter(column -> listing.getColumnName(column).equals("Instruction"))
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
        public boolean canShowPixels() {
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
}
