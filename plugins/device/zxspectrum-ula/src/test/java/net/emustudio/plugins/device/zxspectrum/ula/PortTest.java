/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import org.junit.Test;

import static net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile.*;
import static org.junit.Assert.*;

public class PortTest {
    private static final int EAR = 0x10;
    private static final int MIC = 0x08;

    private final Keyboard keyboard = new Keyboard();
    private BusStub bus;
    private Screen screen;

    private Port createPort(ModelProfile profile) {
        bus = new BusStub(profile);
        screen = new Screen(bus, 0);
        return new Port(bus, keyboard, new Joystick(bus), screen, new Beeper(profile, AudioSink.NULL, () -> 3500000));
    }

    @Test
    public void testOutSetsBorderFromLowBits() {
        createPort(ZX_SPECTRUM_48K).write(0x00FE, (byte) 0x1D);

        assertEquals(5, screen.getBorder());
    }

    @Test
    public void testInSelectsHalfRowsByHighByte() {
        Port port = createPort(ZX_SPECTRUM_48K);
        keyboard.keyChanged(new KeyEvent(Key.of(Key.Code.V), 'v', true));
        keyboard.keyChanged(new KeyEvent(Key.of(Key.Code.B), 'b', true));

        assertEquals((byte) 0xAF, (byte) port.read(0xFEFE));
        assertEquals((byte) 0xAF, (byte) port.read(0x7FFE));
        assertEquals((byte) 0xAF, (byte) port.read(0x7EFE));
        assertEquals((byte) 0xBF, (byte) port.read(0xFDFE));
    }

    private static void assertFeedback(Port port, int output, boolean high) {
        port.write(0xFE, (byte) output);
        assertEquals((byte) (high ? 0xFF : 0xBF), (byte) port.read(0xFFFE));
    }

    @Test
    public void testOutputIsReadBackByModel() {
        Port issue2 = createPort(ZX_SPECTRUM_48K_ISSUE_2);
        assertFeedback(issue2, EAR, true);
        assertFeedback(issue2, MIC, true);
        assertFeedback(issue2, 0, false);

        Port issue3 = createPort(ZX_SPECTRUM_48K_ISSUE_3);
        assertFeedback(issue3, EAR, true);
        assertFeedback(issue3, MIC, false);

        assertFeedback(createPort(ZX_SPECTRUM_PLUS_3), EAR | MIC, false);
    }

    @Test
    public void testDrivenTapeOverridesFeedback() {
        Port port = createPort(ZX_SPECTRUM_48K);

        bus.tapeEar = false;
        assertFeedback(port, EAR, false);
        bus.tapeEar = true;
        assertFeedback(port, 0, true);
    }

    @Test
    public void testUlaAnswersOnAllEvenPorts() {
        createPort(ZX_SPECTRUM_48K).attach();

        assertEquals(128, bus.ports.size());
        assertTrue(bus.ports.keySet().stream().allMatch(port -> port % 2 == 0));
    }

    @Test
    public void testTimexHasControlPort() {
        Port port = createPort(TIMEX_TC2048);
        port.attach();
        assertEquals(2, bus.ports.size());

        port.write(0xFF, (byte) 0x46);

        assertEquals(0x46, screen.getTimexControl());
        assertEquals((byte) 0x46, (byte) port.read(0xFF));
        assertEquals(Screen.RESET_BORDER, screen.getBorder());
        assertFalse(port.isInterruptEnabled());

        port.detach();
        assertTrue(bus.ports.isEmpty());
    }
}
