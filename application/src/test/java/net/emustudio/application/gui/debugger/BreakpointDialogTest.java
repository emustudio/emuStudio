/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.LogCapture;
import net.emustudio.application.gui.debugger.BreakpointDialog.Operation;
import net.emustudio.application.gui.debugger.BreakpointDialog.Request;
import net.emustudio.application.gui.framework.EmuStudioGui;
import org.junit.Test;

import javax.swing.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.function.Predicate;

import static org.junit.Assert.*;

public class BreakpointDialogTest extends AbstractSwingTest {

    @Test
    public void unsetIsEnabledOnlyForAnAddressWithABreakpoint() {
        BreakpointDialog dialog = openDialog(address -> address == 7, request -> false);
        JButton unset = findButton(dialog, "Unset");
        boolean enabledAtInitialAddress = onEdt(unset::isEnabled);

        setText(addressField(dialog), "8");

        assertTrue(enabledAtInitialAddress);
        assertFalse(onEdt(unset::isEnabled));
    }

    @Test
    public void setSubmitsTheParsedAddressAndCloses() {
        List<Request> submitted = new ArrayList<>();
        BreakpointDialog dialog = openDialog(address -> true, submitted::add);

        setText(addressField(dialog), "0xFF");
        triggerButton(findButton(dialog, "Set"));

        assertEquals(Operation.SET, submitted.get(0).operation);
        assertEquals(255, submitted.get(0).address);
        assertFalse(onEdt(dialog::isDisplayable));
    }

    @Test
    public void unsetSubmitsTheParsedAddressAndCloses() {
        List<Request> submitted = new ArrayList<>();
        BreakpointDialog dialog = openDialog(address -> true, submitted::add);

        setText(addressField(dialog), "21");
        triggerButton(findButton(dialog, "Unset"));

        assertEquals(Operation.UNSET, submitted.get(0).operation);
        assertEquals(21, submitted.get(0).address);
        assertFalse(onEdt(dialog::isDisplayable));
    }

    @Test
    public void invalidAddressIsReportedAndNotSubmitted() {
        List<Request> submitted = new ArrayList<>();
        BreakpointDialog dialog = openDialog(address -> true, submitted::add);
        JTextField address = addressField(dialog);

        try (LogCapture logs = new LogCapture(BreakpointDialog.class)) {
            for (String text : List.of("invalid", "-1", "0x100")) {
                setText(address, text);
                triggerButton(findButton(dialog, "Set"));

                assertEquals(text, onEdt(address::getText));
            }

            assertTrue(logs.contains("Invalid address. Enter a value from 0 to 255."));
        }
        assertEquals(List.of(), submitted);
        assertTrue(onEdt(dialog::isDisplayable));
    }

    @Test
    public void rejectedSetFromTheDefaultButtonKeepsTheDialogOpen() {
        List<Request> submitted = new ArrayList<>();
        BreakpointDialog dialog = openDialog(address -> true, request -> {
            submitted.add(request);
            return false;
        });

        triggerButton(onEdt(() -> dialog.getRootPane().getDefaultButton()));

        assertEquals(Operation.SET, submitted.get(0).operation);
        assertEquals(7, submitted.get(0).address);
        assertTrue(onEdt(dialog::isDisplayable));
        assertEquals("0x0007", onEdt(addressField(dialog)::getText));
    }

    private BreakpointDialog openDialog(IntPredicate breakpointSet, Predicate<Request> submit) {
        BreakpointDialog dialog = onEdt(() -> {
            BreakpointDialog result = new BreakpointDialog(new JFrame(), new EmuStudioGui(),
                    7, 256, breakpointSet, submit);
            result.setModal(false);
            return result;
        });
        showDialog(dialog);
        return dialog;
    }

    private JTextField addressField(BreakpointDialog dialog) {
        return findComponent(dialog, JTextField.class, field -> true);
    }
}
