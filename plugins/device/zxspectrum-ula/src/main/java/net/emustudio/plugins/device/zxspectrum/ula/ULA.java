/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula;

import net.emustudio.emulib.ReadWriteLockSupport;
import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.emustudio.plugins.device.zxspectrum.ula.audio.Beeper;
import net.emustudio.plugins.device.zxspectrum.ula.gui.KeyboardDispatcher;

import javax.annotation.concurrent.GuardedBy;
import javax.annotation.concurrent.ThreadSafe;
import java.awt.event.KeyEvent;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.awt.event.KeyEvent.*;

/**
 * Emulates the ZX Spectrum ULA.
 *
 * <p>In emuStudio, this class owns the parts of the virtual computer normally exposed through port
 * {@code 0xFE} plus the ULA-driven video and frame side effects. It:
 * <ul>
 * <li>maps host keyboard events onto the 8-line Spectrum keyboard matrix</li>
 * <li>tracks border colour and the EAR/MIC output bits written by the CPU</li>
 * <li>mixes the tape EAR input from {@link ZxSpectrumBus#readData()} into the beeper output</li>
 * <li>reads bitmap and attribute bytes from RAM using the active {@link ModelProfile}</li>
 * <li>signals frame interrupts and toggles FLASH state at frame boundaries</li>
 * </ul>
 *
 * <p>Port {@code 0xFE} write layout:
 * <pre>
 * 7   6   5   4   3   2   1   0
 * +-------------------------------+
 * |   |   |   | E | M |   Border  |
 * +-------------------------------+
 * </pre>
 *
 * <p>Keyboard reads return the AND of all selected key lines and copy the tape EAR input into
 * bit 6. Key-line selection on reads:
 * <pre>
 * 0xFEFE  SHIFT, Z, X, C, V      0xEFFE  0, 9, 8, 7, 6
 * 0xFDFE  A, S, D, F, G          0xDFFE  P, O, I, U, Y
 * 0xFBFE  Q, W, E, R, T          0xBFFE  ENTER, L, K, J, H
 * 0xF7FE  1, 2, 3, 4, 5          0x7FFE  SPACE, SYM SHIFT, M, N, B
 * </pre>
 *
 * <p>Host keyboard mapping rules:
 * <ul>
 * <li>host Shift + letter/number = ZX Shift + letter/number</li>
 * <li>host Ctrl/Alt + letter/number = ZX Symbol Shift + letter/number</li>
 * <li>plain host letter/number = plain ZX letter/number</li>
 * </ul>
 *
 * <p>Screen attributes overlay the monochrome bitmap. Each attribute byte describes one
 * {@code 8x8} character cell:
 * <pre>
 * 7 | 6 | 5 | 4 | 3 | 2 | 1 | 0 |
 * F | B | P2| P1| P0| I2| I1| I0|
 * +-------------------------------+
 * </pre>
 * <ul>
 * <li>F = FLASH</li>
 * <li>B = BRIGHT</li>
 * <li>P2..P0 = PAPER colour</li>
 * <li>I2..I0 = INK colour</li>
 * </ul>
 *
 * <p>References:
 * <ul>
 * <li><a href="https://worldofspectrum.org/faq/reference/48kreference.htm">ZX Spectrum 48K Technical Reference</a></li>
 * <li><a href="http://www.breakintoprogram.co.uk/hardware/computers/zx-spectrum/screen-memory-layout">Screen memory layout</a></li>
 * </ul>
 */
@ThreadSafe
public class ULA implements DeviceContext<Integer, Integer>, KeyboardDispatcher.OnKeyListener {
    private final static byte[] KEY_SHIFT = new byte[]{0, 1};
    private final static byte[] KEY_SYM_SHIFT = new byte[]{7, 2};
    // maps host characters to ZX Spectrum key "commands"
    // Byte[] = {key line, key value, shift, symshift}
    private final static Map<Integer, Byte[]> CHAR_MAPPING = new HashMap<>();

    static {
        CHAR_MAPPING.put(VK_Z, new Byte[]{0, 2, -1, -1}); // z, COPY, ":"
        CHAR_MAPPING.put(VK_COLON, new Byte[]{0, 2, 0, 1});
        CHAR_MAPPING.put(VK_X, new Byte[]{0, 4, -1, -1}); // x, CLEAR, "£"
        CHAR_MAPPING.put(VK_C, new Byte[]{0, 8, -1, -1}); // c, CONT, "?"
        CHAR_MAPPING.put(VK_V, new Byte[]{0, 16, -1, -1}); // v, CLS, "/"
        CHAR_MAPPING.put(VK_SLASH, new Byte[]{0, 16, 0, 1});
        CHAR_MAPPING.put(VK_B, new Byte[]{7, 16, -1, -1}); // b, BORDER, "*"
        CHAR_MAPPING.put(VK_ASTERISK, new Byte[]{7, 16, 0, 1});
        CHAR_MAPPING.put(VK_N, new Byte[]{7, 8, -1, -1}); // n, NEXT, ","
        CHAR_MAPPING.put(VK_COMMA, new Byte[]{7, 8, 0, 1});
        CHAR_MAPPING.put(VK_M, new Byte[]{7, 4, -1, -1}); // m, PAUSE, "."
        CHAR_MAPPING.put(VK_DECIMAL, new Byte[]{7, 4, 0, 1});
        CHAR_MAPPING.put(VK_PERIOD, new Byte[]{7, 4, 0, 1});
        CHAR_MAPPING.put(VK_SPACE, new Byte[]{7, 1, -1, -1}); // " "
        CHAR_MAPPING.put(VK_ENTER, new Byte[]{6, 1, -1, -1}); // ENTER
        CHAR_MAPPING.put(VK_A, new Byte[]{1, 1, -1, -1}); // a, NEW, "STOP"
        CHAR_MAPPING.put(VK_S, new Byte[]{1, 2, -1, -1}); // s, SAVE, "NOT"
        CHAR_MAPPING.put(VK_D, new Byte[]{1, 4, -1, -1}); // d, DIM, "STEP"
        CHAR_MAPPING.put(VK_F, new Byte[]{1, 8, -1, -1}); // f, FOR, "TO"
        CHAR_MAPPING.put(VK_G, new Byte[]{1, 16, -1, -1}); // g, GOTO, "THEN"
        CHAR_MAPPING.put(VK_H, new Byte[]{6, 16, -1, -1}); // h, GOSUB, "↑"
        CHAR_MAPPING.put(VK_UP, new Byte[]{6, 16, 0, 1});
        CHAR_MAPPING.put(VK_J, new Byte[]{6, 8, -1, -1}); // j, LOAD, "-"
        CHAR_MAPPING.put(VK_SUBTRACT, new Byte[]{6, 8, 0, 1});
        CHAR_MAPPING.put(VK_K, new Byte[]{6, 4, -1, -1}); // k, LIST, "+"
        CHAR_MAPPING.put(VK_ADD, new Byte[]{6, 4, 0, 1});
        CHAR_MAPPING.put(VK_L, new Byte[]{6, 2, -1, -1}); // l, LET, "="
        CHAR_MAPPING.put(VK_EQUALS, new Byte[]{6, 2, 0, 1});
        CHAR_MAPPING.put(VK_Q, new Byte[]{2, 1, -1, -1}); // q, PLOT, "<="
        CHAR_MAPPING.put(VK_W, new Byte[]{2, 2, -1, -1}); // w, DRAW, "<>"
        CHAR_MAPPING.put(VK_E, new Byte[]{2, 4, -1, -1}); // e, REM, ">="
        CHAR_MAPPING.put(VK_R, new Byte[]{2, 8, -1, -1}); // r, RUN, "<"
        CHAR_MAPPING.put(VK_LESS, new Byte[]{2, 8, 0, 1});
        CHAR_MAPPING.put(VK_T, new Byte[]{2, 16, -1, -1}); // t, RAND, ">"
        CHAR_MAPPING.put(VK_GREATER, new Byte[]{2, 16, 0, 1});
        CHAR_MAPPING.put(VK_Y, new Byte[]{5, 16, -1, -1}); // y, RETURN, "AND"
        CHAR_MAPPING.put(VK_U, new Byte[]{5, 8, -1, -1}); // u, IF, "OR"
        CHAR_MAPPING.put(VK_I, new Byte[]{5, 4, -1, -1}); // i, INPUT, "AT"
        CHAR_MAPPING.put(VK_O, new Byte[]{5, 2, -1, -1}); // o, POKE, ";"
        CHAR_MAPPING.put(VK_SEMICOLON, new Byte[]{5, 2, 0, 1});
        CHAR_MAPPING.put(VK_P, new Byte[]{5, 1, -1, -1}); // p, PRINT, "
        CHAR_MAPPING.put(VK_QUOTEDBL, new Byte[]{5, 1, 0, 1});
        CHAR_MAPPING.put(VK_1, new Byte[]{3, 1, -1, -1}); // 1, "!"
        CHAR_MAPPING.put(VK_EXCLAMATION_MARK, new Byte[]{3, 1, 0, 1});
        CHAR_MAPPING.put(VK_2, new Byte[]{3, 2, -1, -1}); // 2, "@"
        CHAR_MAPPING.put(VK_AT, new Byte[]{3, 2, 0, 1});
        CHAR_MAPPING.put(VK_3, new Byte[]{3, 4, -1, -1}); // 3, "#"
        CHAR_MAPPING.put(VK_NUMBER_SIGN, new Byte[]{3, 4, 0, 1});
        CHAR_MAPPING.put(VK_4, new Byte[]{3, 8, -1, -1}); // 4, "$"
        CHAR_MAPPING.put(VK_DOLLAR, new Byte[]{3, 8, 0, 1});
        CHAR_MAPPING.put(VK_5, new Byte[]{3, 16, -1, -1}); // 5, "%"
        CHAR_MAPPING.put(VK_6, new Byte[]{4, 16, -1, -1}); // 6, "&"
        CHAR_MAPPING.put(VK_AMPERSAND, new Byte[]{4, 16, 0, 1});
        CHAR_MAPPING.put(VK_7, new Byte[]{4, 8, -1, -1}); // 7, "'"
        CHAR_MAPPING.put(VK_QUOTE, new Byte[]{4, 8, 0, 1});
        CHAR_MAPPING.put(VK_8, new Byte[]{4, 4, -1, -1}); // 8, "("
        CHAR_MAPPING.put(VK_LEFT_PARENTHESIS, new Byte[]{4, 4, 0, 1});
        CHAR_MAPPING.put(VK_9, new Byte[]{4, 2, -1, -1}); // 9, ")"
        CHAR_MAPPING.put(VK_RIGHT_PARENTHESIS, new Byte[]{4, 2, 0, 1});
        CHAR_MAPPING.put(VK_0, new Byte[]{4, 1, -1, -1}); // 0, "_"
        CHAR_MAPPING.put(VK_UNDERSCORE, new Byte[]{4, 1, 0, 1});
        CHAR_MAPPING.put(VK_BACK_SPACE, new Byte[]{4, 1, 1, 0}); // backspace
        CHAR_MAPPING.put(VK_DELETE, new Byte[]{4, 1, 1, 0}); // delete
    }

    // accessible from outside
    public final byte[][] videoMemory;
    public final byte[][] attributeMemory;
    public final byte[][] timexScreenBytes;
    // Written by CPU thread (onNextFrame), read by AWT thread (drawNextLine via redrawNow / paint)
    public final AtomicBoolean videoFlash = new AtomicBoolean();
    @GuardedBy("keymapLock")
    private final byte[] keymap = new byte[8]; // effective keyboard state
    // Guards keymap[]. Written by AWT thread (keyboard/mouse events), read by CPU thread (port reads).
    private final ReadWriteLockSupport keymapLock = new ReadWriteLockSupport();
    private final ZxSpectrumBus bus;
    private final ModelProfile profile;
    private final Beeper beeper;
    private final byte[] interruptData;
    // CPU-thread-confined: only accessed from onNextFrame()
    private int flashFramesCount = 0;
    // Written by CPU thread (write), read by AWT thread (getBorderColor from paint)
    private volatile int borderColor;
    // Tracks the current EAR/MIC output state written by the CPU, so that the tape input
    // signal can be continuously mixed into the beeper alongside the port-driven output.
    // Volatile because reset() may be called from any thread while the CPU thread is running.
    private volatile boolean lastEarOut;
    private volatile boolean lastMicOut;
    private volatile boolean lastTapeIn;
    private volatile int timexControl;
    private volatile int joystickPort;
    private volatile int joystickDirections;
    public ULA(ZxSpectrumBus bus) {
        this(bus, Beeper.silent(bus.getProfile(), () -> bus.getCPUFrequency() * 1000L));
    }
    public ULA(ZxSpectrumBus bus, Beeper beeper) {
        this.bus = Objects.requireNonNull(bus);
        this.profile = Objects.requireNonNull(bus.getProfile());
        this.beeper = Objects.requireNonNull(beeper);
        this.videoMemory = new byte[profile.attributesWidth][profile.screenHeightPixels];
        this.attributeMemory = new byte[profile.attributesWidth][profile.attributeHeight];
        this.timexScreenBytes = profile.paging == ModelProfile.Paging.TIMEX
                ? new byte[profile.attributesWidth][profile.screenHeightPixels] : null;
        this.interruptData = new byte[]{(byte) profile.undrivenBusDataByte};
        resetKeyboard();
    }

    @Override
    public Class<Integer> getReadType() {
        return Integer.class;
    }

    @Override
    public Class<Integer> getWriteType() {
        return Integer.class;
    }

    public void reset() {
        borderColor = profile.defaultBorderColor;
        lastEarOut = false;
        lastMicOut = false;
        lastTapeIn = false;
        timexControl = 0;
        releaseJoystick();
        beeper.reset();
        resetKeyboard();
    }

    public void passedCycles(long cycles) {
        // On real hardware the tape EAR input is analog-mixed into the speaker output through
        // the ULA.  Emulate this by sampling the bus data (tape signal) and updating the beeper
        // whenever the tape level changes.
        boolean tapeIn = (bus.readData(0) & 1) != 0;
        if (tapeIn != lastTapeIn) {
            lastTapeIn = tapeIn;
            beeper.setLevel(lastEarOut, lastMicOut, lastTapeIn);
        }
        beeper.passedCycles(cycles);
    }

    public void close() {
        beeper.close();
    }

    public void onNextFrame() {
        // The model supplies the byte seen during interrupt acknowledge (including IM 2).
        if ((timexControl & 0x40) == 0) {
            bus.signalInterrupt(interruptData);
        }
        if (flashFramesCount == profile.flashSwapFrameCount - 1) {
            videoFlash.set(!videoFlash.get());
        }
        flashFramesCount = (flashFramesCount + 1) % profile.flashSwapFrameCount;
    }

    public void clearInterrupt() {
        bus.clearInterrupt();
    }

    public void readScreen() {
        for (int y = 0; y < profile.screenHeightPixels; y++) {
            readLine(y);
        }
    }

    public int readLine(int y) {
        int control = timexControl;
        int mode = control & 7;
        int screenOffset = (mode & 5) == 1 || mode == 3 ? 0x2000 : 0;
        int attributeRow = y / 8;
        for (int x = 0; x < profile.attributesWidth; x++) {
            int address = profile.screenAddressAt(y, x) + screenOffset;
            int attrAddress = profile.attributeAddressAt(y, x) + screenOffset;
            byte pixels = bus.readScreenMemory(address);
            videoMemory[x][y] = pixels;
            byte attribute = bus.readScreenMemory(attrAddress);
            attributeMemory[x][attributeRow] = attribute;
            if (timexScreenBytes == null || mode < 2) {
                continue;
            }
            byte extra;
            switch (mode) {
                case 2:
                case 6:
                    extra = bus.readScreenMemory(address + 0x2000);
                    break;
                case 4:
                    extra = attribute;
                    break;
                case 5:
                    extra = bus.readScreenMemory(attrAddress + 0x2000);
                    break;
                default:
                    extra = pixels;
                    break; // Modes 3 and 7 use the same byte for both planes.
            }
            timexScreenBytes[x][y] = extra;
        }
        return control;
    }

    public int getTimexControl() {
        return timexControl;
    }

    public int getBorderColor() {
        return borderColor;
    }

    public int getAudioSampleRate() {
        return beeper.getSampleRate();
    }

    /**
     * @return the current CPU frequency in Hz, sampled from the bus on every call so that any
     * runtime change to the CPU clock is reflected in derived timings (audio/video recording).
     */
    public long getCpuFrequencyHz() {
        return bus.getCPUFrequency() * 1000L;
    }

    public int getAudioVolumePercent() {
        return beeper.getVolumePercent();
    }

    public void setAudioVolumePercent(int volumePercent) {
        beeper.setVolumePercent(volumePercent);
    }

    public void setRecordingSink(AudioSink recordingSink) {
        beeper.setRecordingSink(recordingSink);
    }

    /**
     * Flushes any buffered audio to both the live output and the recording sink.
     * Must be called before disconnecting the recording sink.
     */
    public void flushRecordingBuffer() {
        beeper.flushRecordingBuffer();
    }

    @Override
    public Integer readData(int portAddress) {
        if (isTimexControlPort(portAddress)) {
            return timexControl;
        }
        // A zero in one of the five lowest bits means that the corresponding key is pressed.
        // If more than one address line is made low, the result is the logical AND of all single inputs

        byte result = profile.ulaIdleReadData();
        if (profile.isKeyboardReadPort(portAddress)) {
            int lineMask = (portAddress >>> 8) & 0xFF;

            // FE = 0  1111 1110
            // FD = 1  1111 1101
            // FB = 2  1111 1011
            // F7 = 3  1111 0111
            // EF = 4  1110 1111
            // DF = 5  1101 1111
            // BF = 6  1011 1111
            // 7F = 7  0111 1111
            result &= keymapLock.lockRead(() -> {
                byte r = (byte) 0xFF;
                for (int keyLine = 0; keyLine < keymap.length; keyLine++) {
                    if ((lineMask & (1 << keyLine)) == 0) {
                        r &= keymap[keyLine];
                    }
                }
                return r;
            });
            if (profile.joystick == ModelProfile.Joystick.SINCLAIR) {
                result &= sinclairJoystickKeys(lineMask);
            }
        }

        int earIn = profile.earInputFrom(bus.readData(0));
        if (profile.earFeedback(lastEarOut, lastMicOut) && !bus.isTapeEarDriven()) {
            earIn |= 0x40;
        }
        return (result | earIn) & 0xFF;
    }

    @Override
    public void writeData(int portAddress, Integer data) {
        if (isTimexControlPort(portAddress)) {
            timexControl = data & 0xFF;
            if ((timexControl & 0x40) != 0) {
                clearInterrupt();
            }
            return;
        }
        this.borderColor = profile.borderColorFrom(data.byteValue());
        lastEarOut = profile.earOutputFrom(data.byteValue());
        lastMicOut = profile.micOutputFrom(data.byteValue());
        beeper.setLevel(lastEarOut, lastMicOut, lastTapeIn);
    }

    private boolean isTimexControlPort(int portAddress) {
        return profile.paging == ModelProfile.Paging.TIMEX && (portAddress & 0xFF) == 0xFF;
    }

    public void selectJoystickPort(int port) {
        writeJoystickToBus(-1);
        joystickPort = port;
        releaseJoystick();
    }

    public void releaseJoystick() {
        joystickDirections = 0;
        writeJoystickToBus(0);
    }

    public boolean onJoystickKey(KeyEvent event) {
        if (joystickPort == 0) return false;
        int direction;
        switch (event.getKeyCode()) {
            case VK_RIGHT:
                direction = 1;
                break;
            case VK_LEFT:
                direction = 2;
                break;
            case VK_DOWN:
                direction = 4;
                break;
            case VK_UP:
                direction = 8;
                break;
            case VK_SPACE:
                direction = 16;
                break;
            default:
                return false;
        }
        if (event.getID() == KEY_PRESSED) {
            joystickDirections |= direction;
        } else if (event.getID() == KEY_RELEASED) {
            joystickDirections &= ~direction;
        } else {
            return false;
        }
        writeJoystickToBus(joystickDirections);
        return true;
    }

    private void writeJoystickToBus(int directions) {
        int port = joystickPort;
        if (port != 0 && profile.joystick != ModelProfile.Joystick.SINCLAIR) {
            bus.setJoystickInput(port, directions);
        }
    }

    private int sinclairJoystickKeys(int lineMask) {
        int port = joystickPort;
        int pressed = joystickDirections;
        int keys = ((pressed & 1) << 1) | ((pressed & 2) >>> 1) | (pressed & 0x1C);
        if (port == 1 && (lineMask & 0x10) == 0) return ~(Integer.reverse(keys) >>> 27);
        if (port == 2 && (lineMask & 0x08) == 0) return ~keys;
        return 0xFF;
    }

    @Override
    public String getName() {
        return profile.displayName + " ULA";
    }

    @Override
    public boolean onKeyEvent(KeyEvent e) {
        boolean pressed = e.getID() == KEY_PRESSED;
        if (!pressed && e.getID() != KEY_RELEASED) {
            // we accept only key pressed & released events, nothing else.
            return false;
        }

        // shift / alt / ctrl are visible in modifiersEx only if pressed = true
        boolean symShift = (e.getModifiersEx() & (KeyEvent.CTRL_DOWN_MASK | KeyEvent.ALT_DOWN_MASK)) != 0;
        boolean shift = (e.getModifiersEx() & (KeyEvent.SHIFT_DOWN_MASK)) != 0;

        Byte[] command = CHAR_MAPPING.get(e.getKeyCode());
        if (command != null) {
            if (pressed) {
                if (command[2] == 1 || (command[2] == -1 && shift)) {
                    pressKey(KEY_SHIFT[0], KEY_SHIFT[1]);
                } else if (command[2] == 0 || !shift) {
                    releaseKey(KEY_SHIFT[0], KEY_SHIFT[1]);
                }
                if (command[3] == 1 || (command[3] == -1 && symShift)) {
                    pressKey(KEY_SYM_SHIFT[0], KEY_SYM_SHIFT[1]);
                } else if (command[3] == 0 || !symShift) {
                    releaseKey(KEY_SYM_SHIFT[0], KEY_SYM_SHIFT[1]);
                }
                pressKey(command[0], command[1]);
            } else {
                // On release: only release modifiers that were forced by the command
                if (command[2] == 1) {
                    releaseKey(KEY_SHIFT[0], KEY_SHIFT[1]);
                }
                if (command[3] == 1) {
                    releaseKey(KEY_SYM_SHIFT[0], KEY_SYM_SHIFT[1]);
                }
                releaseKey(command[0], command[1]);
            }
        } else {
            if (shift) {
                pressKey(KEY_SHIFT[0], KEY_SHIFT[1]);
            } else {
                releaseKey(KEY_SHIFT[0], KEY_SHIFT[1]);
            }
            if (symShift) {
                pressKey(KEY_SYM_SHIFT[0], KEY_SYM_SHIFT[1]);
            } else {
                releaseKey(KEY_SYM_SHIFT[0], KEY_SYM_SHIFT[1]);
            }
        }
        return true;
    }

    public void resetKeyboard() {
        keymapLock.lockWrite(() -> Arrays.fill(keymap, profile.ulaIdleReadData()));
    }

    public void pressKey(byte key, byte value) {
        int line = Byte.toUnsignedInt(key);
        keymapLock.lockWrite(() -> keymap[line] &= (byte) ((~value) & 0xFF));
    }

    public void releaseKey(byte key, byte value) {
        int line = Byte.toUnsignedInt(key);
        keymapLock.lockWrite(() -> keymap[line] |= value);
    }

    public boolean isKeyPressed(byte key, byte value) {
        int line = Byte.toUnsignedInt(key);
        return keymapLock.lockRead(() -> (keymap[line] & value) == 0);
    }

}
