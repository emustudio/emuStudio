/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.framework.EmuStudioGui;
import org.junit.Test;

import javax.swing.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ProgressDialogTest extends AbstractSwingTest {

    @Test
    public void stopButtonCancelsAutomaticEmulationOnlyAfterAnActionAllowsIt() {
        AtomicBoolean cancelled = new AtomicBoolean();
        ProgressDialog dialog = onEdt(() -> ProgressDialog.automation(() -> cancelled.set(true), new EmuStudioGui()));
        showDialog(dialog);
        JButton stop = findButton(dialog, "Stop");
        assertFalse(onEdt(stop::isEnabled));

        runOnEdt(() -> dialog.setAction("Running diagnostics", true));
        findLabel(dialog, "Running diagnostics");
        triggerButton(stop);

        assertTrue(cancelled.get());
        assertFalse(onEdt(stop::isEnabled));
        findLabel(dialog, "Stopping emulation...");
    }
}
