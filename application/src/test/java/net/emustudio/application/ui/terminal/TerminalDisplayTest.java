/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import net.emustudio.application.ui.CellsModel;
import net.emustudio.application.ui.GridModel;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.WindowWidget;
import net.emustudio.application.ui.swing.DemoWindow;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.PixelScreen;
import net.emustudio.emulib.ui.TextAttributes;
import net.emustudio.emulib.ui.TextScreen;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * Draws windows to an in-memory terminal.
 */
public class TerminalDisplayTest {
    private VirtualTerminal terminal;
    private TerminalDisplay display;
    private PluginWindows windows;

    @Before
    public void setUp() throws Exception {
        terminal = new VirtualTerminal();
        display = terminal.display;
        windows = new PluginWindows(display);
    }

    @After
    public void tearDown() {
        windows.closeAll();
        display.stop();
    }

    @Test
    public void testDisplayAlwaysStarts() throws Exception {
        // On a busy computer, the first frame can be drawn before Lanterna marks its thread as started
        int threads = 8 * Runtime.getRuntime().availableProcessors();
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<Void>> starts = Collections.nCopies(20 * threads, () -> {
                TerminalDisplay started = new VirtualTerminal().display;
                started.sync();
                started.stop();
                return null;
            });
            for (Future<Void> start : executor.invokeAll(starts, 30, TimeUnit.SECONDS)) {
                start.get();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    public void testWindowIsDrawnAndEscapeClosesIt() throws Exception {
        AtomicInteger closes = new AtomicInteger();
        Window window = windows.window("Plugin").onClose(closes::incrementAndGet);
        window.label("Hello there");
        window.show();
        terminal.awaitText("Hello there");
        terminal.awaitText("Plugin");

        terminal.press(new KeyStroke(KeyType.Escape));

        VirtualTerminal.await(() -> !window.isOpen());
        assertEquals(1, closes.get());
        VirtualTerminal.await(() -> !terminal.text().contains("Hello there"));
    }

    @Test
    public void testModalWindowIsClosedBeforeShowReturns() throws Exception {
        Window dialog = windows.dialog("Question");
        dialog.button("OK", dialog::close).primary();
        AtomicBoolean openAfterShow = new AtomicBoolean();
        Thread thread = new Thread(() -> {
            dialog.show();
            openAfterShow.set(dialog.isOpen());
        });
        thread.start();
        terminal.awaitText("OK");
        assertTrue(thread.isAlive());

        terminal.press(new KeyStroke(KeyType.Enter));

        thread.join(5000);
        assertFalse("show() did not return", thread.isAlive());
        assertFalse(openAfterShow.get());
    }

    @Test
    public void testMainWindowStaysOpenOnEscape() throws Exception {
        WindowWidget window = (WindowWidget) windows.window("Main");
        window.label("Main screen");
        display.showMain(window);
        terminal.awaitText("Main screen");

        terminal.press(new KeyStroke(KeyType.Escape));
        display.sync();

        assertTrue(window.isOpen());
    }

    @Test
    public void testTypedTextReachesPlugin() throws Exception {
        AtomicReference<String> text = new AtomicReference<>("");
        Window window = windows.window("Typing");
        window.textField("Name").onChange(text::set);
        window.show();
        terminal.awaitText("Name");

        terminal.type("ab");

        VirtualTerminal.await(() -> "ab".equals(text.get()));
        terminal.awaitText("ab");
    }

    @Test
    public void testShortcutPressesButtonWhileFieldHasFocus() throws Exception {
        AtomicInteger presses = new AtomicInteger();
        Window window = windows.window("Shortcuts");
        window.textField("Name");
        window.button("Reset", presses::incrementAndGet).shortcut(Key.of(Key.Code.R).withCtrl());
        window.show();
        terminal.awaitText("Reset (Ctrl+R)");

        terminal.press(new KeyStroke('r', true, false));

        VirtualTerminal.await(() -> presses.get() == 1);
    }

    @Test
    public void testEnterOpensFirstItemOfFocusedList() throws Exception {
        AtomicReference<String> opened = new AtomicReference<>();
        Window window = windows.window("List");
        window.listBox(List.of("first", "second")).onOpen(opened::set);
        window.show();
        terminal.awaitText("second");

        terminal.press(KeyType.Enter);

        VirtualTerminal.await(() -> "first".equals(opened.get()));
    }

    @Test
    public void testSpaceSelectsMoreItems() throws Exception {
        Window window = windows.window("List");
        ListBox<String> files = window.listBox(List.of("first", "second", "third")).multiSelect();
        window.show();
        terminal.awaitText("third");

        terminal.type(" ");
        terminal.press(KeyType.ArrowDown);
        terminal.press(KeyType.ArrowDown);
        terminal.type(" ");

        VirtualTerminal.await(() -> List.of("first", "third").equals(files.getAllSelected()));
        terminal.awaitText("* third");
    }

    @Test
    public void testLampAndToggleWithPicturesAreDrawnInTwoRows() throws Exception {
        URL picture = getClass().getResource("/net/emustudio/application/gui/icons/compiler.svg");
        AtomicBoolean on = new AtomicBoolean();
        Window window = windows.window("Panel");
        Panel tiles = window.tiles(2);
        tiles.lamp("INTE").images(picture, picture).on(true);
        tiles.toggleButton("15").icon(picture, picture).onChange(on::set);
        window.show();
        terminal.awaitText("INTE");
        List<String> rows = terminal.text().lines().filter(row -> row.matches(".*(INTE|●).*")).collect(Collectors.toList());
        assertEquals(2, rows.size());
        assertTrue(rows.get(0), rows.get(0).matches(".*INTE +\\[ ].*"));
        assertTrue(rows.get(1), rows.get(1).matches(".*● +15.*"));

        terminal.type(" ");

        terminal.awaitText("[x]");
        assertTrue(on.get());
    }

    @Test
    public void testDisabledButtonIsDimmed() throws Exception {
        Window window = windows.window("Buttons");
        window.button("Go", () -> {
        });
        Button halt = window.button("Halt", () -> {
        }).enabled(false);
        window.show();
        terminal.awaitText("<Go>");
        terminal.awaitText("<Halt>");

        assertEquals(TerminalStyles.MUTED, terminal.foregroundOf("Halt"));
        assertNotEquals(TerminalStyles.MUTED, terminal.foregroundOf("Go"));

        halt.enabled(true);
        VirtualTerminal.await(() -> !TerminalStyles.MUTED.equals(terminal.foregroundOf("Halt")));
    }

    @Test
    public void testToolbarLeavesOutShortcutsWhichDontFit() throws Exception {
        Window window = windows.window("Toolbar");
        Toolbar toolbar = window.toolbar();
        for (int i = 1; i <= 8; i++) {
            toolbar.button("Action " + i, () -> {
            }).shortcut(Key.of(Key.Code.valueOf("F" + i)).withCtrl().withShift());
        }
        window.show();
        terminal.awaitText("<Action 8>");

        assertFalse(terminal.text().contains("Action 2 ("));
        terminal.awaitText("Action 1 (Ctrl+Shift+F1)");
    }

    @Test
    public void testWindowGetsKeysWhichNoWidgetUsesAndTheirRelease() throws Exception {
        List<KeyEvent> events = new CopyOnWriteArrayList<>();
        Window window = windows.window("Keys").onKey(events::add);
        window.label("No focus here");
        window.show();
        terminal.awaitText("No focus here");

        terminal.type("xx");

        VirtualTerminal.await(() -> events.size() == 3);
        Thread.sleep(TerminalWindow.RELEASE_MILLIS * 2);
        assertEquals(List.of("X pressed", "X pressed", "X released"), describe(events));
    }

    @Test
    public void testFocusedScreenGetsKeysBeforeWindow() throws Exception {
        List<KeyEvent> screenEvents = new CopyOnWriteArrayList<>();
        List<KeyEvent> windowEvents = new CopyOnWriteArrayList<>();
        Window window = windows.window("Screen").onKey(windowEvents::add);
        window.textScreen(20, 3).onKey(screenEvents::add).put(0, 0, "READY", TextAttributes.DEFAULT);
        window.show();
        terminal.awaitText("READY");

        terminal.press(new KeyStroke('Q', false, false));
        terminal.press(new KeyStroke('c', true, false));

        VirtualTerminal.await(() -> screenEvents.size() == 8);
        assertEquals(List.of("Shift pressed", "Shift+Q pressed", "Shift+Q released", "Shift released",
                "Ctrl pressed", "Ctrl+C pressed", "Ctrl+C released", "Ctrl released"), describe(screenEvents));
        assertEquals('c', screenEvents.get(5).getCharacter());
        assertEquals(List.of(), windowEvents);
    }

    @Test
    public void testPixelScreenIsDrawnByCharactersAlsoOverWholeTerminal() throws Exception {
        List<KeyEvent> events = new CopyOnWriteArrayList<>();
        Window window = windows.window("Picture");
        PixelScreen screen = window.pixelScreen(256, 192).onKey(events::add);
        int[] pixels = new int[256 * 192];
        AsciiArtTest.drawA(pixels, 256, 0, 0, 0xFFFFFF, 0);
        AsciiArtTest.drawA(pixels, 256, 31, 23, 0xFFFFFF, 0);
        screen.draw(pixels);
        window.label("below");
        window.show();
        screen.focus();
        terminal.awaitText("below");
        terminal.awaitText("A");

        terminal.press(KeyType.F11);
        VirtualTerminal.await(() -> !terminal.text().contains("below"));
        String[] rows = terminal.text().split("\n");
        assertTrue(rows[0].contains("A"));
        assertTrue(rows[34].contains("A"));
        terminal.type("x");
        VirtualTerminal.await(() -> events.size() == 2);

        terminal.press(KeyType.F11);
        terminal.awaitText("below");
        terminal.type("x");
        VirtualTerminal.await(() -> events.size() == 4);
    }

    @Test
    public void testFullScreenStaysWhenWindowReplacesScreen() throws Exception {
        Window window = windows.window("Modes");
        TextScreen text = window.textScreen(20, 3);
        text.put(0, 0, "text mode", TextAttributes.DEFAULT);
        PixelScreen graphics = window.pixelScreen(256, 192).visible(false);
        int[] pixels = new int[256 * 192];
        AsciiArtTest.drawA(pixels, 256, 0, 0, 0xFFFFFF, 0);
        graphics.draw(pixels);
        window.label("below");
        window.show();
        terminal.awaitText("below");
        terminal.press(KeyType.F11);
        VirtualTerminal.await(() -> !terminal.text().contains("below"));

        text.visible(false);
        graphics.visible(true);
        graphics.focus();

        VirtualTerminal.await(() -> terminal.text().split("\n")[0].contains("A"));
        assertFalse(terminal.text().contains("below"));
        assertFalse(terminal.text().contains("text mode"));
    }

    @Test
    public void testF12SwitchesWindows() throws Exception {
        Window first = windows.window("First");
        first.label("one");
        first.show();
        terminal.awaitText("one");
        Window second = windows.window("Second");
        second.label("two");
        second.show();
        terminal.awaitText("two");
        assertEquals("Second", activeTitle());

        terminal.press(new KeyStroke(KeyType.F12));

        VirtualTerminal.await(() -> "First".equals(activeTitle()));
    }

    @Test
    public void testSwitchedWindowReleasesKeysAndLosesFocus() throws Exception {
        List<String> got = new CopyOnWriteArrayList<>();
        Window other = windows.window("Other");
        other.label("Other content");
        other.show();
        Window window = windows.window("Screen")
                .onKey(recorder("window", got)).onFocus(focusRecorder("window", got));
        window.textScreen(10, 2).onKey(recorder("screen", got)).onFocus(focusRecorder("screen", got));
        window.show();
        terminal.awaitText("Screen");

        terminal.type("a");
        terminal.press(KeyType.F12);

        VirtualTerminal.await(() -> got.contains("window lost"));
        assertEquals(List.of("screen +A", "screen -A", "screen lost", "window lost"), got);
    }

    @Test
    public void testScreenLosesFocusInsideWindowAndWhenItCloses() throws Exception {
        List<String> got = new CopyOnWriteArrayList<>();
        Window window = windows.window("Screen")
                .onKey(recorder("window", got)).onFocus(focusRecorder("window", got));
        window.textScreen(10, 2).onKey(recorder("screen", got)).onFocus(focusRecorder("screen", got));
        window.textField("Name");
        window.show();
        terminal.awaitText("Name");

        terminal.press(KeyType.Tab);
        VirtualTerminal.await(() -> got.contains("screen lost"));
        assertFalse(got.contains("window lost"));

        window.close();
        VirtualTerminal.await(() -> got.contains("window lost"));
    }

    @Test
    public void testShiftTabLeavesScreenWhichTakesAllKeys() throws Exception {
        List<Key> typed = new CopyOnWriteArrayList<>();
        AtomicInteger clears = new AtomicInteger();
        Window window = screenWithButtons(typed, clears);

        terminal.press(KeyType.Tab);
        terminal.press(KeyType.ReverseTab);
        assertEquals(List.of(Key.of(Key.Code.TAB)), typed);
        terminal.awaitText("Second button");

        terminal.press(KeyType.ArrowLeft);
        terminal.awaitText("First button");
        terminal.press(KeyType.Enter);
        VirtualTerminal.await(() -> clears.get() == 1);

        terminal.press(KeyType.ReverseTab);
        terminal.press(KeyType.ArrowLeft);
        assertEquals(List.of(Key.of(Key.Code.TAB), Key.of(Key.Code.LEFT)), typed);
        assertTrue(window.isOpen());
    }

    @Test
    public void testEscapeClosesWindowWithScreenOnlyFromItsButtons() throws Exception {
        List<Key> typed = new CopyOnWriteArrayList<>();
        Window window = screenWithButtons(typed, new AtomicInteger());

        terminal.press(KeyType.Escape);
        assertEquals(List.of(Key.of(Key.Code.ESCAPE)), typed);
        assertTrue(window.isOpen());

        terminal.press(KeyType.ReverseTab);
        terminal.press(KeyType.Escape);
        VirtualTerminal.await(() -> !window.isOpen());
        assertEquals(1, typed.size());
    }

    @Test
    public void testScreenWithoutOtherWidgetsGetsShiftTab() throws Exception {
        List<Key> typed = new CopyOnWriteArrayList<>();
        Window window = windows.window("Screen");
        window.textScreen(10, 2).onKey(event -> event.isPressed() && typed.add(event.getKey()))
                .put(0, 0, "READY", TextAttributes.DEFAULT);
        window.show();
        terminal.awaitText("READY");

        terminal.press(KeyType.ReverseTab);

        assertTrue(typed.contains(Key.of(Key.Code.TAB).withShift()));
        assertFalse(terminal.text().contains("Shift+Tab"));
    }

    @Test
    public void testFullScreenGetsShiftTab() throws Exception {
        List<Key> typed = new CopyOnWriteArrayList<>();
        screenWithButtons(typed, new AtomicInteger());

        terminal.press(KeyType.F11);
        terminal.press(KeyType.ReverseTab);

        assertTrue(typed.contains(Key.of(Key.Code.TAB).withShift()));
    }

    private Window screenWithButtons(List<Key> typed, AtomicInteger clears) throws InterruptedException {
        KeyListener keyboard = event -> event.isPressed() && typed.add(event.getKey());
        Window window = windows.window("Screen").onKey(keyboard);
        window.textScreen(40, 2).onKey(keyboard);
        Toolbar toolbar = window.toolbar();
        toolbar.button("Clear", clears::incrementAndGet).tooltip("First button");
        toolbar.button("Other", () -> {
        }).tooltip("Second button");
        window.show();
        terminal.awaitText("Shift+Tab");
        return window;
    }

    private static KeyListener recorder(String name, List<String> events) {
        return event -> {
            events.add(name + (event.isPressed() ? " +" : " -") + event.getKey());
            return event.getKey().getCode() != Key.Code.TAB;
        };
    }

    private static Consumer<Boolean> focusRecorder(String name, List<String> events) {
        return focused -> {
            if (!focused) {
                events.add(name + " lost");
            }
        };
    }

    @Test
    public void testTableCellIsEditedInDialog() throws Exception {
        String[] cells = {"00", "11", "22"};
        Window window = windows.window("Memory");
        List<Column> columns = List.of(Column.of("C0"), Column.of("C1"), Column.of("C2"));
        window.table(new CellsModel(1, columns, (row, column) -> Cell.of(cells[column]).editable()))
                .onEdit((row, column, text) -> cells[column] = text);
        window.show();
        terminal.awaitText("C2");

        terminal.press(new KeyStroke(KeyType.ArrowDown));
        terminal.press(new KeyStroke(KeyType.ArrowRight));
        terminal.press(new KeyStroke(KeyType.Enter));
        terminal.awaitText("Edit C1");
        terminal.press(new KeyStroke(KeyType.Backspace));
        terminal.press(new KeyStroke(KeyType.Backspace));
        terminal.type("7");
        terminal.press(new KeyStroke(KeyType.Enter));

        VirtualTerminal.await(() -> "7".equals(cells[1]));
        terminal.awaitText("Memory");
        assertTrue(window.isOpen());
    }

    @Test
    public void testArrowsSkipRowTitlesAndLeaveGridToWindow() throws Exception {
        List<Key> keys = new CopyOnWriteArrayList<>();
        Window window = windows.window("Memory").onKey(event -> event.isPressed() && keys.add(event.getKey()));
        Table table = window.table(new GridModel()).style(Style.MONOSPACE);
        window.show();
        terminal.awaitText("C2");

        terminal.press(new KeyStroke(KeyType.ArrowDown));
        VirtualTerminal.await(() -> table.getSelectedColumn() == 1);
        terminal.press(new KeyStroke(KeyType.ArrowLeft));
        terminal.press(new KeyStroke(KeyType.ArrowRight));
        terminal.press(new KeyStroke(KeyType.ArrowRight));

        VirtualTerminal.await(() -> keys.size() == 2);
        assertEquals(List.of(Key.of(Key.Code.LEFT), Key.of(Key.Code.RIGHT)), keys);
        assertEquals(2, table.getSelectedColumn());
    }

    @Test
    public void testCellWithChoicesIsEditedInList() throws Exception {
        GridModel model = new GridModel();
        model.choices = List.of("a", "chosen");
        Window window = windows.window("Memory");
        window.table(model).onEdit(model::edit).style(Style.MONOSPACE).select(0, 1);
        window.show();
        terminal.awaitText("C2");

        terminal.press(new KeyStroke(KeyType.Enter));
        terminal.awaitText("Edit C1");
        terminal.press(new KeyStroke(KeyType.ArrowDown));
        terminal.press(new KeyStroke(KeyType.Enter));

        VirtualTerminal.await(() -> model.values[0][1].equals("chosen"));
    }

    @Test
    public void testCheckBoxInCellIsChangedBySpace() throws Exception {
        GridModel model = new GridModel();
        model.toggleColumn = 2;
        model.values[0][2] = "false";
        Window window = windows.window("Drives");
        window.table(model).onEdit(model::edit).wholeRows().select(0, 0);
        window.show();
        terminal.awaitText("[ ]");

        terminal.type(" ");

        terminal.awaitText("[x]");
        assertEquals("true", model.values[0][2]);
    }

    @Test
    public void testEveryWidgetIsDrawnWithoutErrors() throws Exception {
        ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(
                org.slf4j.Logger.ROOT_LOGGER_NAME
        );
        ListAppender<ILoggingEvent> errors = new ListAppender<>();
        errors.start();
        logger.addAppender(errors);
        try {
            Window window = DemoWindow.build(windows, true);
            window.show();
            terminal.awaitText("Registers");
            terminal.awaitText("Plugin started");
            terminal.awaitText("Reset (Ctrl+R)");
            for (int i = 0; i < 10 && !(focusedView() instanceof TabsView); i++) {
                terminal.press(new KeyStroke(KeyType.Tab));
            }

            terminal.press(new KeyStroke(KeyType.ArrowRight));
            terminal.awaitText("First page");
            terminal.press(new KeyStroke(KeyType.ArrowRight));
            terminal.awaitText("Address");
            terminal.press(new KeyStroke(KeyType.ArrowRight));
            terminal.awaitText("Text screen");
            display.sync();
        } finally {
            logger.detachAppender(errors);
        }
        assertEquals(List.of(), errors.list.stream()
                .filter(e -> e.getLevel().isGreaterOrEqual(Level.WARN))
                .map(ILoggingEvent::getFormattedMessage)
                .collect(Collectors.toList()));
    }

    private TerminalView<?> focusedView() {
        return display.call(() -> {
            com.googlecode.lanterna.gui2.Window active = display.getTextGUI().getActiveWindow();
            return (active instanceof TerminalWindow) ? ((TerminalWindow) active).focusedView() : null;
        }, null);
    }

    private String activeTitle() {
        return display.call(() -> {
            com.googlecode.lanterna.gui2.Window active = display.getTextGUI().getActiveWindow();
            return (active == null) ? null : active.getTitle();
        }, null);
    }

    private static List<String> describe(List<KeyEvent> events) {
        return events.stream()
                .map(e -> e.getKey() + (e.isPressed() ? " pressed" : " released"))
                .collect(Collectors.toList());
    }


    @Test
    public void testLowTerminalKeepsButtonsAndShortensTheHighestList() throws Exception {
        Window window = windows.window("Low");
        window.toolbar().button("Above", () -> {
        });
        window.section("List").grow().listBox(IntStream.range(0, 100).boxed().collect(Collectors.toList()));
        window.section("Second").listBox(IntStream.range(0, 100).boxed().collect(Collectors.toList()));
        window.textArea().text("a\n".repeat(30)).grow();
        window.button("Below", () -> {
        });
        window.show();

        terminal.awaitText("Below");
        assertTrue(terminal.text(), terminal.text().contains("Above"));
    }

    @Test
    public void testTextAreaAfterHiddenWidgetShowsItsFirstText() throws Exception {
        Window window = windows.window("Plugin");
        window.label("Hidden").visible(false);
        window.textArea().text("Printed line");
        window.show();

        terminal.awaitText("Printed line");
    }

    @Test
    public void testLastRowIsVisibleForAnyNumberOfLinesLeftForGrowingRows() throws Exception {
        for (int lines = 0; lines < 3; lines++) {
            String last = "Last" + lines;
            Window window = windows.window("Growing" + lines);
            Split split = window.splitRow().grow();
            IntStream.range(0, 20).forEach(i -> split.second().label("high"));
            Panel panel = split.first();
            panel.section("First").grow().label("one");
            panel.section("Second").grow().label("two");
            for (int i = 0; i < lines; i++) {
                panel.label("line");
            }
            panel.button(last, () -> {
            });
            window.show();

            terminal.awaitText(last);
        }
    }
}
