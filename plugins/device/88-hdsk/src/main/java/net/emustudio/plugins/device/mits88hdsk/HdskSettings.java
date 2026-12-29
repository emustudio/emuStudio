/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import net.emustudio.emulib.application.PluginSettings;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Settings of the device. Settings of drives are lists, the item at index 0 belongs to the first drive. A missing item
 * means the default, and so does an empty path, {@code false}, and {@code 0}.
 */
public final class HdskSettings {
    static final String CONTROLLER_TYPE = "controller_type";
    static final String IMAGES = "images";
    static final String READ_ONLY = "read_only";
    static final String SECTOR_SIZES = "sector_sizes";
    static final String SECTORS_PER_TRACK = "sectors_per_track";

    private static final Path NO_IMAGE = Path.of("");

    private final PluginSettings settings;
    private final ControllerType controllerType;

    HdskSettings(PluginSettings settings) {
        this.settings = settings;
        String type = settings.getString(CONTROLLER_TYPE).orElse(ControllerType.SIMH.name());
        try {
            this.controllerType = ControllerType.valueOf(type);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Controller must be SIMH or MITS, but it is " + type, e);
        }
    }

    ControllerType getControllerType() {
        return controllerType;
    }

    /**
     * @param drive drive index
     * @return image to mount; a relative path starts in directory {@code media} of the emuStudio installation
     */
    Optional<Path> getImage(int drive) {
        return getStoredImage(drive).map(HdskSettings::inMedia);
    }

    private Optional<Path> getStoredImage(int drive) {
        return getItem(IMAGES, Path.class, drive).filter(path -> !path.toString().isBlank());
    }

    private static Path inMedia(Path path) {
        return Path.of(System.getProperty("emustudio.home", ""), "media").resolve(path);
    }

    boolean isReadOnly(int drive) {
        return getItem(READ_ONLY, Boolean.class, drive).orElse(false);
    }

    int getSectorSize(int drive) {
        return getItem(SECTOR_SIZES, Long.class, drive).filter(size -> size != 0).map(Math::toIntExact)
                .orElse(HardDisk.DEFAULT_SECTOR_SIZE);
    }

    int getSectorsPerTrack(int drive) {
        return getItem(SECTORS_PER_TRACK, Long.class, drive).filter(sectors -> sectors != 0).map(Math::toIntExact)
                .orElse(HardDisk.DEFAULT_SECTORS_PER_TRACK);
    }

    /**
     * Saves the image mounted in a drive and its write protection, so they are the same after the next start. Settings
     * of other drives do not change.
     *
     * @param drives drives
     * @param drive  index of the drive to save
     */
    public void saveImage(DriveController drives, int drive) {
        Optional<Path> image = drives.getImage(drive);
        if (!image.equals(getImage(drive))) { // otherwise a relative path would become absolute
            setItem(IMAGES, Path.class, drive, image.orElse(NO_IMAGE), NO_IMAGE);
        }
        saveReadOnly(drives, drive);
    }

    /**
     * Saves write protection of a drive. Nothing else changes, because the user could have set another image in the
     * Settings dialog since the computer was opened.
     *
     * @param drives drives
     * @param drive  index of the drive to save
     */
    public void saveReadOnly(DriveController drives, int drive) {
        setItem(READ_ONLY, Boolean.class, drive, drives.isReadOnly(drive), false);
    }

    /**
     * Saves geometry of a drive.
     *
     * @param drives drives with editable geometry
     * @param drive  index of the drive to save
     */
    public void saveGeometry(DriveController drives, int drive) {
        setItem(SECTOR_SIZES, Long.class, drive, (long) drives.getSectorSize(drive),
                (long) HardDisk.DEFAULT_SECTOR_SIZE);
        setItem(SECTORS_PER_TRACK, Long.class, drive, (long) drives.getSectorsPerTrack(drive),
                (long) HardDisk.DEFAULT_SECTORS_PER_TRACK);
    }

    private <T> void setItem(String name, Class<T> type, int drive, T value, T defaultValue) {
        List<T> items = new ArrayList<>(settings.getList(name, type).orElse(List.of()));
        while (items.size() <= drive) {
            items.add(defaultValue);
        }
        items.set(drive, value);
        while (!items.isEmpty() && items.get(items.size() - 1).equals(defaultValue)) {
            items.remove(items.size() - 1);
        }
        settings.set(name, items);
    }

    private <T> Optional<T> getItem(String name, Class<T> type, int drive) {
        return settings.getList(name, type).filter(list -> drive < list.size()).map(list -> list.get(drive));
    }

    enum ControllerType {
        /**
         * HDSK of simh: CPU port and DMA
         */
        SIMH,
        /**
         * MITS 88-HDSK behind 88-4PIO
         */
        MITS
    }
}
