/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui;

import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Window;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class PluginWindowsTest {
    private final RecordingDisplay display = new RecordingDisplay();
    private final PluginWindows windows = new PluginWindows(display);

    @Test
    public void testClosingTellsPluginOnce() {
        AtomicInteger closes = new AtomicInteger();
        Window window = windows.window("w").onClose(closes::incrementAndGet);

        window.show();
        assertTrue(window.isOpen());
        window.close();
        window.close();

        assertFalse(window.isOpen());
        assertEquals(1, closes.get());
        assertEquals(List.of(window), display.shown);
        assertEquals(List.of(window), display.closed);
    }

    @Test
    public void testClosingAllClosesOpenWindowsAndForbidsNewOnes() {
        AtomicInteger closes = new AtomicInteger();
        Window first = windows.window("first").onClose(closes::incrementAndGet);
        Window second = windows.window("second").onClose(closes::incrementAndGet);
        Window neverShown = windows.window("never").onClose(closes::incrementAndGet);
        first.show();
        second.show();

        windows.closeAll();
        neverShown.show();

        assertEquals(2, closes.get());
        assertFalse(first.isOpen());
        assertFalse(second.isOpen());
        assertFalse(neverShown.isOpen());
        assertEquals(1, display.syncs);
    }

    @Test(timeout = 5000)
    public void testDialogsAreNotOpenedInAutomation() {
        AtomicInteger closes = new AtomicInteger();
        PluginWindows automation = new PluginWindows(display, true);
        Window dialog = automation.dialog("Question").onClose(closes::incrementAndGet);
        Window window = automation.window("w");

        dialog.show();
        window.show();

        assertFalse(dialog.isOpen());
        assertEquals(0, closes.get());
        assertTrue(window.isOpen());
        assertEquals(List.of(window), display.shown);
    }

    @Test
    public void testWindowsAreNotShownWithoutDisplay() throws Exception {
        PluginWindows noDisplay = new PluginWindows(Display.NONE);
        Window window = noDisplay.window("w");
        window.label("text");

        window.show();

        assertFalse(window.isOpen());
        noDisplay.awaitClosed();
    }

    @Test
    public void testAwaitClosedWaitsForTheLastWindow() throws Exception {
        Window window = windows.window("w");
        window.show();
        CompletableFuture<Void> waiting = CompletableFuture.runAsync(() -> {
            try {
                windows.awaitClosed();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        });

        try {
            waiting.get(100, TimeUnit.MILLISECONDS);
            fail("Waiting ended while the window is open");
        } catch (TimeoutException expected) {
            // still open
        }
        window.close();
        waiting.get(5, TimeUnit.SECONDS);
    }

    @Test
    public void testReopenedWindowKeepsContent() {
        WindowWidget window = (WindowWidget) windows.window("w");
        Label label = window.label("old");
        label.text("new");

        window.show();
        window.close();
        window.show();

        assertEquals(1, window.getChildren().size());
        assertSame(label, window.getChildren().get(0));
        assertEquals("new", ((LabelWidget) label).getText());
    }

    @Test
    public void testPluginChangeTellsView() {
        WindowWidget window = (WindowWidget) windows.window("w");
        LabelWidget label = (LabelWidget) window.label("a");
        CountingView labelView = new CountingView();
        CountingView windowView = new CountingView();
        label.attach(labelView);
        window.attach(windowView);

        label.text("b");
        assertEquals(1, labelView.invalidations.get());
        assertEquals(0, windowView.invalidations.get());

        label.visible(false);
        assertEquals(2, labelView.invalidations.get());
        assertEquals(1, windowView.invalidations.get());

        label.detach(labelView);
        label.text("c");
        assertEquals(2, labelView.invalidations.get());
    }

    @Test
    public void testUserChangeCallsPluginButDoesNotTellView() {
        WindowWidget window = (WindowWidget) windows.window("w");
        List<String> changes = new ArrayList<>();
        TextFieldWidget field = (TextFieldWidget) window.textField("name").onChange(changes::add);
        CountingView view = new CountingView();
        field.attach(view);

        field.userEdited("abc");
        field.userEdited("abc");

        assertEquals("abc", field.getText());
        assertEquals(List.of("abc"), changes);
        assertEquals(0, view.invalidations.get());
    }

    @Test
    public void testFailingCallbacksDoNotStopTheWindow() {
        WindowWidget window = (WindowWidget) windows.window("w");
        ButtonWidget button = (ButtonWidget) window.button("b", () -> {
            throw new IllegalStateException("plugin bug");
        });
        ToggleWidget toggle = (ToggleWidget) window.toggle("t").onChange(on -> {
            throw new IllegalStateException("plugin bug");
        });
        window.onKey(event -> {
            throw new IllegalStateException("plugin bug");
        });
        window.onClose(() -> {
            throw new NoClassDefFoundError("plugin bug");
        });

        button.userPressed();
        toggle.userChanged(true);
        boolean used = window.userKey(new KeyEvent(Key.of(Key.Code.A), 'a', true));
        window.show();
        window.close();

        assertTrue(toggle.isOn());
        assertFalse(used);
        assertFalse(window.isOpen());
    }

    @Test
    public void testChangesFromManyThreadsReachTheView() throws Exception {
        WindowWidget window = (WindowWidget) windows.window("w");
        TextAreaWidget area = (TextAreaWidget) window.textArea();
        CountingView view = new CountingView();
        area.attach(view);

        List<CompletableFuture<Void>> writers = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            writers.add(CompletableFuture.runAsync(() -> {
                for (int j = 0; j < 250; j++) {
                    area.append("x");
                }
            }));
        }
        CompletableFuture.allOf(writers.toArray(new CompletableFuture[0])).get(10, TimeUnit.SECONDS);

        assertEquals(1000, area.getText().length());
        assertEquals(1000, view.invalidations.get());
    }

    static final class RecordingDisplay implements Display {
        final List<WindowWidget> shown = new ArrayList<>();
        final List<WindowWidget> closed = new ArrayList<>();
        int syncs;

        @Override
        public boolean canShowWindows() {
            return true;
        }

        @Override
        public boolean isUIThread() {
            return false;
        }

        @Override
        public boolean canShowComponents() {
            return true;
        }

        @Override
        public synchronized void show(WindowWidget window) {
            shown.add(window);
        }

        @Override
        public void close(WindowWidget window) {
            synchronized (this) {
                closed.add(window);
            }
            window.closed();
        }

        @Override
        public synchronized void sync() {
            syncs++;
        }
    }

    static final class CountingView implements View {
        final AtomicInteger invalidations = new AtomicInteger();

        @Override
        public void invalidate() {
            invalidations.incrementAndGet();
        }

        @Override
        public void focus() {
        }
    }
}
