/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import net.emustudio.application.emulation.debugger.UserAnnotations;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.plugin.cpu.CPU;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import javax.swing.event.ListDataEvent;
import javax.swing.event.ListDataListener;
import java.awt.Container;
import java.awt.Rectangle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static net.emustudio.application.gui.debugger.DebuggerWorkspace.*;
import static org.junit.Assert.*;

public class AnnotationSearchPanelTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void searchListsOnlyUserEntriesAndKeepsSelectionWhenTheEntryIsReplaced() throws Exception {
        MemoryAnnotations.Entry initial = new MemoryAnnotations.Entry(UserAnnotations.OWNER, 100, 1, 4,
                "CODE", "original", null);
        MemoryAnnotations.Entry replacement = new MemoryAnnotations.Entry(UserAnnotations.OWNER, 100, 1, 4,
                "CODE", "updated", null);
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(8, session -> {
            session.annotationEngine.replaceOwner(UserAnnotations.OWNER, List.of(initial));
            session.annotationEngine.replaceOwner(42, List.of(new MemoryAnnotations.Entry(42, 1, 1, 4,
                    "label", "compiler label", null)));
        })) {
            onEdt(() -> {
                JList<MemoryAnnotations.Entry> results = workspace.annotationResults();
                assertEquals(1, results.getModel().getSize());
                assertSame(initial, results.getModel().getElementAt(0));
                results.setSelectedIndex(0);

                workspace.session.annotationEngine.replaceOwner(UserAnnotations.OWNER, List.of(replacement));
                workspace.panel.stepCompleted();
                flushUiEvents();

                assertSame(replacement, results.getSelectedValue());

                workspace.annotationSearch().setText("compiler");

                assertEquals(0, results.getModel().getSize());

                workspace.annotationSearch().setText("updated");

                assertEquals(1, results.getModel().getSize());
                assertSame(replacement, results.getModel().getElementAt(0));
            });
        }
    }

    @Test
    public void resultsChangeOnlyForAnnotationChangesOnTheEdtAndStopAfterClose() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(8, session ->
                session.annotations().add(new UserAnnotations.Entry(0, "start", "CODE")))) {
            AtomicInteger changes = new AtomicInteger();
            AtomicReference<JList<MemoryAnnotations.Entry>> results = new AtomicReference<>();
            onEdt(() -> {
                results.set(workspace.annotationResults());
                results.get().setSelectedIndex(0);
                results.get().getModel().addListDataListener(countingOnEdt(changes));

                workspace.panel.stepCompleted();
                flushUiEvents();

                assertEquals(0, changes.get());
                assertEquals(0, results.get().getSelectedIndex());
            });

            // Annotations may change from a compiler or another worker, without a CPU step.
            workspace.session.annotations().add(new UserAnnotations.Entry(1, "next", "CODE"));

            onEdt(() -> {
                JList<MemoryAnnotations.Entry> list = results.get();
                assertTrue(changes.get() > 0);
                assertEquals(2, list.getModel().getSize());
                assertEquals(0, list.getSelectedIndex());

                workspace.annotationSearch().setText("next");

                assertEquals(1, list.getModel().getSize());
                assertEquals("next", list.getModel().getElementAt(0).text);

                workspace.session.annotations().add(new UserAnnotations.Entry(2, "next again", "CODE"));
                workspace.panel.close();
                changes.set(0);
                flushUiEvents();

                assertEquals(0, changes.get());
                assertEquals(1, list.getModel().getSize());
            });
        }
    }

    @Test
    public void clickingTheEmptySearchShowsAllAnnotationsAndClickingOneNavigatesToIt() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(16, withFirstAndSecond())) {
            onEdt(() -> {
                Container listing = workspace.tab("Debugger");
                JTextField search = workspace.annotationSearch();
                JToolBar toolbar = (JToolBar) SwingUtilities.getAncestorOfClass(JToolBar.class, search);
                assertSame(toolbar, SwingUtilities.getAncestorOfClass(JToolBar.class, button(listing, "Save annotations")));
                inFrame(workspace.panel, 900, 600, frame -> {
                    JPopupMenu popup = search.getComponentPopupMenu();
                    JList<MemoryAnnotations.Entry> results = workspace.annotationResults();

                    click(search, 5, 5, 1);

                    assertTrue(popup.isVisible());
                    assertEquals(2, results.getModel().getSize());
                    assertEquals("first", results.getModel().getElementAt(0).text);
                    assertEquals("second", results.getModel().getElementAt(1).text);

                    results.setSelectedIndex(1);
                    Rectangle second = results.getCellBounds(1, 1);
                    click(results, second.x + 2, second.y + 2, 1);

                    assertFalse(popup.isVisible());
                    assertEquals(8, workspace.selectedAddress());
                });
            });
        }
    }

    @Test
    public void keyboardPreviewsResultsAndEnterActivatesTheChosenOne() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(16, withFirstAndSecond())) {
            List<Integer> visits = new ArrayList<>();
            onEdt(() -> inFrame(workspace.panel, 560, 420, frame -> {
                workspace.tab("Debugger");
                workspace.panel.setAddressSelectionListener(visits::add);
                JTextField search = workspace.annotationSearch();
                JPopupMenu popup = search.getComponentPopupMenu();
                JList<MemoryAnnotations.Entry> results = workspace.annotationResults();

                pressKey(search, "DOWN");
                pressKey(search, "DOWN");

                assertTrue(popup.isVisible());
                assertEquals(1, results.getSelectedIndex());
                assertTrue(visits.isEmpty());

                search.postActionEvent();

                assertFalse(popup.isVisible());
                assertEquals(List.of(8), visits);
                assertEquals(8, workspace.selectedAddress());

                pressKey(search, "UP");

                assertTrue(popup.isVisible());
                assertEquals(0, results.getSelectedIndex());

                pressKey(search, "ESCAPE");

                assertFalse(popup.isVisible());
                assertEquals(List.of(8), visits);
                assertEquals("", search.getText());

                pressKey(search, "DOWN");
                search.postActionEvent();
                pressKey(search, "DOWN");
                pressKey(search, "UP");
                search.postActionEvent();

                assertFalse(popup.isVisible());
                assertEquals(List.of(8, 8, 3), visits);
            }));
        }
    }

    @Test
    public void emptyResultsIgnoreActivationAndClosedSearchStaysInactive() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(16)) {
            workspace.session.annotations().add(new UserAnnotations.Entry(-1, 3, 4, "first", "CODE"));
            List<Integer> visits = new ArrayList<>();
            onEdt(() -> inFrame(workspace.panel, 560, 420, frame -> {
                workspace.tab("Debugger");
                workspace.panel.setAddressSelectionListener(visits::add);
                JTextField search = workspace.annotationSearch();
                JPopupMenu popup = search.getComponentPopupMenu();

                search.setText("missing");
                pressKey(search, "DOWN");
                pressKey(search, "UP");
                search.postActionEvent();

                assertEquals(0, workspace.annotationResults().getModel().getSize());
                assertTrue(visits.isEmpty());

                pressKey(search, "ESCAPE");

                assertEquals("missing", search.getText());

                search.setText("");
                pressKey(search, "DOWN");
                assertTrue(popup.isVisible());

                workspace.panel.close();

                assertFalse(popup.isVisible());

                search.postActionEvent();
                search.setText("first");
                click(search, 5, 5, 1);

                assertFalse(popup.isVisible());
                assertTrue(visits.isEmpty());
            }));
        }
    }

    @Test
    public void editorDialogCreatesAndEditsOverlappingRangesIndependently() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(8)) {
            onEdt(() -> {
                Container listing = workspace.tab("Debugger");
                assertFalse(button(listing, "Edit selected annotation").isEnabled());

                saveAnnotation(listing, "New annotation", "Annotate inspected address", dialog -> {
                    JComboBox<?> kind = (JComboBox<?>) component(dialog, JLabel.class, "Type").getLabelFor();
                    assertEquals(2, kind.getItemCount());
                    assertEquals("Code", kind.getItemAt(0));
                    assertEquals("Data", kind.getItemAt(1));
                    assertEquals("Code", kind.getSelectedItem());
                    field(dialog, "From:").setText("0x0001");
                    field(dialog, "To:").setText("0x0004");
                    field(dialog, "Label").setText("first");
                });
                saveAnnotation(listing, "New annotation", "Annotate inspected address", dialog -> {
                    field(dialog, "From:").setText("0x0002");
                    field(dialog, "To:").setText("0x0005");
                    field(dialog, "Label").setText("second");
                });
                JList<MemoryAnnotations.Entry> results = workspace.annotationResults();
                assertEquals(2, results.getModel().getSize());
                results.setSelectedIndex(results.getModel().getElementAt(0).text.equals("first") ? 0 : 1);

                saveAnnotation(listing, "Edit annotation", "Edit selected annotation", dialog -> {
                    field(dialog, "To:").setText("0x0006");
                    field(dialog, "Label").setText("updated");
                });
            });

            List<UserAnnotations.Entry> entries = workspace.session.annotations().entries();
            assertEquals(2, entries.size());
            UserAnnotations.Entry updated = labelled(entries, "updated");
            UserAnnotations.Entry second = labelled(entries, "second");
            assertEquals(1, updated.address);
            assertEquals(7, updated.end);
            assertEquals("CODE", updated.kind);
            assertEquals(2, second.address);
            assertEquals(6, second.end);
        }
    }

    @Test
    public void annotationsCanBeCreatedAndEditedWhileCpuRuns() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(8)) {
            workspace.machine.state(CPU.RunState.STATE_RUNNING);
            onEdt(() -> {
                Container listing = workspace.tab("Debugger");
                assertTrue(button(listing, "Annotate inspected address").isEnabled());
                saveAnnotation(listing, "New annotation", "Annotate inspected address", dialog -> {
                    field(dialog, "From:").setText("0x0002");
                    field(dialog, "To:").setText("0x0003");
                    field(dialog, "Label").setText("live");
                });
            });

            onEdt(() -> {
                assertTrue(workspace.annotationSearch().isEnabled());
                JList<MemoryAnnotations.Entry> results = workspace.annotationResults();
                assertEquals(1, results.getModel().getSize());
                results.setSelectedIndex(0);
                assertTrue(button(workspace.panel, "Edit selected annotation").isEnabled());
                assertTrue(button(workspace.panel, "Delete selected annotation").isEnabled());

                saveAnnotation(workspace.panel, "Edit annotation", "Edit selected annotation",
                        dialog -> field(dialog, "Label").setText("updated live"));
            });

            assertEquals("updated live", workspace.session.annotations().get(2).label);
            assertEquals(4, workspace.session.annotations().get(2).end);
            assertEquals(CPU.RunState.STATE_RUNNING, workspace.machine.execution.getRunState());
        }
    }

    @Test
    public void navigatingToAnAnnotationReplacesTheUnsavedDraftAndEscapeClosesTheEditor() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(2)) {
            workspace.session.annotations().add(new UserAnnotations.Entry(-1, 1, 2, "saved", "CODE"));
            List<Integer> visits = new ArrayList<>();
            onEdt(() -> {
                workspace.panel.setAddressSelectionListener(visits::add);
                Container listing = workspace.tab("Debugger");
                withDialog("New annotation", () -> button(listing, "Annotate inspected address").doClick(0), dialog -> {
                    field(dialog, "Label").setText("discarded");
                    workspace.annotationSearch().setText("saved");

                    workspace.annotationSearch().postActionEvent();

                    assertEquals(0, workspace.annotationResults().getSelectedIndex());
                    assertTrue(button(listing, "Edit selected annotation").isEnabled());
                    assertTrue(button(listing, "Delete selected annotation").isEnabled());
                    assertEquals(List.of(1), visits);
                    assertEquals("saved", field(dialog, "Label").getText());

                    pressEscape(dialog.getRootPane());

                    assertFalse(dialog.isShowing());
                });
            });

            assertNull(workspace.session.annotations().get(0));
        }
    }

    @Test
    public void toolbarSavesAndReopensUserAnnotationsWithoutDuplicates() throws Exception {
        Path file = temporary.getRoot().toPath().resolve("annotations.properties");
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(16)) {
            workspace.session.annotations().add(new UserAnnotations.Entry(-1, 3, 5, "buffer", "DATA"));
            workspace.machine.state(CPU.RunState.STATE_RUNNING);

            onEdt(() -> chooseFile(workspace.panel, "Save annotations", file));

            assertTrue(Files.isRegularFile(file));

            workspace.session.annotations().entries().forEach(workspace.session.annotations()::remove);
            onEdt(() -> chooseFile(workspace.panel, "Open annotations", file));
            onEdt(() -> chooseFile(workspace.panel, "Open annotations", file));

            assertEquals("buffer", workspace.session.annotations().get(3).label);
            assertEquals(1, workspace.session.annotations().entries().size());
        }
    }

    private static DebuggerWorkspace.Setup withFirstAndSecond() {
        return session -> {
            session.annotations().add(new UserAnnotations.Entry(-1, 3, 4, "first", "CODE"));
            session.annotations().add(new UserAnnotations.Entry(-1, 8, 9, "second", "DATA"));
        };
    }

    private static UserAnnotations.Entry labelled(List<UserAnnotations.Entry> entries, String label) {
        return entries.stream().filter(entry -> entry.label.equals(label)).findFirst().orElseThrow();
    }

    private static JTextField field(Container dialog, String label) {
        return (JTextField) component(dialog, JLabel.class, label).getLabelFor();
    }

    private static void saveAnnotation(Container listing, String title, String opener, Consumer<JDialog> edit) {
        withDialog(title, () -> button(listing, opener).doClick(0), dialog -> {
            edit.accept(dialog);
            button(dialog, "Save annotation").doClick(0);
            assertFalse("Annotation dialog closes after save", dialog.isShowing());
        });
    }

    private static void chooseFile(Container panel, String action, Path file) {
        withDialog(action, () -> button(panel, action).doClick(0), dialog -> {
            JFileChooser chooser = component(dialog, JFileChooser.class, null);
            chooser.setSelectedFile(file.toFile());
            chooser.approveSelection();
        });
    }

    private static ListDataListener countingOnEdt(AtomicInteger changes) {
        return new ListDataListener() {
            @Override
            public void intervalAdded(ListDataEvent event) {
                changed();
            }

            @Override
            public void intervalRemoved(ListDataEvent event) {
                changed();
            }

            @Override
            public void contentsChanged(ListDataEvent event) {
                changed();
            }

            private void changed() {
                assertTrue(SwingUtilities.isEventDispatchThread());
                changes.incrementAndGet();
            }
        };
    }
}
