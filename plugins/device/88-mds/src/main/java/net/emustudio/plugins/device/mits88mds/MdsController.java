/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88mds;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * Controller of minidisk drives. The motors start when a drive is selected.
 */
@ThreadSafe
public final class MdsController implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(MdsController.class);

    static final int STATUS_PORT = 0x08;
    static final int CONTROL_PORT = 0x09;
    static final int DATA_PORT = 0x0A;
    public static final int DRIVE_COUNT = 16;

    private final MdsDrive[] drives = new MdsDrive[DRIVE_COUNT];
    private int selectedDrive = -1;
    private volatile Runnable changeListener = () -> {
    };

    MdsController() {
        Arrays.setAll(drives, ignored -> new MdsDrive());
    }

    DeviceContext<Byte> statusPort() {
        return port(this::readStatus, this::select);
    }

    DeviceContext<Byte> controlPort() {
        return port(this::readSectorPosition, this::control);
    }

    DeviceContext<Byte> dataPort() {
        return port(this::readData, this::writeData);
    }

    public synchronized void attach(int drive, Path path) throws IOException {
        drive(drive).attach(path);
        changeListener.run();
    }

    public synchronized void detach(int drive) throws IOException {
        if (selectedDrive == drive) {
            selectedDrive = -1;
        }
        drive(drive).close();
        changeListener.run();
    }

    public synchronized Optional<Path> getImage(int drive) {
        return Optional.ofNullable(drive(drive).getImagePath());
    }

    public synchronized int getTrack(int drive) {
        return drive(drive).getTrack();
    }

    public synchronized int getSector(int drive) {
        return drive(drive).getSector();
    }

    public synchronized boolean isSelected(int drive) {
        return selectedDrive == drive;
    }

    /**
     * Sets a listener called after any change, on the thread which made the change.
     *
     * @param listener listener
     */
    public void setChangeListener(Runnable listener) {
        changeListener = Objects.requireNonNull(listener);
    }

    synchronized void reset() {
        selectedDrive = -1;
        Arrays.stream(drives).forEach(MdsDrive::reset);
    }

    private synchronized int readStatus() throws IOException {
        return current().map(MdsDrive::status).orElse(0xFF);
    }

    private synchronized void select(int value) throws IOException {
        if (current().isPresent()) {
            current().orElseThrow().deselect();
        }
        int requested = value & 0x0F;
        if (!drive(requested).isAttached()) {
            selectedDrive = -1;
            return;
        }
        selectedDrive = requested;
        if ((value & 0x80) != 0) {
            drive(requested).deselect();
        } else {
            drive(requested).select();
        }
    }

    private synchronized int readSectorPosition() throws IOException {
        return current().isPresent() ? current().orElseThrow().readSectorPosition() : 0xFF;
    }

    private synchronized void control(int value) throws IOException {
        if (current().isPresent()) {
            current().orElseThrow().control(value);
        }
    }

    private synchronized int readData() throws IOException {
        return current().isPresent() ? current().orElseThrow().readData() : 0;
    }

    private synchronized void writeData(int value) throws IOException {
        if (current().isPresent()) {
            current().orElseThrow().writeData(value);
        }
    }

    private Optional<MdsDrive> current() {
        return selectedDrive < 0 ? Optional.empty() : Optional.of(drives[selectedDrive]);
    }

    private MdsDrive drive(int index) {
        if (index < 0 || index >= DRIVE_COUNT) {
            throw new IllegalArgumentException("Drive must be between 0 and " + (DRIVE_COUNT - 1));
        }
        return drives[index];
    }

    private DeviceContext<Byte> port(IoRead read, IoWrite write) {
        return new DeviceContext<>() {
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
            public Byte read(int portAddress) {
                try {
                    return (byte) read.run();
                } catch (IOException e) {
                    LOGGER.error("Cannot read from the minidisk image", e);
                    return (byte) 0xFF;
                }
            }

            @Override
            public void write(int portAddress, Byte value) {
                try {
                    write.run(value & 0xFF);
                } catch (IOException e) {
                    LOGGER.error("Cannot write to the minidisk image", e);
                }
                changeListener.run();
            }
        };
    }

    @Override
    public synchronized void close() {
        for (MdsDrive drive : drives) {
            try {
                drive.close();
            } catch (IOException e) {
                LOGGER.warn("Cannot close a minidisk image", e);
            }
        }
        selectedDrive = -1;
    }

    @FunctionalInterface
    private interface IoRead {
        int run() throws IOException;
    }

    @FunctionalInterface
    private interface IoWrite {
        void run(int value) throws IOException;
    }
}
