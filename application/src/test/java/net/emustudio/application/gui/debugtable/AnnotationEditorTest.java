/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugtable;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.ui.AbstractContainer;
import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.ButtonWidget;
import net.emustudio.application.ui.ComponentWidget;
import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.TextFieldWidget;
import net.emustudio.application.ui.WindowWidget;
import net.emustudio.emulib.application.annotations.Annotation;
import org.junit.Before;
import org.junit.Test;

import javax.swing.*;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static net.emustudio.emulib.application.annotations.Annotations.Kind.COMMENT;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

public class AnnotationEditorTest {
    private final AnnotationStore annotations = new AnnotationStore();
    private final List<WindowWidget> shown = new ArrayList<>();
    private AnnotationEditor editor;
    private Color picked = Color.RED;

    @Before
    public void setUp() {
        Display display = mock(Display.class);
        when(display.canShowWindows()).thenReturn(true);
        when(display.canShowComponents()).thenReturn(true);
        when(display.isUIThread()).thenReturn(true);
        doAnswer(call -> shown.add(call.getArgument(0))).when(display).show(any());
        editor = new AnnotationEditor(
                new PluginWindows(display), annotations, address -> String.format("0x%04X", address), 0x100,
                initial -> picked
        );
    }

    @Test
    public void testNewAnnotationHasRangeAndPickedColor() throws Exception {
        onEdt(() -> {
            editor.add(0x10);
            field("To:").userEdited("0x1F");
            field("Text:").userEdited("loop");
            swatch().doClick();
            press("Save");
        });

        Annotation added = annotations.getUserComments(0x1F).get(0);
        assertEquals(0x10, added.getStart());
        assertEquals("loop", added.getText());
        assertEquals(Optional.of(Color.RED), annotations.getColor(added));
    }

    @Test
    public void testCancelledPickerKeepsColorAndAutomaticForgetsIt() throws Exception {
        picked = null;
        annotations.add(Annotation.ofUser(1, 3, COMMENT, "a"), Color.BLUE);

        onEdt(() -> {
            editor.edit(annotations.getUserComments(1).get(0));
            swatch().doClick();
            press("Save");
        });
        assertEquals(Optional.of(Color.BLUE), annotations.getColor(annotations.getUserComments(2).get(0)));

        onEdt(() -> {
            editor.edit(annotations.getUserComments(1).get(0));
            press("Automatic");
            press("Save");
        });
        assertEquals(Optional.empty(), annotations.getColor(annotations.getUserComments(2).get(0)));
        assertEquals(1, annotations.getAll(COMMENT).size());
    }

    @Test
    public void testInvalidRangeIsNotSaved() throws Exception {
        onEdt(() -> {
            editor.add(0x10);
            for (String last : List.of("0x100", "0x0F", "x", "")) {
                field("To:").userEdited(last);
                press("Save");
            }
        });

        assertEquals(List.of(), annotations.getAll(COMMENT));
    }

    private static void onEdt(Runnable action) throws Exception {
        SwingUtilities.invokeAndWait(action);
    }

    private JButton swatch() {
        return (JButton) find(ComponentWidget.class).get(0).getComponent();
    }

    private TextFieldWidget field(String label) {
        return find(TextFieldWidget.class).stream()
                .filter(field -> field.getLabel().equals(label)).findFirst().orElseThrow();
    }

    private void press(String text) {
        find(ButtonWidget.class).stream()
                .filter(button -> button.getText().equals(text)).findFirst().orElseThrow().userPressed();
    }

    private <T> List<T> find(Class<T> type) {
        List<T> found = new ArrayList<>();
        find(shown.get(shown.size() - 1), type, found);
        return found;
    }

    private static <T> void find(AbstractContainer<?> root, Class<T> type, List<T> found) {
        for (AbstractWidget<?> child : root.getChildren()) {
            if (type.isInstance(child)) {
                found.add(type.cast(child));
            } else if (child instanceof AbstractContainer) {
                find((AbstractContainer<?>) child, type, found);
            }
        }
    }
}
