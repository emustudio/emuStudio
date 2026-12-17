/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.framework;

import net.emustudio.application.gui.AbstractSwingTest;
import org.junit.Test;

import javax.swing.*;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;

public class InputDialogTest extends AbstractSwingTest {

    @Test
    public void okReturnsTheEditedText() throws Exception {
        CompletableFuture<Optional<String>> result = promptFor("initial");
        JDialog dialog = waitForWindow(JDialog.class, window -> "Input".equals(window.getTitle()));

        setText(findComponent(dialog, JTextField.class, field -> true), "updated");
        triggerButton(findButton(dialog, "OK"));

        assertEquals(Optional.of("updated"), result.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void cancelReturnsNothing() throws Exception {
        CompletableFuture<Optional<String>> result = promptFor("initial");
        JDialog dialog = waitForWindow(JDialog.class, window -> "Input".equals(window.getTitle()));

        triggerButton(findButton(dialog, "Cancel"));

        assertEquals(Optional.empty(), result.get(5, TimeUnit.SECONDS));
    }

    private CompletableFuture<Optional<String>> promptFor(String initialValue) {
        JFrame parent = showFrame(onEdt(JFrame::new));
        CompletableFuture<Optional<String>> result = new CompletableFuture<>();
        SwingUtilities.invokeLater(() -> result.complete(
                InputDialog.showInputDialog(parent, "Enter text", "Input", initialValue, new EmuStudioGui())));
        return result;
    }
}
