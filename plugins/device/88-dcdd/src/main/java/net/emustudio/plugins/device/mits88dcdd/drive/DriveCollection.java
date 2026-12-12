/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.drive;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88dcdd.DiskSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.BiFunction;

import static net.emustudio.plugins.device.mits88dcdd.gui.Constants.DIALOG_TITLE;

public class DriveCollection implements Iterable<Drive> {
    public final static int DRIVES_COUNT = 16;
    private final static Logger LOGGER = LoggerFactory.getLogger(DriveCollection.class);
    private final List<Drive> drives = new ArrayList<>();

    private final Context8080 cpu;
    private final DiskSettings settings;
    private final Dialogs dialogs;

    private Integer attachedCpuPort1;
    private Integer attachedCpuPort2;
    private Integer attachedCpuPort3;

    private volatile int currentDrive;

    public DriveCollection(Context8080 cpu, DiskSettings settings, Dialogs dialogs) {
        this.cpu = Objects.requireNonNull(cpu);
        this.settings = Objects.requireNonNull(settings);
        this.dialogs = Objects.requireNonNull(dialogs);

        for (int i = 0; i < DRIVES_COUNT; i++) {
            drives.add(new Drive(i, cpu, settings::getInterruptVector, settings.getInterruptsSupported()));
        }

        this.currentDrive = DRIVES_COUNT;
    }

    public void destroy() {
        detach();
        drives.forEach(Drive::umount);
    }

    public Optional<Drive> getCurrentDrive() {
        return (currentDrive >= DRIVES_COUNT || currentDrive < 0) ?
                Optional.empty() : Optional.of(drives.get(currentDrive));
    }

    public void setCurrentDrive(int index) {
        if (index < 0 || index >= DRIVES_COUNT) {
            throw new IllegalArgumentException("Index of drive must be between 0 and " + DRIVES_COUNT);
        }
        currentDrive = index;
    }

    public void unsetCurrentDrive() {
        currentDrive = DRIVES_COUNT;
    }

    public Iterator<Drive> iterator() {
        return drives.iterator();
    }

    public Drive get(int index) {
        return drives.get(index);
    }

    public void mount(int index, Path path, boolean readOnly) throws IOException {
        get(index).mount(path, settings.getCpmFormat(path), readOnly);
    }

    public void setCpmFormat(Path path, String format) {
        settings.setCpmFormat(path, format);
        drives.forEach(drive -> drive.setCpmFormat(path, format));
    }

    public void foreach(BiFunction<Integer, Drive, Void> function) {
        int i = 0;
        for (Drive drive : drives) {
            function.apply(i, drive);
            i++;
        }
    }

    public void attach(DeviceContext<Integer, Integer> port1, DeviceContext<Integer, Integer> port2, DeviceContext<Integer, Integer> port3) throws PluginInitializationException {
        detach();
        int port1cpu = settings.getPort1CPU();
        int port2cpu = settings.getPort2CPU();
        int port3cpu = settings.getPort3CPU();

        if (!cpu.attachDevice(port1cpu, port1)) {
            throw new PluginInitializationException(
                    ": " + DIALOG_TITLE + " (port 1) can not be attached to default CPU port " + port1cpu
            );
        }
        attachedCpuPort1 = port1cpu;

        if (!cpu.attachDevice(port2cpu, port2)) {
            throw new PluginInitializationException(
                    ": " + DIALOG_TITLE + " (port 2) can not be attached to default CPU port " + port2cpu
            );
        }
        attachedCpuPort2 = port2cpu;

        if (!cpu.attachDevice(port3cpu, port3)) {
            throw new PluginInitializationException(
                    ": " + DIALOG_TITLE + " (port 3) can not be attached to default CPU port " + port3cpu
            );
        }
        attachedCpuPort3 = port3cpu;
    }

    public void detach() {
        Integer tmp1 = attachedCpuPort1;
        Integer tmp2 = attachedCpuPort2;
        Integer tmp3 = attachedCpuPort3;

        if (tmp1 != null) {
            cpu.detachDevice(tmp1);
        }
        if (tmp2 != null) {
            cpu.detachDevice(tmp2);
        }
        if (tmp3 != null) {
            cpu.detachDevice(tmp3);
        }
    }

    public void reset() {
        reset(false);
    }

    public void reset(boolean strict) {
        foreach((i, drive) -> {
            DiskSettings.DriveSettings driveSettings = settings.getDriveSettings(i);
            if (strict && (driveSettings.sectorSize <= 0 || driveSettings.sectorsPerTrack <= 0
                    || driveSettings.sectorsPerTrack > 32)) {
                throw new IllegalArgumentException("Invalid floppy geometry for drive " + i
                        + ". Set a positive sectorSize and 1 to 32 sectorsPerTrack.");
            }
            drive.setDriveSettings(driveSettings);
            drive.setInterruptsSupported(settings.getInterruptsSupported());

            if (!driveSettings.mounted || driveSettings.imagePath == null) {
                return null;
            }
            Path path = Path.of(driveSettings.imagePath);
            try {
                if (strict && Files.size(path) < driveSettings.sectorSize) {
                    throw new IOException("Floppy image is shorter than one sector");
                }
                mount(i, path, driveSettings.readOnly);
            } catch (IOException ex) {
                if (strict) throw new java.io.UncheckedIOException("Cannot mount floppy image " + path, ex);
                LOGGER.error("Could not mount image file {}", path, ex);
                dialogs.showError(
                        "Could not mount image file: " + path + ". Please see log file for more details.",
                        "MITS 88-DCDD"
                );
            }
            return null;
        });
    }
}
