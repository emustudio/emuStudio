/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer;

import org.junit.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class AutomationEventTest {

    @Test
    public void testStepsAreSavedAndReadBack() {
        List<String> texts = List.of(
                "LOAD_TAPE:C:\\tapes\\game: part 1.tzx", "DELAY:5", "PLAY", "STOP", "RESET", "UNLOAD");
        assertEquals(texts, AutomationEvent.parseAll(texts).stream()
                .map(AutomationEvent::serialize)
                .collect(Collectors.toList()));
        assertEquals("PLAY", AutomationEvent.parseAll(List.of("PLAY:")).get(0).serialize());
    }

    @Test
    public void testInvalidSteps() {
        for (String text : List.of(
                "", "PAUSE", "play", "LOAD_TAPE", "LOAD_TAPE: ", "DELAY", "DELAY:-1", "DELAY:x", "PLAY:1"
        )) {
            assertThrows(text, IllegalArgumentException.class, () -> AutomationEvent.parseAll(List.of(text)));

            AutomationEvent event = AutomationEvent.parseLeniently(text);
            assertFalse(text, event.isValid());
            assertEquals(text, event.serialize());
            assertEquals("Not valid: " + text, event.toString());
        }
        assertTrue(AutomationEvent.parseLeniently("DELAY:5").isValid());
    }
}
