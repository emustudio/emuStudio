/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.framework;

import net.emustudio.emulib.application.ui.Dialogs;
import org.junit.Test;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class NoDialogsGuiTest {

    @Test
    public void everyInteractionIsCancelledWithoutGui() {
        DialogsNoGui dialogs = new DialogsNoGui();

        List<Optional<?>> values = List.of(
                dialogs.readInteger("value", "Title", null),
                dialogs.readString("value", "Title", "initial"),
                dialogs.readDouble("value", "Title", 1.5),
                dialogs.chooseFile("Open", "Open", Path.of("."), true, Collections.emptyList()),
                dialogs.chooseDirectory("Dir", "Choose", null));
        Dialogs.Answer answer = dialogs.ask("confirm", "Title", Dialogs.Answer.YES);

        assertTrue(values.stream().noneMatch(Optional::isPresent));
        assertEquals(Dialogs.Answer.CANCEL, answer);
        assertEquals("[Title] Message", DialogsNoGui.formatMessage("Title", "Message"));
    }
}
