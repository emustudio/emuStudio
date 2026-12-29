/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston;

import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.stream.Stream;

import static net.emustudio.plugins.device.kempston.KempstonJoystick.*;

/**
 * Reads the first gamepad which Linux offers as {@code /dev/input/js*}. It can be connected and disconnected at any time.
 */
@ThreadSafe
class LinuxGamepad implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(LinuxGamepad.class);
    private static final int EVENT_SIZE = 8;
    private static final int BUTTON_EVENT = 0x01;
    private static final int AXIS_EVENT = 0x02;
    private static final int INITIAL_EVENT = 0x80;
    private static final int DEAD_ZONE = 16_384;

    private final Path inputDirectory;
    private final Thread reader;
    private volatile int state;

    /**
     * Starts reading.
     *
     * @param inputDirectory directory with input devices
     */
    LinuxGamepad(Path inputDirectory) {
        this.inputDirectory = inputDirectory;
        reader = new Thread(this::readGamepad, "kempston-gamepad");
        reader.setDaemon(true);
        reader.start();
    }

    static boolean isSupported() {
        return System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("linux");
    }

    static int decodeEvent(int state, ByteBuffer event) {
        int value = event.getShort(4);
        int type = Byte.toUnsignedInt(event.get(6)) & ~INITIAL_EVENT;
        int number = event.get(7);
        if (type == BUTTON_EVENT && number == 0) {
            return value == 0 ? state & ~FIRE : state | FIRE;
        }
        if (type == AXIS_EVENT && number == 0) {
            return updateAxis(state, value, LEFT, RIGHT);
        }
        if (type == AXIS_EVENT && number == 1) {
            return updateAxis(state, value, UP, DOWN);
        }
        return state;
    }

    private static int updateAxis(int state, int value, int negative, int positive) {
        state &= ~(negative | positive);
        if (value < -DEAD_ZONE) {
            return state | negative;
        }
        if (value > DEAD_ZONE) {
            return state | positive;
        }
        return state;
    }

    /**
     * Returns pressed directions and the fire button.
     *
     * @return bits as in the port of the joystick
     */
    int getState() {
        return state;
    }

    @Override
    public void close() {
        // FileChannel reads are interruptible, including when a connected pad is idle.
        reader.interrupt();
    }

    private void readGamepad() {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                Path device = findDevice();
                if (device != null) {
                    try (FileChannel channel = FileChannel.open(device)) {
                        readEvents(channel);
                    }
                }
            } catch (IOException e) {
                // The input directory or gamepad can disappear. Try it again later.
                LOGGER.debug("Cannot read a gamepad in {}", inputDirectory, e);
            } finally {
                state = 0;
            }
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private Path findDevice() throws IOException {
        try (Stream<Path> inputs = Files.list(inputDirectory)) {
            return inputs.filter(path -> path.getFileName().toString().matches("js[0-9]+"))
                    .filter(Files::isReadable).min(Path::compareTo).orElse(null);
        }
    }

    private void readEvents(FileChannel channel) throws IOException {
        ByteBuffer event = ByteBuffer.allocate(EVENT_SIZE).order(ByteOrder.nativeOrder());
        while (channel.read(event) >= 0) {
            if (!event.hasRemaining()) {
                state = decodeEvent(state, event);
                event.clear();
            }
        }
    }
}
