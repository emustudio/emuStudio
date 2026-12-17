/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.TestCpu;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.emulation.debugger.DebuggerTestMachine;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;

import javax.swing.*;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.SecondaryLoop;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.lang.reflect.InvocationTargetException;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Debugger panel wired to a {@link DebuggerTestMachine} the way the main window wires it. */
final class DebuggerWorkspace implements AutoCloseable {
    private static final long DIALOG_TIMEOUT_MILLIS = 5000;

    final DebuggerTestMachine machine;
    final DebuggerSession session;
    final AtomicInteger breakpointChanges = new AtomicInteger();
    final AtomicReference<SourceCodePosition> sourcePosition = new AtomicReference<>();
    DebuggerPanel panel;
    DebugTableImpl table;

    @FunctionalInterface
    interface Setup {
        void accept(DebuggerSession session) throws Exception;
    }

    @FunctionalInterface
    interface EdtAction {
        void run() throws Exception;
    }

    private DebuggerWorkspace(byte[] memory, Config settings) throws Exception {
        machine = new DebuggerTestMachine(new byte[][] {memory}, memory.length);
        Decoder decoder = mock(Decoder.class);
        when(decoder.decode(anyInt())).thenAnswer(call -> nop(call.getArgument(0)));
        when(machine.cpu.getDecoder()).thenReturn(decoder);
        session = machine.session(settings);
    }

    static DebuggerWorkspace open(int memorySize) throws Exception {
        return open(new byte[memorySize], null, session -> {});
    }

    static DebuggerWorkspace open(int memorySize, Setup setup) throws Exception {
        return open(new byte[memorySize], null, setup);
    }

    static DebuggerWorkspace open(byte[] memory, Setup setup) throws Exception {
        return open(memory, null, setup);
    }

    static DebuggerWorkspace open(byte[] memory, Config settings, Setup setup) throws Exception {
        DebuggerWorkspace workspace = new DebuggerWorkspace(memory, settings);
        try {
            setup.accept(workspace.session);
            onEdt(workspace::build);
            onEdt(() -> {});
            return workspace;
        } catch (Exception | AssertionError failure) {
            workspace.close();
            throw failure;
        }
    }

    private void build() {
        DebugTableModel model = new DebugTableModel();
        model.setCPU(machine.cpu, TestCpu.context(machine.cpu));
        model.setMaxRows(3);
        table = new DebugTableImpl(model);
        JPanel instructions = new JPanel(new BorderLayout());
        instructions.add(new JScrollPane(table));
        panel = new DebuggerPanel(session, machine.execution, table, instructions,
                sourcePosition::set, breakpointChanges::incrementAndGet, new EmuStudioGui());
        PagesPanel pages = new PagesPanel(model, mock(Dialogs.class), new EmuStudioGui());
        instructions.add(pages, BorderLayout.SOUTH);
        panel.addInstructionAnnotations(pages.toolbar());
    }

    @Override
    public void close() throws Exception {
        if (panel != null) onEdt(panel::close);
        machine.execution.close();
        session.close();
    }

    DebugTableModel model() {
        return table.instructionModel();
    }

    int selectedAddress() {
        return model().getLocationAt(table.getSelectedRow());
    }

    Container tab(String title) {
        JTabbedPane tabs = component(panel, JTabbedPane.class, "debuggerViews");
        tabs.setSelectedIndex(tabs.indexOfTab(title));
        return (Container) tabs.getSelectedComponent();
    }

    JTextField annotationSearch() {
        return component(panel, JTextField.class, "Search annotations");
    }

    @SuppressWarnings("unchecked")
    JList<MemoryAnnotations.Entry> annotationResults() {
        return component(annotationSearch().getComponentPopupMenu(), JList.class, "Annotations");
    }

    static DecodedInstruction nop(int address) {
        return DecodedInstruction.of(address, 1, "NOP", "00");
    }

    static void observed(DebuggerSession session, int address, OptionalInt next) {
        session.afterStep(true, Optional.of(nop(address)), next, Optional.empty());
    }

    /** Runs the action on the EDT and rethrows its failure as is. */
    static void onEdt(EdtAction action) throws Exception {
        AtomicReference<Exception> failure = new AtomicReference<>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    action.run();
                } catch (Exception error) {
                    failure.set(error);
                }
            });
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof Error) throw (Error) error.getCause();
            throw error;
        }
        if (failure.get() != null) throw failure.get();
    }

    /** Runs the events already queued on the EDT; must be called on the EDT. */
    static void flushUiEvents() {
        SecondaryLoop loop = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
        SwingUtilities.invokeLater(loop::exit);
        Timer timeout = new Timer(5000, event -> loop.exit());
        timeout.setRepeats(false);
        timeout.start();
        try {
            loop.enter();
        } finally {
            timeout.stop();
        }
    }

    /**
     * Clicks {@code opener}, waits for the modal dialog titled {@code title}, lets {@code drive} use it,
     * then disposes it. Dialogs still open after five seconds are disposed and fail the test.
     */
    static void withDialog(String title, Runnable opener, Consumer<JDialog> drive) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean opened = new AtomicBoolean();
        long deadline = System.currentTimeMillis() + DIALOG_TIMEOUT_MILLIS;
        Timer timer = new Timer(20, event -> {
            JDialog dialog = showingDialog(title);
            if (dialog == null && System.currentTimeMillis() < deadline) return;
            ((Timer) event.getSource()).stop();
            if (dialog == null) {
                failure.set(new AssertionError("Timed out waiting for dialog: " + title));
                for (Window window : Window.getWindows()) if (window instanceof JDialog) window.dispose();
                return;
            }
            opened.set(true);
            try {
                drive.accept(dialog);
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                dialog.dispose();
            }
        });
        timer.start();
        try {
            opener.run();
        } finally {
            timer.stop();
        }
        if (failure.get() != null) throw new AssertionError(failure.get());
        assertTrue("Expected dialog: " + title, opened.get());
    }

    private static JDialog showingDialog(String title) {
        for (Window window : Window.getWindows())
            if (window instanceof JDialog && window.isShowing() && title.equals(((JDialog) window).getTitle()))
                return (JDialog) window;
        return null;
    }

    static AbstractButton button(Container root, String name) {
        return component(root, AbstractButton.class, name);
    }

    /** Finds a component by name, accessible name or tooltip. */
    static <T extends Component> T component(Container root, Class<T> type, String name) {
        T found = findComponent(root, type, name);
        if (found == null) throw new AssertionError("Missing " + type.getSimpleName() + ": " + name);
        return found;
    }

    static <T extends Component> T findComponent(Container root, Class<T> type, String name) {
        for (Component child : root.getComponents()) {
            if (type.isInstance(child) && (name == null || hasName(child, name))) return type.cast(child);
            if (child instanceof Container) {
                T nested = findComponent((Container) child, type, name);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    private static boolean hasName(Component component, String name) {
        if (name.equals(component.getName())) return true;
        if (!(component instanceof JComponent)) return false;
        JComponent swing = (JComponent) component;
        return name.equals(swing.getAccessibleContext().getAccessibleName()) || name.equals(swing.getToolTipText());
    }

    static String rowTooltip(JTable table, int row) {
        return ((JComponent) table.prepareRenderer(table.getCellRenderer(row, 0), row, 0)).getToolTipText();
    }

    static <T> String rowTooltip(JList<T> list, int row) {
        return ((JComponent) list.getCellRenderer().getListCellRendererComponent(
                list, list.getModel().getElementAt(row), row, false, false)).getToolTipText();
    }

    static void showPopup(JPopupMenu popup) {
        for (PopupMenuListener listener : popup.getPopupMenuListeners())
            listener.popupMenuWillBecomeVisible(new PopupMenuEvent(popup));
    }

    /** Shows {@code content} in a frame while {@code test} runs; must be called on the EDT. */
    static void inFrame(Container content, int width, int height, Consumer<JFrame> test) {
        JFrame frame = new JFrame();
        try {
            frame.setContentPane(content);
            frame.setSize(width, height);
            frame.setVisible(true);
            test.accept(frame);
        } finally {
            frame.dispose();
        }
    }

    static void click(JComponent component, int x, int y, int clicks) {
        component.dispatchEvent(new MouseEvent(component, MouseEvent.MOUSE_CLICKED, 0, 0,
                x, y, clicks, false, MouseEvent.BUTTON1));
    }

    static void rightClick(JComponent component, int x, int y) {
        component.dispatchEvent(new MouseEvent(component, MouseEvent.MOUSE_RELEASED, 0, 0,
                x, y, 1, true, MouseEvent.BUTTON3));
    }

    static void pressKey(JComponent component, String key) {
        Object binding = component.getInputMap().get(KeyStroke.getKeyStroke(key));
        assertNotNull("Missing key binding: " + key, binding);
        Action action = component.getActionMap().get(binding);
        assertNotNull("Missing key action: " + key, action);
        action.actionPerformed(new ActionEvent(component, ActionEvent.ACTION_PERFORMED, key));
    }

    static void pressEscape(JRootPane root) {
        KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
        Object binding = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(escape);
        root.getActionMap().get(binding).actionPerformed(new ActionEvent(root, 0, "escape"));
    }
}
