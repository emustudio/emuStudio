/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy.drive;

import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88floppy.ControllerType;
import net.emustudio.plugins.device.mits88floppy.FloppySettings;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The controller board with 16 drives. The CPU ports use it; the drive which the CPU selected last is the current
 * drive.
 */
@ThreadSafe
public class DiskController {
    private static final int NO_DRIVE = -1;

    private final List<Drive> drives;
    private final Context8080 cpu;
    private final FloppySettings settings;

    private volatile int currentDrive = NO_DRIVE;
    private volatile Runnable changeListener = () -> {
    };

    public DiskController(Context8080 cpu, FloppySettings settings) {
        this.cpu = Objects.requireNonNull(cpu);
        this.settings = Objects.requireNonNull(settings);
        List<Drive> list = new ArrayList<>();
        for (int i = 0; i < FloppySettings.DRIVES_COUNT; i++) {
            Drive drive = new Drive(i, settings.getControllerType(), settings.getSectorSize(i), settings.getSectorsPerTrack(i));
            drive.setWriteProtected(settings.isReadOnly(i));
            list.add(drive);
        }
        this.drives = Collections.unmodifiableList(list);
    }

    /**
     * Sets the callback which is called after the state of any drive changes. It is called in the thread which changed
     * the state, often the emulation thread, so it must be fast.
     *
     * @param changeListener the callback
     */
    public void setChangeListener(Runnable changeListener) {
        this.changeListener = Objects.requireNonNull(changeListener);
    }

    public ControllerType getType() {
        return settings.getControllerType();
    }

    public List<Drive> getDrives() {
        return drives;
    }

    public Drive getDrive(int index) {
        return drives.get(index);
    }

    public Optional<Drive> getCurrentDrive() {
        int index = currentDrive;
        return index == NO_DRIVE ? Optional.empty() : Optional.of(drives.get(index));
    }

    public byte readStatus() {
        return getCurrentDrive().map(Drive::getPort1status).orElse(ControllerType.NO_DRIVE_STATUS);
    }

    /**
     * Selects a drive (bits 0-3) or deselects the current drive (bit 7).
     *
     * @param value value written to the status port
     */
    public void writeStatus(int value) {
        Optional<Drive> previous = getCurrentDrive();
        if ((value & 0x80) != 0) {
            previous.ifPresent(Drive::deselect);
            currentDrive = NO_DRIVE;
        } else {
            int index = value & 0x0F;
            previous.filter(drive -> drive.getIndex() != index).ifPresent(Drive::deselect);
            currentDrive = index;
            drives.get(index).select();
        }
        changeListener.run();
    }

    public byte readControl() {
        Optional<Drive> drive = getCurrentDrive();
        if (drive.isEmpty()) {
            return ControllerType.NO_DRIVE_STATUS;
        }
        if (drive.get().nextSectorIfHeadIsLoaded() && settings.isInterruptsSupported()) {
            cpu.signalInterrupt(new byte[]{(byte) (0xC7 | (settings.getInterruptVector() << 3))});
        }
        byte status = drive.get().getPort2status();
        changeListener.run();
        return status;
    }

    public void writeControl(int value) {
        getCurrentDrive().ifPresent(drive -> {
            drive.writeToPort2(value);
            changeListener.run();
        });
    }

    public byte readData() {
        Optional<Drive> drive = getCurrentDrive();
        if (drive.isEmpty()) {
            return 0;
        }
        byte data = drive.get().readData();
        changeListener.run();
        return data;
    }

    public void writeData(int value) {
        getCurrentDrive().ifPresent(drive -> {
            drive.writeData(value);
            changeListener.run();
        });
    }

    /**
     * Mounts an image to a drive and remembers it in the settings.
     *
     * @param index drive index
     * @param image disk image
     * @throws IOException if the image cannot be opened; the drive keeps the previous image then
     */
    public void mount(int index, Path image) throws IOException {
        drives.get(index).mount(image);
        settings.setImage(index, image);
        changeListener.run();
    }

    /**
     * Unmounts the image in a drive and removes it from the settings.
     *
     * @param index drive index
     */
    public void umount(int index) {
        drives.get(index).umount();
        settings.setImage(index, null);
        changeListener.run();
    }

    /**
     * Changes the geometry of a drive and remembers it in the settings.
     *
     * @param index           drive index
     * @param sectorSize      sector size in bytes
     * @param sectorsPerTrack sectors per track
     * @throws UnsupportedOperationException if the controller is 88-MDS
     */
    public void setGeometry(int index, int sectorSize, int sectorsPerTrack) {
        if (getType() == ControllerType.MDS) {
            throw new UnsupportedOperationException("88-MDS drives have a fixed geometry");
        }
        drives.get(index).setGeometry(sectorSize, sectorsPerTrack);
        settings.setGeometry(index, sectorSize, sectorsPerTrack);
        changeListener.run();
    }

    /**
     * Protects images in a drive from writing, or allows it, and remembers it in the settings.
     *
     * @param index          drive index
     * @param writeProtected true if images must not be changed
     */
    public void setWriteProtected(int index, boolean writeProtected) {
        drives.get(index).setWriteProtected(writeProtected);
        settings.setReadOnly(index, writeProtected);
        changeListener.run();
    }

    /**
     * Resets all drives. Images stay mounted.
     */
    public void reset() {
        currentDrive = NO_DRIVE;
        drives.forEach(Drive::reset);
        changeListener.run();
    }

    /**
     * Unmounts all drives; the settings do not change.
     */
    public void destroy() {
        currentDrive = NO_DRIVE;
        drives.forEach(Drive::umount);
    }
}
