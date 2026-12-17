/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.debugger.DebugTableModel;
import net.emustudio.application.gui.debugger.EmulatorPanel;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import javax.swing.*;
import java.awt.EventQueue;
import java.awt.Toolkit;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ExitActionTest extends AbstractSwingTest {
    private final List<String> shutdown = new CopyOnWriteArrayList<>();

    @Test
    public void exitIgnoresWindowInputUntilExecutionStopsThenDisposesViewsBeforeClosingMachine() throws Exception {
        CompletableFuture<Void> stopped = new CompletableFuture<>();
        CountDownLatch exited = new CountDownLatch(1);
        JFrame window = showFrame(onEdt(JFrame::new));
        AtomicInteger windowClicks = new AtomicInteger();
        AtomicInteger otherWindowClicks = new AtomicInteger();
        JButton windowButton = clickCounter(window, windowClicks);
        JButton otherWindowButton = clickCounter(showFrame(onEdt(JFrame::new)), otherWindowClicks);
        runOnEdt(() -> window.setVisible(true));
        ExitAction action = new ExitAction(window, () -> true, executionStoppedBy(stopped),
                record("close machine"), record("dispose views"), exited::countDown);

        runOnEdt(() -> action.actionPerformed(null));
        press(windowButton);
        press(otherWindowButton);

        assertFalse(onEdt(action::isEnabled));
        // Disabling the native window would synchronously repaint it on X11.
        assertTrue(onEdt(window::isEnabled));
        assertTrue(onEdt(window::isVisible));
        assertEquals(0, windowClicks.get());
        assertEquals(1, otherWindowClicks.get());
        assertEquals(List.of("stop execution"), shutdown);

        stopped.complete(null);

        assertTrue(exited.await(5, TimeUnit.SECONDS));
        press(windowButton);
        assertEquals(1, windowClicks.get());
        assertEquals(List.of("stop execution", "dispose views", "close machine"), shutdown);
    }

    @Test
    public void failedStopReportsErrorAndRestoresWindowWithoutClosingMachine() {
        CompletableFuture<Void> stopped = new CompletableFuture<>();
        JFrame window = showFrame(onEdt(JFrame::new));
        runOnEdt(() -> window.setVisible(true));
        EventQueue originalQueue = onEdt(() -> Toolkit.getDefaultToolkit().getSystemEventQueue());
        ExitAction action = new ExitAction(window, () -> true, executionStoppedBy(stopped),
                record("close machine"), record("dispose views"), record("exit"));
        runOnEdt(() -> action.actionPerformed(null));

        stopped.completeExceptionally(new IllegalStateException("Could not close execution"));
        JDialog error = waitForWindow(JDialog.class, dialog -> "Exit".equals(dialog.getTitle()));

        assertTrue(onEdt(window::isVisible));
        assertTrue(onEdt(window::isEnabled));
        assertTrue(onEdt(action::isEnabled));
        assertSame(originalQueue, onEdt(() -> Toolkit.getDefaultToolkit().getSystemEventQueue()));
        assertEquals(List.of("stop execution"), shutdown);
        runOnEdt(error::dispose);
    }

    @Test
    public void unconfirmedSaveCancelsExit() {
        ExitAction action = new ExitAction(onEdt(JFrame::new), () -> false, executionStoppedBy(new CompletableFuture<>()),
                record("close machine"), record("dispose views"));

        runOnEdt(() -> action.actionPerformed(null));

        assertEquals(List.of(), shutdown);
        assertTrue(onEdt(action::isEnabled));
    }

    @Test
    public void memoryNotificationQueuedDuringMachineCloseDoesNotReachDisposedDebugTable() throws Exception {
        VirtualComputer computer = mock(VirtualComputer.class);
        MemoryContext<?> memory = mock(MemoryContext.class);
        DebugTableModel debugTable = mock(DebugTableModel.class);
        JFrame window = showFrame(onEdt(JFrame::new));
        EmulatorPanel panel = onEdt(() -> new EmulatorPanel(window, computer, debugTable,
                mock(Dialogs.class), null, memory, position -> {}, new EmuStudioGui()));
        ArgumentCaptor<MemoryContext.MemoryListener> memoryListener = ArgumentCaptor.forClass(MemoryContext.MemoryListener.class);
        verify(memory).addMemoryListener(memoryListener.capture());
        clearInvocations(memory, debugTable);
        doAnswer(call -> {
            assertFalse("Machine close must not block Swing", SwingUtilities.isEventDispatchThread());
            // A memory plugin may deliver a notification it captured before the listener was removed.
            memoryListener.getValue().memoryContentChanged(0, 0);
            return null;
        }).when(computer).close();
        CountDownLatch exited = new CountDownLatch(1);
        ExitAction action = new ExitAction(window, () -> true, null, computer::close, () -> {
            assertTrue("Views must be disposed on Swing", SwingUtilities.isEventDispatchThread());
            panel.close();
            window.dispose();
        }, exited::countDown);

        runOnEdt(() -> action.actionPerformed(null));

        assertTrue(exited.await(5, TimeUnit.SECONDS));
        runOnEdt(() -> {});
        verify(memory).removeMemoryListener(memoryListener.getValue());
        verify(debugTable, never()).memoryChanged(anyInt(), anyInt());
    }

    private EmulationController executionStoppedBy(CompletableFuture<Void> stopped) {
        EmulationController controller = mock(EmulationController.class);
        when(controller.closeAsync()).thenAnswer(call -> {
            shutdown.add("stop execution");
            return stopped;
        });
        return controller;
    }

    private Runnable record(String step) {
        return () -> shutdown.add(step);
    }

    private JButton clickCounter(JFrame window, AtomicInteger clicks) {
        return onEdt(() -> {
            JButton button = new JButton();
            button.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent event) {
                    clicks.incrementAndGet();
                }
            });
            window.add(button);
            return button;
        });
    }

    private void press(JButton button) {
        Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(new MouseEvent(button,
                MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, 1, 1, 1, false, MouseEvent.BUTTON1));
        runOnEdt(() -> {});
    }
}
