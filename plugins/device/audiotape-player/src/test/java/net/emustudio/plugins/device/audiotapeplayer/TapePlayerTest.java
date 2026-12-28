/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class TapePlayerTest {
    private static final long PAUSE = 2000 * 3500;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final List<Byte> written = new ArrayList<>();
    private int releases;
    private final TapePlayer player = new TapePlayer(written::add, () -> releases++);
    private final TapeAutomation automation = new TapeAutomation(player);

    private Path tape;

    @Before
    public void setUp() throws IOException {
        tape = TapeFiles.writeTap(folder.getRoot().toPath().resolve("tape.tap"), 0xFF, 1, 2, 3);
    }

    @Test
    public void testPlaysWholeTape() throws Exception {
        player.passedCycles(PAUSE);
        player.play();
        assertEquals(TapePlayer.State.EMPTY, player.getState());

        player.load(tape);
        player.passedCycles(PAUSE);
        assertTrue("The tape does not play yet", written.isEmpty());

        player.play();
        player.passedCycles(PAUSE - 1);
        assertEquals(1, written.size());
        player.passedCycles(1);
        assertEquals(List.of((byte) 0, (byte) 1), written);
        assertEquals("PILOT", player.getEvents().get(player.getCurrentEvent()).type);

        TapeSignal signal = TapeSignal.load(tape);
        player.passedCycles(signal.getLength() - PAUSE - 1);
        assertEquals(signal.getEdgeCount(), written.size());
        assertEquals("The last edge must be seen by the program", 0, releases);
        player.passedCycles(1);
        assertEquals(TapePlayer.State.STOPPED, player.getState());
        assertEquals(100, player.getProgress());
        assertEquals(1, releases);
    }

    @Test
    public void testPlaysFromBeginningAfterStop() throws Exception {
        player.load(tape);
        player.play();
        player.passedCycles(PAUSE + 2168 * 1000);
        player.stop();
        assertEquals(1, releases);

        int count = written.size();
        player.play();
        assertEquals(0, player.getProgress());
        player.passedCycles(10);
        assertEquals(count + 1, written.size());
    }

    @Test
    public void testWrongTapeKeepsCurrentOne() throws Exception {
        player.load(tape);
        Path wrong = Files.write(folder.getRoot().toPath().resolve("wrong.tzx"), new byte[]{1, 2, 3});
        assertThrows(IOException.class, () -> player.load(wrong));
        assertEquals(tape, player.getTape().orElseThrow());

        player.eject();
        assertTrue(player.getTape().isEmpty());
        assertTrue(player.getEvents().isEmpty());
    }

    @Test
    public void testListenerCanReadThePlayerFromAnotherThread() throws Exception {
        List<TapePlayer.State> states = new ArrayList<>();
        player.setChangeListener(() -> {
            Thread reader = new Thread(() -> {
                player.stop();
                states.add(player.getState());
            });
            reader.start();
            try {
                reader.join(5000);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        });
        player.load(tape);
        assertEquals("The listener must not be called under the lock", List.of(TapePlayer.State.STOPPED), states);
    }

    @Test
    public void testAutomationPerformsStepsInEmulatedTime() throws Exception {
        List<AutomationEvent> events = AutomationEvent.parseAll(
                List.of("LOAD_TAPE:" + tape, "DELAY:2", "PLAY", "UNLOAD", "DELAY:1"));
        automation.play(events);
        assertEquals(tape, player.getTape().orElseThrow());
        assertSame(events.get(1), automation.getCurrent().orElseThrow());

        pass(2 * 3_500_000 - 1);
        assertEquals(TapePlayer.State.STOPPED, player.getState());
        pass(1);
        assertEquals(TapePlayer.State.PLAYING, player.getState());
        pass(TapeSignal.load(tape).getLength());
        assertSame(events.get(4), automation.getCurrent().orElseThrow());
        assertEquals(TapePlayer.State.EMPTY, player.getState());
        pass(3_500_000);
        assertFalse(automation.isRunning());
    }

    @Test
    public void testAutomationStopsTheTapeAndDoesNotContinueWithoutIt() throws Exception {
        automation.play(AutomationEvent.parseAll(List.of("LOAD_TAPE:" + tape, "PLAY", "UNLOAD")));
        automation.stop();
        assertEquals(TapePlayer.State.STOPPED, player.getState());
        pass(10);
        assertTrue(player.getTape().isPresent());

        Files.delete(tape);
        player.eject();
        automation.play(AutomationEvent.parseAll(List.of("LOAD_TAPE:" + tape, "DELAY:1")));
        assertFalse(automation.isRunning());
    }

    private void pass(long tstates) {
        player.passedCycles(tstates);
        automation.passedCycles(tstates);
    }
}
