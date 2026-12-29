/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.settings.WindowOptions;
import net.emustudio.application.ui.GridModel;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.emulib.ui.Image;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Slider;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.TextScreen;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.HierarchyBoundsAdapter;
import java.awt.event.HierarchyEvent;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.WindowEvent;
import java.awt.event.WindowFocusListener;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static java.awt.event.KeyEvent.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * Shows real windows, so it needs a display.
 */
public class SwingDisplayTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private SwingDisplay display;
    private PluginWindows windows;
    private JFrame owner;

    @Before
    public void setUp() {
        assumeFalse("Needs a display", GraphicsEnvironment.isHeadless());
        display = new SwingDisplay();
        windows = new PluginWindows(display);
    }

    @After
    public void tearDown() {
        if (windows != null) {
            windows.closeAll();
        }
        if (owner != null) {
            SwingUtilities.invokeLater(owner::dispose);
        }
    }

    @Test
    public void testWindowIsShownAndEscapeClosesIt() throws Exception {
        AtomicInteger closes = new AtomicInteger();
        Window window = windows.window("Plugin").onClose(closes::incrementAndGet);
        window.label("Hello");

        window.show();
        java.awt.Window shown = await("Plugin");
        OnSwing.run(() -> {
            JRootPane root = ((RootPaneContainer) shown).getRootPane();
            Object action = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke(VK_ESCAPE, 0));
            root.getActionMap().get(action).actionPerformed(null);
        });

        assertFalse(window.isOpen());
        assertEquals(1, closes.get());
        OnSwing.run(() -> assertFalse(shown.isDisplayable()));
    }

    @Test
    public void testModalWindowIsClosedBeforeShowReturns() throws Exception {
        Window dialog = windows.dialog("Modal");
        dialog.button("OK", dialog::close).primary();

        assertShowWaits(dialog, dialog::show);
        assertShowWaits(dialog, () -> {
            try {
                OnSwing.run(dialog::show);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    @Test
    public void testDialogGrowsWhenItsContentDoesNotFit() throws Exception {
        showOwner();
        Window dialog = windows.dialog("Growing");
        Label error = dialog.label("");
        dialog.button("OK", dialog::close);
        Thread thread = new Thread(dialog::show);
        thread.start();
        java.awt.Window shown = await("Growing");
        int width = OnSwing.call(shown::getWidth);

        error.text("An error message which is much longer than the only button of this dialog");

        OnSwing.await("grown dialog", () -> {
            JLabel label = OnSwing.find(shown, JLabel.class).get(0);
            return shown.getWidth() > width && label.getWidth() >= label.getPreferredSize().width;
        });
        dialog.close();
        thread.join();
    }

    @Test
    public void testDialogIsWideEnoughForItsTitle() throws Exception {
        String title = "Add to a list with a title much longer than the content";
        Window dialog = windows.dialog(title);
        dialog.button("OK", dialog::close);
        Thread thread = new Thread(dialog::show);
        thread.start();
        java.awt.Window shown = await(title);

        OnSwing.run(() -> {
            Font font = UIManager.getFont("Label.font");
            assertTrue(shown.getWidth() > shown.getFontMetrics(font).stringWidth(title));
        });
        dialog.close();
        thread.join();
    }

    @Test
    public void testWindowWhichIsNotClosableStaysOpen() throws Exception {
        Window window = windows.window("Loading").closable(false);
        window.show();
        java.awt.Window shown = await("Loading");

        OnSwing.run(() -> shown.dispatchEvent(new WindowEvent(shown, WindowEvent.WINDOW_CLOSING)));
        assertTrue(window.isOpen());

        window.close();
        assertFalse(window.isOpen());
    }

    /**
     * Shows the dialog on another thread and closes it by its default button.
     */
    private static void assertShowWaits(Window dialog, Runnable show) throws Exception {
        AtomicBoolean openAfterShow = new AtomicBoolean();
        Thread thread = new Thread(() -> {
            show.run();
            openAfterShow.set(dialog.isOpen());
        });
        thread.start();
        java.awt.Window shown = await("Modal");
        assertTrue(((Dialog) shown).isModal());
        assertTrue(thread.isAlive());

        SwingUtilities.invokeLater(() -> ((RootPaneContainer) shown).getRootPane().getDefaultButton().doClick(0));
        thread.join(5000);
        assertFalse("show() did not return", thread.isAlive());
        assertFalse(openAfterShow.get());
    }

    @Test
    public void testEscapeOfSwingContentGoesBeforeClosingWindow() throws Exception {
        AtomicInteger escapes = new AtomicInteger();
        Window window = windows.window("Editor");
        window.button("Button", () -> {
        });
        OnSwing.run(() -> {
            JLabel canvas = new JLabel("Canvas");
            canvas.registerKeyboardAction(
                    e -> escapes.incrementAndGet(), KeyStroke.getKeyStroke(VK_ESCAPE, 0),
                    JComponent.WHEN_IN_FOCUSED_WINDOW
            );
            SwingContent.add(window, canvas);
        });
        window.show();
        java.awt.Window shown = await("Editor");

        OnSwing.run(() -> SwingUtilities.processKeyBindings(
                press(OnSwing.findOne(shown, JButton.class), VK_ESCAPE, (char) VK_ESCAPE)
        ));

        assertEquals(1, escapes.get());
        assertTrue(window.isOpen());
    }

    @Test
    public void testReopenedWindowHasItsLastBounds() throws Exception {
        showOwner();
        Window window = windows.window("Bounds");
        window.label("Hello");
        window.show();
        java.awt.Window first = await("Bounds");
        Rectangle moved = new Rectangle(40, 50, 333, 222);
        OnSwing.run(() -> first.setBounds(moved));

        window.close();
        window.show();
        java.awt.Window second = await("Bounds");

        OnSwing.run(() -> assertEquals(moved.getSize(), second.getSize()));
    }

    @Test
    public void testWindowFitsScreenWhenItsPictureIsRemovedAndReturned() throws Exception {
        showOwner();
        File picture = temporaryFolder.newFile("case.png");
        ImageIO.write(new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB), "png", picture);
        URL url = picture.toURI().toURL();
        Window window = windows.window("Terminal");
        TextScreen screen = window.textScreen(20, 5).background(url, 50, 50, 300, 200).grow();
        window.row().label("Status");
        window.show();
        java.awt.Window shown = await("Terminal");
        JComponent component = OnSwing.call(() -> OnSwing.find(shown, JComponent.class).stream()
                .filter(c -> c instanceof SwingDisplay.KeyTarget).findFirst().orElseThrow());
        Dimension withPicture = new Dimension(400, 300);
        OnSwing.await("picture", () -> component.getSize().equals(withPicture));

        screen.background(null, 50, 50, 300, 200);
        OnSwing.await("only the text", () -> component.getWidth() < 400 && component.getHeight() < 300
                && component.getSize().equals(component.getPreferredSize()));

        screen.background(url, 50, 50, 300, 200);
        OnSwing.await("picture again", () -> component.getSize().equals(withPicture));
    }

    @Test
    public void testScreenKeepsItsSizeWhenPanelBelowItIsShown() throws Exception {
        showOwner();
        Window window = windows.window("Computer");
        window.pixelScreen(320, 200).grow();
        Panel keyboard = window.row();
        keyboard.button("A very wide key of the keyboard ".repeat(5), () -> {
        });
        keyboard.visible(false);
        window.show();
        java.awt.Window shown = await("Computer");
        JComponent screen = OnSwing.call(() -> OnSwing.find(shown, JComponent.class).stream()
                .filter(c -> c instanceof SwingDisplay.KeyTarget).findFirst().orElseThrow());
        OnSwing.await("screen", () -> screen.getHeight() == 400);
        Dimension closed = OnSwing.call(shown::getSize);

        keyboard.visible(true);
        OnSwing.await("larger window", () -> shown.getHeight() > closed.height && shown.getWidth() > closed.width
                && screen.getHeight() == 400);

        keyboard.visible(false);
        OnSwing.await("the first size", () -> shown.getSize().equals(closed) && screen.getHeight() == 400);
    }

    @Test
    public void testScaledScreenKeepsItsSizeWhenPictureBelowItIsShown() throws Exception {
        showOwner();
        File picture = temporaryFolder.newFile("case.png");
        ImageIO.write(new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB), "png", picture);
        URL url = picture.toURI().toURL();
        Window window = windows.window("Computer");
        window.pixelScreen(400, 200).background(url, 0, 0, 400, 200).grow();
        Image keyboard = window.image(url).size(400, 200).grow().visible(false);
        window.show();
        java.awt.Window shown = await("Computer");
        JComponent screen = OnSwing.call(() -> OnSwing.find(shown, JComponent.class).stream()
                .filter(c -> c instanceof SwingDisplay.KeyTarget).findFirst().orElseThrow());
        OnSwing.await("screen", () -> screen.getHeight() == 200);

        OnSwing.run(() -> shown.setSize(shown.getWidth() + 200, shown.getHeight() + 100));
        OnSwing.await("larger screen", () -> screen.getHeight() == 300);
        int closed = OnSwing.call(shown::getHeight);

        keyboard.visible(true);
        OnSwing.await("larger window", () -> shown.getHeight() > closed + 300 && screen.getHeight() == 300);

        Thread.sleep(600); // the window has settled, so it does not ignore the user, see SwingWindow
        OnSwing.run(() -> shown.setSize(shown.getWidth(), shown.getHeight() - 200));
        OnSwing.await("smaller pictures", () -> screen.getHeight() == 200);
        keyboard.visible(false);
        OnSwing.await("smaller window", () -> shown.getHeight() < closed && Math.abs(screen.getHeight() - 200) <= 3);
    }

    @Test
    public void testClosingAllDisposesWindows() throws Exception {
        windows.window("First").show();
        java.awt.Window first = await("First");

        windows.closeAll();

        OnSwing.run(() -> assertFalse(first.isDisplayable()));
    }

    @Test
    public void testWindowGetsArrowsWhichWouldLeaveTable() throws Exception {
        List<Key> keys = new ArrayList<>();
        Window window = windows.window("Grid").onKey(event -> keys.add(event.getKey()));
        window.table(new GridModel()).style(Style.MONOSPACE);
        window.show();
        java.awt.Window shown = await("Grid");

        OnSwing.run(() -> {
            JTable table = grid(shown);
            table.changeSelection(0, 0, false, false);

            assertFalse("The table moves down", display.dispatch(press(table, VK_DOWN, CHAR_UNDEFINED)));
            assertFalse("The table moves right", display.dispatch(press(table, VK_RIGHT, CHAR_UNDEFINED)));
            assertTrue(display.dispatch(press(table, VK_UP, CHAR_UNDEFINED)));
            assertTrue(display.dispatch(press(table, VK_LEFT, CHAR_UNDEFINED)));

            table.changeSelection(1, 1, false, false);
            assertTrue(display.dispatch(press(table, VK_DOWN, CHAR_UNDEFINED)));
            assertTrue(display.dispatch(press(table, VK_RIGHT, CHAR_UNDEFINED)));
        });

        assertEquals(List.of(Key.of(Key.Code.UP), Key.of(Key.Code.LEFT), Key.of(Key.Code.DOWN), Key.of(Key.Code.RIGHT)), keys);
    }

    @Test
    public void testWheelTurnsPagesOfTableWithoutScrolling() throws Exception {
        List<Key> keys = new ArrayList<>();
        Window window = windows.window("Wheel").onKey(event -> event.isPressed() && keys.add(event.getKey()));
        window.table(new GridModel()).style(Style.MONOSPACE);
        window.show();
        java.awt.Window shown = await("Wheel");

        OnSwing.run(() -> {
            JScrollPane scroll = OnSwing.findOne(shown, JScrollPane.class);
            for (int rotation : new int[]{1, -1}) {
                scroll.dispatchEvent(new MouseWheelEvent(scroll, MouseEvent.MOUSE_WHEEL, 0, 0, 5, 5, 0, false,
                        MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, rotation));
            }
        });

        assertEquals(List.of(Key.of(Key.Code.PAGE_DOWN), Key.of(Key.Code.PAGE_UP)), keys);
    }

    @Test
    public void testFieldGetsFocusRightAfterItIsShown() throws Exception {
        Window window = windows.window("Search");
        window.button("Button", () -> {
        });
        Panel search = window.row().visible(false);
        TextField pattern = search.textField("Find");
        window.show();
        java.awt.Window shown = await("Search");

        search.visible(true);
        pattern.focus();

        OnSwing.await("focus", () -> OnSwing.findOne(shown, JTextField.class) == shown.getMostRecentFocusOwner());
    }

    @Test
    public void testPluginWindowStaysOnTopWhenPinned() throws Exception {
        WindowOptions options = new WindowOptions(Config.inMemory());
        Window window = windows.forPlugin(options).window("Pinned");
        window.toolbar().button("Clear", () -> {
        });
        window.show();
        java.awt.Window shown = await("Pinned");
        JToggleButton pin = OnSwing.call(() ->
                OnSwing.findOne(OnSwing.findOne(shown, JToolBar.class), JToggleButton.class));
        assertFalse(shown.isAlwaysOnTop());

        OnSwing.run(pin::doClick);
        assertTrue(options.isAlwaysOnTop());
        OnSwing.await("on top", shown::isAlwaysOnTop);

        options.setAlwaysOnTop(false); // in the Settings dialog
        OnSwing.await("not on top", () -> !shown.isAlwaysOnTop() && !pin.isSelected());

        options.setAlwaysOnTop(true);
        window.close();
        window.show();
        assertTrue(await("Pinned").isAlwaysOnTop());
    }

    private static JTable grid(java.awt.Window shown) {
        return OnSwing.find(shown, JTable.class).stream().filter(t -> t.getColumnCount() == 2).findFirst().orElseThrow();
    }

    @Test
    public void testWindowGetsKeysWhichFocusedWidgetDoesNotUse() throws Exception {
        List<Key> keys = new ArrayList<>();
        Window window = windows.window("Keys").onKey(event -> keys.add(event.getKey()));
        window.button("Button", () -> {
        });
        window.textField("Field");
        window.show();
        java.awt.Window shown = await("Keys");

        OnSwing.run(() -> {
            JButton button = OnSwing.findOne(shown, JButton.class);
            JTextField field = OnSwing.findOne(shown, JTextField.class);

            assertTrue(display.dispatch(press(button, VK_A, 'a')));
            assertFalse("The button uses Space", display.dispatch(press(button, VK_SPACE, ' ')));
            assertFalse("The field uses letters", display.dispatch(press(field, VK_B, 'b')));
        });

        assertEquals(List.of(Key.of(Key.Code.A)), keys);
    }

    @Test
    public void testFocusedScreenGetsKeysBeforeWindow() throws Exception {
        List<String> got = new ArrayList<>();
        Window window = windows.window("Screen").onKey(event -> got.add("window " + event.getKey()));
        TextScreen screen = window.textScreen(10, 2);
        screen.onKey(event -> {
            got.add("screen " + event.getKey());
            return event.getKey().getCode() == Key.Code.TAB;
        });
        window.show();
        java.awt.Window shown = await("Screen");

        OnSwing.run(() -> {
            Component target = OnSwing.find(shown, JComponent.class).stream()
                    .filter(c -> c instanceof SwingDisplay.KeyTarget)
                    .findFirst().orElseThrow();
            assertTrue(display.dispatch(press(target, VK_TAB, '\t')));
            assertTrue(display.dispatch(press(target, VK_F1, CHAR_UNDEFINED)));
        });

        assertEquals(List.of("screen Tab", "screen F1", "window F1"), got);
    }

    @Test
    public void testToolbarControlsLeaveFocusToTheScreen() throws Exception {
        Window window = windows.window("Toolbar");
        Toolbar toolbar = window.toolbar();
        toolbar.button("Clear", () -> {
        });
        toolbar.toggle("Echo");
        toolbar.choice("Font", List.of("small", "large"));
        toolbar.slider("Volume", 0, 100);
        window.show();
        java.awt.Window shown = await("Toolbar");

        OnSwing.run(() -> {
            JToolBar bar = OnSwing.findOne(shown, JToolBar.class);
            List<Component> controls = Arrays.stream(bar.getComponents())
                    .filter(c -> c instanceof AbstractButton || c instanceof JComboBox)
                    .collect(Collectors.toList());
            assertEquals(4, controls.size());
            controls.forEach(control -> assertFalse(control.toString(), control.isFocusable()));
        });
    }

    @Test
    public void testSliderInToolbarOpensInPopup() throws Exception {
        showOwner();
        List<Integer> moves = new CopyOnWriteArrayList<>();
        Window window = windows.window("Popups");
        window.pixelScreen(200, 200);
        Toolbar toolbar = window.toolbar();
        Slider volume = toolbar.slider("Volume", 0, 100).value(30).onChange(moves::add);
        toolbar.slider("Opacity", 0, 7);
        window.show();
        java.awt.Window shown = await("Popups");
        List<JButton> buttons = OnSwing.call(() ->
                OnSwing.find(OnSwing.findOne(shown, JToolBar.class), JButton.class));
        assertTrue(OnSwing.call(() -> OnSwing.find(shown, JSlider.class)).isEmpty());

        OnSwing.run(() -> {
            buttons.get(0).doClick();
            JPopupMenu popup = openPopup();
            JSlider slider = OnSwing.findOne(popup, JSlider.class);
            assertEquals(SwingConstants.VERTICAL, slider.getOrientation());
            assertEquals(30, slider.getValue());
            assertTrue("It is above the button",
                    popup.getLocationOnScreen().y < buttons.get(0).getLocationOnScreen().y);

            slider.setValue(80);
            assertEquals(List.of("Volume", "80%"), texts(popup));
        });
        assertEquals(List.of(80), moves);
        assertEquals(80, volume.getValue());

        volume.value(10);
        OnSwing.await("moved by the plugin", () -> OnSwing.findOne(openPopup(), JSlider.class).getValue() == 10);
        assertEquals("Only the user is reported", List.of(80), moves);

        OnSwing.run(() -> {
            buttons.get(1).doClick();
            assertEquals("Another popup closes the first one", List.of("Opacity", "0"), texts(openPopup()));
            buttons.get(1).doClick();
            assertEquals(0, MenuSelectionManager.defaultManager().getSelectedPath().length);
        });
    }

    private static JPopupMenu openPopup() {
        MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();
        assertEquals(1, path.length);
        return (JPopupMenu) path[0];
    }

    private static List<String> texts(Container container) {
        return OnSwing.find(container, JLabel.class).stream().map(JLabel::getText).collect(Collectors.toList());
    }

    @Test
    public void testLostFocusReachesScreenAndWindow() throws Exception {
        List<String> got = new CopyOnWriteArrayList<>();
        Window window = windows.window("Focus").onKey(focusRecorder("window", got));
        window.pixelScreen(10, 10).onKey(focusRecorder("pixels", got));
        window.textScreen(10, 2).onKey(focusRecorder("text", got));
        window.show();
        java.awt.Window shown = await("Focus");

        OnSwing.run(() -> {
            got.clear(); // the real focus could move while the window opened
            for (Component target : OnSwing.find(shown, Component.class)) {
                if (target instanceof SwingDisplay.KeyTarget) {
                    for (FocusListener listener : target.getFocusListeners()) {
                        listener.focusGained(new FocusEvent(target, FocusEvent.FOCUS_GAINED));
                        listener.focusLost(new FocusEvent(target, FocusEvent.FOCUS_LOST));
                    }
                }
            }
            assertEquals(List.of("gained pixels", "lost pixels", "gained text", "lost text"), List.copyOf(got));
            got.clear();
            for (WindowFocusListener listener : shown.getWindowFocusListeners()) {
                listener.windowGainedFocus(new WindowEvent(shown, WindowEvent.WINDOW_GAINED_FOCUS));
                listener.windowLostFocus(new WindowEvent(shown, WindowEvent.WINDOW_LOST_FOCUS));
            }
            assertEquals(List.of("gained window", "lost window"), List.copyOf(got));
            got.clear();
        });
        window.close();

        OnSwing.await("lost focus of closed window", () -> got.contains("lost window"));
        assertTrue(got.containsAll(List.of("lost pixels", "lost text")));
    }

    @Test
    public void testWindowsOfOneGroupShareSwingWindow() throws Exception {
        showOwner();
        AtomicInteger closes = new AtomicInteger();
        Window first = tape("Tape 1").onClose(closes::incrementAndGet);
        Window second = tape("Tape 2").onClose(closes::incrementAndGet);
        first.show();
        java.awt.Window shown = await("Tape 1");
        Dimension alone = OnSwing.call(shown::getSize);
        windows.window("Memory").show();
        assertNotSame(shown, await("Memory"));

        second.show();

        assertSame(shown, await("Tape 1, Tape 2"));
        OnSwing.run(() -> {
            List<DockPane> panes = OnSwing.find(shown, DockPane.class);
            assertEquals(List.of(first, second), List.of(panes.get(0).getWidget(), panes.get(1).getWidget()));
            assertTrue(shown.getWidth() > alone.width);
            assertTrue(panes.get(1).getX() >= panes.get(0).getWidth());
        });

        second.close();
        assertSame(shown, await("Tape 1"));
        assertTrue(first.isOpen());
        OnSwing.await("the first size", () -> alone.equals(shown.getSize()));

        second.show();
        OnSwing.run(() -> shown.dispatchEvent(new WindowEvent(shown, WindowEvent.WINDOW_CLOSING)));
        assertFalse(first.isOpen());
        assertFalse(second.isOpen());
        assertEquals(3, closes.get());
        OnSwing.run(() -> assertFalse(shown.isDisplayable()));

        for (Window window : List.of(first, second)) {
            window.show();
            java.awt.Window reopened = await(window == first ? "Tape 1" : "Tape 2");
            OnSwing.await("the first size", () -> alone.equals(reopened.getSize()));
            window.close();
        }
    }

    @Test
    public void testDockingIgnoresOldSizeReportedByWindowManager() throws Exception {
        showOwner();
        Window first = tape("Tape 1");
        Window second = tape("Tape 2");
        first.show();
        java.awt.Window shown = await("Tape 1");

        OnSwing.run(() -> { // in one event, so an answer of the real window manager does not change the layout
            Container content = ((RootPaneContainer) shown).getContentPane();
            Dimension alone = content.getSize();

            reportOldSizeOnce(shown, content);
            second.show();
            assertTrue("Room for both", content.getWidth() > 2 * alone.width);
            assertTrue("Room for headers", content.getHeight() > alone.height);

            reportOldSizeOnce(shown, content);
            second.close();
            assertEquals(alone, content.getSize());
        });
    }

    /**
     * Returns the window to its current size right after the next change, as if an older answer of the window manager came.
     */
    private static void reportOldSizeOnce(java.awt.Window window, Container content) {
        Dimension old = window.getSize();
        content.addHierarchyBoundsListener(new HierarchyBoundsAdapter() {
            @Override
            public void ancestorResized(HierarchyEvent e) {
                content.removeHierarchyBoundsListener(this);
                window.setSize(old);
            }
        });
    }

    @Test
    public void testUserUndocksWindowAndDocksItBack() throws Exception {
        Window first = tape("Tape 1");
        Window second = tape("Tape 2");
        first.show();
        second.show();
        java.awt.Window dock = await("Tape 1, Tape 2");
        OnSwing.run(() -> assertTrue(dockButton(dock, 1).isSelected()));

        OnSwing.run(() -> dockButton(dock, 1).doClick(0));
        java.awt.Window undocked = await("Tape 2");
        assertSame(dock, await("Tape 1"));

        // The user wants the undocked window alone
        tape("Tape 3").show();
        assertSame(dock, await("Tape 1, Tape 3"));

        OnSwing.run(() -> {
            assertFalse(dockButton(undocked, 0).isSelected());
            dockButton(undocked, 0).doClick(0);
        });
        assertSame(dock, await("Tape 1, Tape 3, Tape 2"));
        OnSwing.run(() -> assertFalse(undocked.isDisplayable()));
        assertTrue(second.isOpen());
    }

    @Test
    public void testUndockedWindowsCanDockToEachOther() throws Exception {
        Window first = tape("Tape 1");
        first.show();
        tape("Tape 2").show();
        java.awt.Window dock = await("Tape 1, Tape 2");
        OnSwing.run(() -> dockButton(dock, 1).doClick(0));
        java.awt.Window undocked = await("Tape 2");
        OnSwing.run(() -> assertTrue(dockButton(undocked, 0).isShowing()));

        first.close();
        OnSwing.run(() -> assertEquals("Nothing to dock to", List.of(), OnSwing.find(undocked, JToggleButton.class)));

        first.show();
        java.awt.Window alone = await("Tape 1");
        OnSwing.run(() -> dockButton(alone, 0).doClick(0));
        assertSame(undocked, await("Tape 2, Tape 1"));
    }

    @Test
    public void testKeysGoToTheDockedWindowUsedLast() throws Exception {
        List<String> got = new CopyOnWriteArrayList<>();
        for (String title : List.of("Tape 1", "Tape 2")) {
            Window window = tape(title).onKey(focusRecorder(title, got));
            window.toolbar().button("Save", () -> got.add("save " + title)).shortcut(Key.ctrl('S'));
            window.show();
        }
        java.awt.Window shown = await("Tape 1, Tape 2");
        List<DockPane> panes = OnSwing.call(() -> OnSwing.find(shown, DockPane.class));
        awaitFocus(panes.get(1));

        for (int i : new int[]{0, 1}) {
            DockPane pane = panes.get(i);
            got.clear();
            OnSwing.run(() -> pane.dispatchEvent(
                    new MouseEvent(pane, MouseEvent.MOUSE_PRESSED, 0, 0, 1, 1, 1, false)
            ));
            awaitFocus(pane);
            OnSwing.run(() -> SwingUtilities.processKeyBindings(new java.awt.event.KeyEvent(
                    pane, KEY_PRESSED, 0, InputEvent.CTRL_DOWN_MASK, VK_S, 'S'
            )));
            assertEquals(List.of("lost Tape " + (2 - i), "gained Tape " + (i + 1), "save Tape " + (i + 1)), got);
        }
    }

    private static void awaitFocus(DockPane pane) throws Exception {
        OnSwing.await("focus in " + pane.getWidget().getTitle(), () -> {
            Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getPermanentFocusOwner();
            return owner != null && DockPane.of(owner) == pane;
        });
    }

    /**
     * Shows a main window. Tiling window managers choose the size of windows without an owner.
     */
    private void showOwner() throws Exception {
        OnSwing.run(() -> {
            owner = new JFrame("Main");
            owner.setVisible(true);
        });
        display.setOwner(owner);
    }

    /**
     * The window is higher than the smallest one which Sway allows.
     */
    private Window tape(String title) {
        Window window = windows.window(title).dock("tapes");
        window.textField("Symbol");
        window.textField("Speed");
        return window;
    }

    private static JToggleButton dockButton(java.awt.Window window, int pane) {
        return OnSwing.findOne(OnSwing.find(window, DockPane.class).get(pane), JToggleButton.class);
    }

    private static KeyListener focusRecorder(String name, List<String> events) {
        return new KeyListener() {
            @Override
            public boolean keyChanged(KeyEvent event) {
                return false;
            }

            @Override
            public void focusGained() {
                events.add("gained " + name);
            }

            @Override
            public void focusLost() {
                events.add("lost " + name);
            }
        };
    }

    private static java.awt.event.KeyEvent press(Component source, int keyCode, char keyChar) {
        return new java.awt.event.KeyEvent(source, KEY_PRESSED, 0, 0, keyCode, keyChar);
    }

    private static java.awt.Window await(String title) throws Exception {
        java.awt.Window[] found = new java.awt.Window[1];
        OnSwing.await("window " + title, () -> {
            for (java.awt.Window window : java.awt.Window.getWindows()) {
                if (window.isShowing() && title.equals(titleOf(window))) {
                    found[0] = window;
                    return true;
                }
            }
            return false;
        });
        return found[0];
    }

    private static String titleOf(java.awt.Window window) {
        if (window instanceof Frame) {
            return ((Frame) window).getTitle();
        }
        return (window instanceof Dialog) ? ((Dialog) window).getTitle() : null;
    }
}
