/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.spaceinvaders;

import net.emustudio.emulib.io.audio.AudioSink;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class CabinetPortsTest {
    private static final int AMPLIFIER = 0x20;

    private final short[] last = new short[1];
    private Mixer mixer;
    private CabinetPorts ports;

    @Before
    public void setUp() {
        // Each sound has two samples; the level tells which sounds are playing
        Map<Sound, short[]> samples = new HashMap<>();
        for (Sound sound : Sound.values()) {
            short level = (short) (1 << sound.ordinal());
            samples.put(sound, new short[]{level, level});
        }
        AudioSink sink = (data, length) -> last[0] = (short) (data[0] & 0xFF | data[1] << 8);
        mixer = new Mixer(sink, samples, () -> Mixer.SAMPLE_RATE);
        mixer.setVolume(Mixer.MAX_VOLUME);
        ports = new CabinetPorts(mixer);
    }

    @Test
    public void testInputs() {
        assertEquals(0x08, ports.read(1).intValue());
        assertEquals(0, ports.read(2).intValue());
        for (Control control : new Control[]{Control.COIN, Control.START_1, Control.FIRE, Control.TILT}) {
            ports.setPressed(control, true);
        }
        assertEquals(0x08 | 0x01 | 0x04 | 0x10, ports.read(1).intValue());
        assertEquals("Fire works also for player 2", 0x04 | 0x10, ports.read(2).intValue());

        ports.reset();
        ports.setPressed(Control.COIN, false);
        assertEquals("Keys stay pressed after reset", 0x08 | 0x04 | 0x10, ports.read(1).intValue());
        ports.focusLost();
        assertEquals(0x08, ports.read(1).intValue());
    }

    @Test
    public void testShiftRegister() {
        ports.write(4, (byte) 0xAB);
        ports.write(4, (byte) 0xCD);
        int[] expected = {0xCD, 0x9B, 0x36, 0x6D, 0xDA, 0xB5, 0x6A, 0xD5};
        int[] shifted = new int[8];
        for (int amount = 0; amount < 8; amount++) {
            ports.write(2, (byte) (0xF8 | amount));
            shifted[amount] = ports.read(3) & 0xFF;
        }
        assertArrayEquals(expected, shifted);
        ports.reset();
        assertEquals(0, ports.read(3).intValue());
    }

    @Test
    public void testSoundsStartWhenTheirBitRises() {
        ports.write(3, (byte) (AMPLIFIER | 0x02));
        ports.write(5, (byte) 0x11);
        assertEquals(level(Sound.SHOT, Sound.FLEET_1, Sound.UFO_HIT), playing());
        mixer.passedCycles(1);
        ports.write(3, (byte) (AMPLIFIER | 0x02 | 0x10));
        ports.write(5, (byte) 0x11);
        assertEquals("Only the new bit starts a sound", level(Sound.BONUS), playing());
    }

    @Test
    public void testUfoRepeatsUntilItsBitFalls() {
        ports.write(3, (byte) (AMPLIFIER | 0x01));
        mixer.passedCycles(5);
        assertEquals(level(Sound.UFO), playing());
        ports.write(3, (byte) AMPLIFIER);
        assertEquals(0, playing());
    }

    @Test
    public void testAmplifierMutesSounds() {
        ports.write(3, (byte) 0x03);
        ports.write(5, (byte) 0x01);
        assertEquals(0, playing());
        ports.write(3, (byte) (AMPLIFIER | 0x03));
        assertEquals("UFO is heard when the amplifier is turned on", level(Sound.UFO), playing());
        ports.write(3, (byte) 0x03);
        assertEquals(0, playing());
    }

    private static int level(Sound... sounds) {
        int level = 0;
        for (Sound sound : sounds) {
            level |= 1 << sound.ordinal();
        }
        return level;
    }

    private int playing() {
        mixer.setRecorder(AudioSink.NULL); // writes out the previous samples
        mixer.passedCycles(1);
        mixer.setRecorder(AudioSink.NULL);
        return last[0];
    }
}
