/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.spaceinvaders;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.ui.KeyEvent;
import net.emustudio.emulib.ui.KeyListener;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * CPU ports of the cabinet: controls, the shift register, and switches of sounds.
 */
@ThreadSafe
public class CabinetPorts implements DeviceContext<Byte>, KeyListener {
    static final int INPUT_1 = 1;
    static final int INPUT_2 = 2;
    static final int SHIFT_AMOUNT = 2;
    static final int SHIFT_RESULT = 3;
    static final int SOUND_1 = 3;
    static final int SHIFT_DATA = 4;
    static final int SOUND_2 = 5;
    static final int FIRST_PORT = 1;
    static final int LAST_PORT = 5;

    private static final int INPUT_1_ALWAYS_ON = 0x08;
    private static final int AMPLIFIER = 0x20;
    private static final int UFO_AUDIBLE = AMPLIFIER | 0x01;
    private static final Sound[] SOUNDS_1 = {null, Sound.SHOT, Sound.PLAYER_HIT, Sound.INVADER_HIT, Sound.BONUS};
    private static final Sound[] SOUNDS_2 = {
            Sound.FLEET_1, Sound.FLEET_2, Sound.FLEET_3, Sound.FLEET_4, Sound.UFO_HIT};

    private final Mixer mixer;
    @GuardedBy("this")
    private final Set<Control> pressed = EnumSet.noneOf(Control.class);
    @GuardedBy("this")
    private int shiftRegister; // 16 bits
    @GuardedBy("this")
    private int shiftAmount;
    @GuardedBy("this")
    private int sound1;
    @GuardedBy("this")
    private int sound2;

    public CabinetPorts(Mixer mixer) {
        this.mixer = Objects.requireNonNull(mixer);
    }

    synchronized void setPressed(Control control, boolean isPressed) {
        if (isPressed) {
            pressed.add(control);
        } else {
            pressed.remove(control);
        }
    }

    /**
     * Clears the shift register and stops the sounds. Pressed controls stay pressed.
     */
    synchronized void reset() {
        shiftRegister = 0;
        shiftAmount = 0;
        sound1 = 0;
        sound2 = 0;
        mixer.reset();
    }

    @Override
    public boolean keyChanged(KeyEvent event) {
        Optional<Control> control = Control.of(event.getKey().getCode());
        control.ifPresent(value -> setPressed(value, event.isPressed()));
        return control.isPresent();
    }

    /**
     * Releases all controls, because the window cannot get the releases of the keys any more.
     */
    public synchronized void focusLost() {
        pressed.clear();
    }

    @Override
    public Class<Byte> getDataType() {
        return Byte.class;
    }

    @Override
    public boolean canRead() {
        return true;
    }

    @Override
    public boolean canWrite() {
        return true;
    }

    @Override
    public synchronized Byte read(int port) {
        switch (port & 0xFF) {
            case INPUT_1:
                return (byte) pressed.stream().mapToInt(control -> control.input1)
                        .reduce(INPUT_1_ALWAYS_ON, (a, b) -> a | b);
            case INPUT_2:
                return (byte) pressed.stream().mapToInt(control -> control.input2).reduce(0, (a, b) -> a | b);
            case SHIFT_RESULT:
                return (byte) (shiftRegister >>> (8 - shiftAmount));
            default:
                return 0;
        }
    }

    @Override
    public synchronized void write(int port, Byte value) {
        switch (port & 0xFF) {
            case SHIFT_AMOUNT:
                shiftAmount = value & 7;
                break;
            case SOUND_1:
                writeSound1(value & 0xFF);
                break;
            case SHIFT_DATA:
                shiftRegister = (value & 0xFF) << 8 | shiftRegister >>> 8;
                break;
            case SOUND_2:
                playRisen(SOUNDS_2, value & ~sound2);
                sound2 = value & 0xFF;
                break;
            default:
                break;
        }
    }

    @GuardedBy("this")
    private void writeSound1(int value) {
        int risen = value & ~sound1;
        boolean wasUfo = (sound1 & UFO_AUDIBLE) == UFO_AUDIBLE;
        boolean isUfo = (value & UFO_AUDIBLE) == UFO_AUDIBLE;
        if ((sound1 & ~value & AMPLIFIER) != 0) {
            mixer.stopAll();
        }
        sound1 = value;
        if (isUfo && !wasUfo) {
            mixer.play(Sound.UFO, true);
        } else if (wasUfo && !isUfo) {
            mixer.stop(Sound.UFO);
        }
        playRisen(SOUNDS_1, risen);
    }

    @GuardedBy("this")
    private void playRisen(Sound[] sounds, int risen) {
        for (int i = 0; i < sounds.length && (sound1 & AMPLIFIER) != 0; i++) {
            if (sounds[i] != null && (risen & 1 << i) != 0) {
                mixer.play(sounds[i], false);
            }
        }
    }
}
