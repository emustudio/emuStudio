/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy;

import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.ThreadSafe;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Settings of the floppy disk controller. Settings of drives are lists; the item at index 0 belongs to drive A, at index 1 to drive B, and
 * so on. A missing item means the default.
 */
@ThreadSafe
public class FloppySettings {
    public static final String CONTROLLER_TYPE = "controller_type";
    public static final String IMAGES = "images";
    public static final String READ_ONLY = "read_only";
    public static final String SECTOR_SIZES = "sector_sizes";
    public static final String SECTORS_PER_TRACK = "sectors_per_track";
    public static final String CPM_FORMATS = "cpm_formats";
    public static final String CPM_FORMAT_CATALOG = "cpm_format_catalog";
    public static final String STATUS_PORT = "status_port";
    public static final String CONTROL_PORT = "control_port";
    public static final String DATA_PORT = "data_port";
    public static final String INTERRUPTS_SUPPORTED = "interrupts_supported";
    public static final String INTERRUPT_VECTOR = "interrupt_vector";

    public static final int DRIVES_COUNT = 16;
    public static final int DEFAULT_SECTOR_SIZE = 137;
    public static final int DEFAULT_SECTORS_PER_TRACK = 32;
    public static final int MAX_SECTOR_SIZE = 0xFFFF;
    public static final int MAX_SECTORS_PER_TRACK = 32; // the status port has 5 bits for the sector number

    static final Path DEFAULT_CPM_FORMAT_CATALOG = Path.of("config", "88-floppy", "cpm-formats.yaml");

    private final PluginSettings settings;
    private final ControllerType controllerType;
    private final int statusPort;
    private final int controlPort;
    private final int dataPort;
    private final Path cpmFormatCatalog;

    @GuardedBy("this")
    private final Path[] images = new Path[DRIVES_COUNT];
    @GuardedBy("this")
    private final Boolean[] readOnly = new Boolean[DRIVES_COUNT]; // true, or null
    @GuardedBy("this")
    private final int[] sectorSizes = new int[DRIVES_COUNT];
    @GuardedBy("this")
    private final int[] sectorsPerTrack = new int[DRIVES_COUNT];
    @GuardedBy("this")
    private final String[] cpmFormats = new String[DRIVES_COUNT];

    private volatile boolean interruptsSupported;
    private volatile int interruptVector;

    public FloppySettings(PluginSettings settings) throws PluginInitializationException {
        this.settings = settings;
        this.controllerType = readControllerType();
        this.statusPort = readPort(STATUS_PORT, 0x08);
        this.controlPort = readPort(CONTROL_PORT, 0x09);
        this.dataPort = readPort(DATA_PORT, 0x0A);
        if (statusPort == controlPort || statusPort == dataPort || controlPort == dataPort) {
            throw new PluginInitializationException("The floppy disk controller needs three different CPU ports");
        }
        this.cpmFormatCatalog = Path.of(System.getProperty("emustudio.home", "")).resolve(settings.getPath(CPM_FORMAT_CATALOG)
                .filter(path -> !path.toString().isBlank())
                .orElse(DEFAULT_CPM_FORMAT_CATALOG));
        this.interruptsSupported = settings.getBoolean(INTERRUPTS_SUPPORTED).orElse(true);
        this.interruptVector = readInt(INTERRUPT_VECTOR, 7, 0, 7);

        List<Path> imageList = readList(IMAGES, Path.class);
        for (int i = 0; i < imageList.size(); i++) {
            images[i] = isBlank(imageList.get(i)) ? null : imageList.get(i);
        }
        List<Boolean> readOnlyList = readList(READ_ONLY, Boolean.class);
        for (int i = 0; i < readOnlyList.size(); i++) {
            readOnly[i] = Boolean.TRUE.equals(readOnlyList.get(i)) ? true : null;
        }
        readGeometry(SECTOR_SIZES, sectorSizes, DEFAULT_SECTOR_SIZE, MAX_SECTOR_SIZE);
        readGeometry(SECTORS_PER_TRACK, sectorsPerTrack, DEFAULT_SECTORS_PER_TRACK, MAX_SECTORS_PER_TRACK);
        List<String> formatList = readList(CPM_FORMATS, String.class);
        for (int i = 0; i < formatList.size(); i++) {
            String format = formatList.get(i);
            cpmFormats[i] = (format == null || format.isBlank()) ? null : format.trim();
        }
    }

    public ControllerType getControllerType() {
        return controllerType;
    }

    public int getStatusPort() {
        return statusPort;
    }

    public int getControlPort() {
        return controlPort;
    }

    public int getDataPort() {
        return dataPort;
    }

    /**
     * @return YAML file with CP/M disk formats; a relative path in the settings starts in the emuStudio installation
     */
    public Path getCpmFormatCatalog() {
        return cpmFormatCatalog;
    }

    public boolean isInterruptsSupported() {
        return interruptsSupported;
    }

    public void setInterruptsSupported(boolean interruptsSupported) {
        this.interruptsSupported = interruptsSupported;
        settings.set(INTERRUPTS_SUPPORTED, interruptsSupported);
    }

    public int getInterruptVector() {
        return interruptVector;
    }

    public void setInterruptVector(int interruptVector) {
        if (interruptVector < 0 || interruptVector > 7) {
            throw new IllegalArgumentException("Interrupt vector must be 0 - 7");
        }
        this.interruptVector = interruptVector;
        settings.set(INTERRUPT_VECTOR, interruptVector);
    }

    /**
     * @param drive drive index
     * @return image as written in the settings; a relative path starts in directory {@code media}
     */
    public synchronized Optional<Path> getImage(int drive) {
        return Optional.ofNullable(images[drive]);
    }

    /**
     * Remembers the image mounted in a drive.
     *
     * @param drive drive index
     * @param image mounted image; null if the drive is empty
     */
    public synchronized void setImage(int drive, Path image) {
        images[drive] = isBlank(image) ? null : image;
        List<Path> list = new ArrayList<>();
        for (int i = 0; i <= lastIndex(images); i++) {
            list.add(images[i] == null ? Path.of("") : images[i]);
        }
        settings.set(IMAGES, list);
    }

    public synchronized boolean isReadOnly(int drive) {
        return readOnly[drive] != null;
    }

    public synchronized void setReadOnly(int drive, boolean readOnly) {
        this.readOnly[drive] = readOnly ? true : null;
        List<Boolean> list = new ArrayList<>();
        for (int i = 0; i <= lastIndex(this.readOnly); i++) {
            list.add(isReadOnly(i));
        }
        settings.set(READ_ONLY, list);
    }

    public synchronized int getSectorSize(int drive) {
        return controllerType == ControllerType.MDS ? ControllerType.MINIDISK_SECTOR_SIZE : sectorSizes[drive];
    }

    public synchronized int getSectorsPerTrack(int drive) {
        return controllerType == ControllerType.MDS
                ? ControllerType.MINIDISK_SECTORS_PER_TRACK
                : sectorsPerTrack[drive];
    }

    public synchronized void setGeometry(int drive, int sectorSize, int sectorsPerTrack) {
        checkGeometry(sectorSize, sectorsPerTrack);
        this.sectorSizes[drive] = sectorSize;
        this.sectorsPerTrack[drive] = sectorsPerTrack;
        settings.set(SECTOR_SIZES, toList(sectorSizes, DEFAULT_SECTOR_SIZE));
        settings.set(SECTORS_PER_TRACK, toList(this.sectorsPerTrack, DEFAULT_SECTORS_PER_TRACK));
    }

    /**
     * @param drive drive index
     * @return ID of the CP/M format selected for the drive; empty if the drive uses the first matching format
     */
    public synchronized Optional<String> getCpmFormat(int drive) {
        return Optional.ofNullable(cpmFormats[drive]);
    }

    public synchronized void setCpmFormat(int drive, String format) {
        cpmFormats[drive] = (format == null || format.isBlank()) ? null : format.trim();
        List<String> list = new ArrayList<>();
        for (int i = 0; i <= lastIndex(cpmFormats); i++) {
            list.add(cpmFormats[i] == null ? "" : cpmFormats[i]);
        }
        settings.set(CPM_FORMATS, list);
    }

    public static void checkGeometry(int sectorSize, int sectorsPerTrack) {
        if (sectorSize < 1 || sectorSize > MAX_SECTOR_SIZE) {
            throw new IllegalArgumentException("Sector size must be 1 - " + MAX_SECTOR_SIZE);
        }
        if (sectorsPerTrack < 1 || sectorsPerTrack > MAX_SECTORS_PER_TRACK) {
            throw new IllegalArgumentException("Sectors per track must be 1 - " + MAX_SECTORS_PER_TRACK);
        }
    }

    private ControllerType readControllerType() throws PluginInitializationException {
        String type = settings.getString(CONTROLLER_TYPE).orElse(ControllerType.DCDD.name());
        try {
            return ControllerType.valueOf(type);
        } catch (IllegalArgumentException e) {
            throw new PluginInitializationException("Setting " + CONTROLLER_TYPE + " must be DCDD or MDS, but is " + type, e);
        }
    }

    private int readPort(String name, int defaultPort) throws PluginInitializationException {
        return readInt(name, defaultPort, 0, 0xFF);
    }

    private int readInt(String name, int defaultValue, int min, int max) throws PluginInitializationException {
        long value = settings.getLong(name).orElse((long) defaultValue);
        if (value < min || value > max) {
            throw new PluginInitializationException("Setting " + name + " must be " + min + " - " + max + ", but is " + value);
        }
        return (int) value;
    }

    private <T> List<T> readList(String name, Class<T> itemType) throws PluginInitializationException {
        List<T> list = settings.getList(name, itemType).orElse(List.of());
        if (list.size() > DRIVES_COUNT) {
            throw new PluginInitializationException("Setting " + name + " can have at most " + DRIVES_COUNT
                    + " items (drives A - P), but it has " + list.size());
        }
        return list;
    }

    private void readGeometry(String name, int[] values, int defaultValue, int max) throws PluginInitializationException {
        Arrays.fill(values, defaultValue);
        List<Long> list = readList(name, Long.class);
        for (int i = 0; i < list.size(); i++) {
            long value = list.get(i);
            if (value < 1 || value > max) {
                throw new PluginInitializationException("Items of setting " + name + " must be 1 - " + max
                        + ", but drive " + (char) ('A' + i) + " has " + value);
            }
            values[i] = (int) value;
        }
    }

    private static List<Long> toList(int[] values, int defaultValue) {
        int last = -1;
        for (int i = 0; i < values.length; i++) {
            if (values[i] != defaultValue) {
                last = i;
            }
        }
        List<Long> list = new ArrayList<>();
        for (int i = 0; i <= last; i++) {
            list.add((long) values[i]);
        }
        return list;
    }

    private static int lastIndex(Object[] values) {
        for (int i = values.length - 1; i >= 0; i--) {
            if (values[i] != null) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isBlank(Path path) {
        return path == null || path.toString().isBlank();
    }
}
