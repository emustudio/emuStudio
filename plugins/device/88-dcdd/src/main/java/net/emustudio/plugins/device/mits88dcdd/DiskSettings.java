/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd;

import net.emustudio.emulib.application.settings.PluginSettings;
import javax.annotation.concurrent.Immutable;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class DiskSettings {
    public final static int DEFAULT_CPU_PORT1 = 0x8;
    public final static int DEFAULT_CPU_PORT2 = 0x9;
    public final static int DEFAULT_CPU_PORT3 = 0xA;
    public final static int DEFAULT_INTERRUPT_VECTOR = 7;
    public final static boolean DEFAULT_INTERRUPTS_SUPPORTED = true;
    public final static int DEFAULT_SECTORS_PER_TRACK = 32;
    public final static int DEFAULT_SECTOR_SIZE = 137;

    private static final String KEY_PORT1_CPU = "port1CPU";
    private static final String KEY_PORT2_CPU = "port2CPU";
    private static final String KEY_PORT3_CPU = "port3CPU";
    private static final String KEY_SECTORS_PER_TRACK = "sectorsPerTrack";
    private static final String KEY_SECTOR_SIZE = "sectorSize";
    private static final String KEY_IMAGE = "image";
    private static final String KEY_IMAGE_MOUNTED = "imageMounted";
    private static final String KEY_READ_ONLY = "readOnly";
    private static final String KEY_CPM_IMAGE_FORMATS = "cpmImageFormats";
    private static final String KEY_INTERRUPT_VECTOR = "interruptVector";
    private static final String KEY_INTERRUPTS_SUPPORTED = "interruptsSupported";

    private final PluginSettings settings;
    private final List<SettingsObserver> observers = new CopyOnWriteArrayList<>();
    private final DriveSettings[] driveSettings = new DriveSettings[16];
    private final Map<String, String> cpmImageFormats = new LinkedHashMap<>();
    private volatile int port1CPU;
    private volatile int port2CPU;
    private volatile int port3CPU;
    private volatile int interruptVector;
    private volatile boolean interruptsSupported;

    public DiskSettings(PluginSettings settings) {
        this.settings = Objects.requireNonNull(settings);

        this.port1CPU = settings.getInt(KEY_PORT1_CPU).orElse(DEFAULT_CPU_PORT1);
        this.port2CPU = settings.getInt(KEY_PORT2_CPU).orElse(DEFAULT_CPU_PORT2);
        this.port3CPU = settings.getInt(KEY_PORT3_CPU).orElse(DEFAULT_CPU_PORT3);
        this.interruptVector = settings.getInt(KEY_INTERRUPT_VECTOR).orElse(DEFAULT_INTERRUPT_VECTOR);
        this.interruptsSupported = settings.getBoolean(KEY_INTERRUPTS_SUPPORTED).orElse(DEFAULT_INTERRUPTS_SUPPORTED);

        List<String> imageFormats = settings.getArray(KEY_CPM_IMAGE_FORMATS);
        for (int i = 1; i < imageFormats.size(); i += 2) {
            cpmImageFormats.put(imageFormats.get(i - 1), imageFormats.get(i));
        }
        for (int i = 0; i < driveSettings.length; i++) {
            String imagePath = settings.getString(KEY_IMAGE + i).orElse(null);
            driveSettings[i] = new DriveSettings(
                    settings.getInt(KEY_SECTOR_SIZE + i).orElse(DEFAULT_SECTOR_SIZE),
                    settings.getInt(KEY_SECTORS_PER_TRACK + i).orElse(DEFAULT_SECTORS_PER_TRACK),
                    imagePath,
                    settings.getBoolean(KEY_IMAGE_MOUNTED + i).orElse(imagePath != null),
                    settings.getBoolean(KEY_READ_ONLY + i).orElse(false));
        }
    }

    public void addObserver(SettingsObserver observer) {
        observers.add(observer);
    }

    public void clearObservers() {
        observers.clear();
    }

    public DriveSettings getDriveSettings(int drive) {
        return driveSettings[drive];
    }

    public void setDriveSettings(int drive, DriveSettings driveSettings) {
        if (drive < 0 || drive > 15) {
            throw new IllegalArgumentException("88-DCDD: Only drive from 0-15 is allowed");
        }

        this.driveSettings[drive] = driveSettings;
        settings.set(KEY_SECTOR_SIZE + drive, driveSettings.sectorSize);
        settings.set(KEY_SECTORS_PER_TRACK + drive, driveSettings.sectorsPerTrack);
        settings.set(KEY_IMAGE + drive, driveSettings.imagePath);
        settings.set(KEY_IMAGE_MOUNTED + drive, driveSettings.mounted);
        settings.set(KEY_READ_ONLY + drive, driveSettings.readOnly ? true : null);
        notifySettingsChanged();
    }

    public synchronized String getCpmFormat(Path path) {
        return cpmImageFormats.get(path.toAbsolutePath().normalize().toString());
    }

    public synchronized void setCpmFormat(Path path, String format) {
        String key = path.toAbsolutePath().normalize().toString();
        Map<String, String> updated = new LinkedHashMap<>(cpmImageFormats);
        if (format == null) updated.remove(key);
        else updated.put(key, format);
        settings.set(KEY_CPM_IMAGE_FORMATS, updated.entrySet().stream()
                .flatMap(entry -> Stream.of(entry.getKey(), entry.getValue())).collect(Collectors.toList()));
        cpmImageFormats.clear();
        cpmImageFormats.putAll(updated);
    }

    public int getPort1CPU() {
        return port1CPU;
    }

    public void setPort1CPU(int port1CPU) {
        if (port1CPU < 0 || port1CPU > 0xFF) {
            throw new IllegalArgumentException("88-DCDD: CPU port 1 allowed range: 0-255");
        }
        this.port1CPU = port1CPU;
        settings.set(KEY_PORT1_CPU, port1CPU);
        notifySettingsChanged();
    }

    public int getPort2CPU() {
        return port2CPU;
    }

    public void setPort2CPU(int port2CPU) {
        if (port2CPU < 0 || port2CPU > 0xFF) {
            throw new IllegalArgumentException("88-DCDD: CPU port 2 allowed range: 0-255");
        }
        this.port2CPU = port2CPU;
        settings.set(KEY_PORT2_CPU, port2CPU);
        notifySettingsChanged();
    }

    public int getPort3CPU() {
        return port3CPU;
    }

    public void setPort3CPU(int port3CPU) {
        if (port3CPU < 0 || port3CPU > 0xFF) {
            throw new IllegalArgumentException("88-DCDD: CPU port 3 allowed range: 0-255");
        }
        this.port3CPU = port3CPU;
        settings.set(KEY_PORT3_CPU, port3CPU);
        notifySettingsChanged();
    }

    public int getInterruptVector() {
        return interruptVector;
    }

    public void setInterruptVector(int interruptVector) {
        if (interruptVector < 0 || interruptVector > 7) {
            throw new IllegalArgumentException("88-DCDD: Interrupt vector must be in range 0-7");
        }
        this.interruptVector = interruptVector;
        settings.set(KEY_INTERRUPT_VECTOR, interruptVector);
        notifySettingsChanged();
    }

    public boolean getInterruptsSupported() {
        return interruptsSupported;
    }

    public void setInterruptsSupported(boolean value) {
        this.interruptsSupported = value;
        settings.set(KEY_INTERRUPTS_SUPPORTED, value);
        notifySettingsChanged();
    }

    private void notifySettingsChanged() {
        observers.forEach(SettingsObserver::settingsChanged);
    }

    @FunctionalInterface
    public interface SettingsObserver {

        void settingsChanged();
    }

    @Immutable
    public static class DriveSettings {
        public final static DriveSettings DEFAULT = new DriveSettings(
                DEFAULT_SECTOR_SIZE, DEFAULT_SECTORS_PER_TRACK, null, false);

        public final int sectorSize;
        public final int sectorsPerTrack;
        public final String imagePath;
        public final boolean mounted;
        public final boolean readOnly;

        public DriveSettings(int sectorSize, int sectorsPerTrack, String imagePath, boolean mounted) {
            this(sectorSize, sectorsPerTrack, imagePath, mounted, false);
        }

        public DriveSettings(int sectorSize, int sectorsPerTrack, String imagePath, boolean mounted, boolean readOnly) {
            this.sectorSize = sectorSize;
            this.sectorsPerTrack = sectorsPerTrack;
            this.imagePath = imagePath;
            this.mounted = mounted;
            this.readOnly = readOnly;
        }
    }
}
