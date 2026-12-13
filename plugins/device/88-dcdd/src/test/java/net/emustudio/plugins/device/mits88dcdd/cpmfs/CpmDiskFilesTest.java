/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.cpmfs;

import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88dcdd.DiskSettings;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmDiskFiles.FileEntry;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmDiskFiles.Target;
import net.emustudio.plugins.device.mits88dcdd.drive.Drive;
import net.emustudio.plugins.device.mits88dcdd.drive.DriveCollection;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class CpmDiskFilesTest {
    private static final String CPM_2 = "cpm2-simh";
    private static final String CPM_3 = "cpm3-simh";

    @Rule public final TemporaryFolder temporary = new TemporaryFolder();
    private final DriveCollection drives = new DriveCollection(createNiceMock(Context8080.class),
            new DiskSettings(PluginSettings.UNAVAILABLE), createNiceMock(Dialogs.class));
    private final CpmDiskFiles files = new CpmDiskFiles(drives, stoppedMachine(false));

    @After public void closeDrives() {
        drives.destroy();
    }

    @Test
    public void saveTargetsUserZeroAndDeleteLeavesTheOtherUsersFileAfterRemounting() throws IOException {
        Path image = newImage("files.dsk", CPM_2);
        byte[] otherUsersProgram = new byte[17_000];
        new Random(190).nextBytes(otherUsersProgram);
        byte[] program = {0x3E, 0x41, (byte) 0xC9};
        seedFileInUserArea(image, "HELLO.COM", otherUsersProgram, 5, 2);
        Target mounted = mount(1, image, CPM_2, false);

        files.save(mounted, "hello.com", program).join();
        assertEquals(List.of(new FileEntry(0, "HELLO.COM"), new FileEntry(5, "HELLO.COM")), files.list(mounted));

        files.delete(mounted, new FileEntry(5, "HELLO.COM")).join();
        Target remounted = mount(1, image, CPM_2, false);

        assertEquals(List.of(new FileEntry(0, "HELLO.COM")), files.list(remounted));
        try (DriveIO reopened = new DriveIO(image, format(CPM_2), READ)) {
            CpmFileSystem disk = new CpmFileSystem(reopened);
            assertArrayEquals(program, disk.readFileBytes("HELLO.COM"));
            assertEquals(1, disk.listValidFiles().count());
        }
    }

    @Test
    public void conflictsAndInvalidNamesPreserveBytesAndAllowAnotherFilename() throws IOException {
        Path image = newImage("rename.dsk", CPM_2);
        Target target = mount(0, image, CPM_2, false);
        files.save(target, "HELLO.COM", new byte[]{1, 2, 3}).join();
        byte[] before = Files.readAllBytes(image);

        CompletionException conflict = assertThrows(CompletionException.class,
                () -> files.save(target, "hello.com", new byte[]{5}).join());
        CompletionException invalid = assertThrows(CompletionException.class,
                () -> files.save(target, "../x.com", new byte[]{5}).join());

        assertTrue(CpmDiskFiles.errorMessage(conflict).contains("already exists"));
        assertTrue(CpmDiskFiles.errorMessage(invalid).contains("CP/M filename"));
        assertArrayEquals(before, Files.readAllBytes(image));
        files.save(target, "RETRY.COM", new byte[]{5}).join();
        assertEquals(List.of(new FileEntry(0, "HELLO.COM"), new FileEntry(0, "RETRY.COM")), files.list(target));
    }

    @Test
    public void staleSelectionCannotSaveOrDeleteOnTheSamePathAfterRemounting() throws IOException {
        Path image = newImage("remounted.dsk", CPM_3);
        Target first = mount(2, image, CPM_3, false);
        files.save(first, "PRESENT.COM", new byte[]{1}).join();
        Target replacement = mount(2, image, CPM_3, false);
        byte[] before = Files.readAllBytes(image);

        CompletionException saveFailure = assertThrows(CompletionException.class,
                () -> files.save(first, "HELLO.COM", new byte[]{2}).join());
        CompletionException deleteFailure = assertThrows(CompletionException.class,
                () -> files.delete(first, new FileEntry(0, "PRESENT.COM")).join());

        assertEquals("Drive image has changed", CpmDiskFiles.errorMessage(saveFailure));
        assertEquals("Drive image has changed", CpmDiskFiles.errorMessage(deleteFailure));
        assertArrayEquals(before, Files.readAllBytes(image));
        assertEquals(List.of(new FileEntry(0, "PRESENT.COM")), files.list(replacement));
    }

    @Test
    public void aGuestWriteStartedOnAnotherDriveBlocksBothMutations() throws IOException {
        Path targetImage = newImage("target.dsk", CPM_2);
        Target target = mount(0, targetImage, CPM_2, false);
        files.save(target, "KEEP.COM", new byte[]{2, 3}).join();
        mount(1, newImage("guest.dsk", CPM_2), CPM_2, false);
        drives.setCurrentDrive(1);
        Drive guest = drives.get(1);
        guest.select();
        guest.writeToPort2((short) 0x80);
        byte[] before = Files.readAllBytes(targetImage);

        CompletionException saveFailure = assertThrows(CompletionException.class,
                () -> files.save(target, "HELLO.COM", new byte[]{4}).join());
        CompletionException deleteFailure = assertThrows(CompletionException.class,
                () -> files.delete(target, new FileEntry(0, "KEEP.COM")).join());

        assertEquals("Guest sector write is in progress", CpmDiskFiles.errorMessage(saveFailure));
        assertEquals("Guest sector write is in progress", CpmDiskFiles.errorMessage(deleteFailure));
        assertArrayEquals(before, Files.readAllBytes(targetImage));
        guest.deselect();
        files.delete(target, new FileEntry(0, "KEEP.COM")).join();
        assertTrue(files.list(target).isEmpty());
    }

    @Test
    public void writeProtectedDriveCanBeBrowsedButCannotBeChanged() throws IOException {
        Path image = newImage("protected.dsk", CPM_2);
        Target writable = mount(0, image, CPM_2, false);
        files.save(writable, "KEEP.COM", new byte[]{1}).join();
        Target protectedDrive = mount(0, image, CPM_2, true);
        byte[] before = Files.readAllBytes(image);

        CompletionException saveFailure = assertThrows(CompletionException.class,
                () -> files.save(protectedDrive, "HELLO.COM", new byte[]{2}).join());
        CompletionException deleteFailure = assertThrows(CompletionException.class,
                () -> files.delete(protectedDrive, new FileEntry(0, "KEEP.COM")).join());

        assertTrue(files.writableTargets().isEmpty());
        assertEquals(List.of(new FileEntry(0, "KEEP.COM")), files.list(protectedDrive));
        assertEquals("Drive image is write-protected", CpmDiskFiles.errorMessage(saveFailure));
        assertEquals("Drive image is write-protected", CpmDiskFiles.errorMessage(deleteFailure));
        assertArrayEquals(before, Files.readAllBytes(image));
    }

    @Test
    public void timedSteppingBlocksWritesEvenBetweenGuestInstructions() throws IOException {
        Path image = newImage("timed.dsk", CPM_2);
        Target mounted = mount(0, image, CPM_2, false);
        files.save(mounted, "KEEP.COM", new byte[]{1}).join();
        var timedFiles = new CpmDiskFiles(drives, stoppedMachine(true));
        byte[] before = Files.readAllBytes(image);

        CompletionException saveFailure = assertThrows(CompletionException.class,
                () -> timedFiles.save(mounted, "HELLO.COM", new byte[]{2}).join());
        CompletionException deleteFailure = assertThrows(CompletionException.class,
                () -> timedFiles.delete(mounted, new FileEntry(0, "KEEP.COM")).join());

        assertEquals("Pause CPU first", CpmDiskFiles.errorMessage(saveFailure));
        assertEquals("Pause CPU first", CpmDiskFiles.errorMessage(deleteFailure));
        assertArrayEquals(before, Files.readAllBytes(image));
    }

    @Test
    public void configuredFormatsSupportMountedFileOperations() throws IOException {
        List<CpmFormat> formats = CpmFormat.load(CpmFormat.defaultPath());
        assertFalse(formats.isEmpty());
        FileEntry program = new FileEntry(0, "HELLO.COM");
        for (CpmFormat format : formats) {
            drives.get(0).setDriveSettings(new DiskSettings.DriveSettings(
                    format.sectorSize, format.dpb.driveSpt, null, false));
            Path image = temporary.getRoot().toPath().resolve(format.id + ".dsk");
            DriveIO.format(image, format);
            Target mounted = mount(0, image, format.id, false);

            assertEquals(format.id, List.of(mounted), files.writableTargets());
            files.save(mounted, "HELLO.COM", new byte[]{1, 2, 3}).join();
            assertEquals(format.id, List.of(program), files.list(mounted));
            files.delete(mounted, program).join();
            assertTrue(format.id, files.list(mounted).isEmpty());
        }
    }

    @Test
    public void minidiskFormatRequiresMinidiskDriveGeometry() throws IOException {
        String minidiskFormat = "cpm2-altair-minidisk-deramp";
        Path image = newImage("minidisk.dsk", minidiskFormat);
        Target mounted = mount(0, image, minidiskFormat, false);

        assertTrue(files.writableTargets().isEmpty());
        IOException failure = assertThrows(IOException.class, () -> files.list(mounted));
        assertEquals("Drive image does not match the selected CP/M format", failure.getMessage());
    }

    @Test
    public void extensionOnlyEmptyFileDoesNotPreventSavingToTheDisk() throws IOException {
        Path image = newImage("extension-only.dsk", CPM_2);
        CpmFormat format = format(CPM_2);
        try (DriveIO disk = new DriveIO(image, format, READ, WRITE)) {
            Position directory = format.blockToPosition(0);
            ByteBuffer record = disk.readRecord(directory);
            byte[] emptyFile = new byte[32];
            byte[] name = "        COM".getBytes(US_ASCII);
            System.arraycopy(name, 0, emptyFile, 1, name.length);
            record.put(emptyFile).rewind();
            disk.writeRecord(directory, record);
        }
        Target target = mount(0, image, CPM_2, false);

        assertEquals(List.of(target), files.writableTargets());
        files.save(target, "HELLO.COM", new byte[]{1}).join();
        assertEquals(List.of(new FileEntry(0, ".COM"), new FileEntry(0, "HELLO.COM")), files.list(target));
    }

    @Test
    public void imageWithDifferentDirectoryAllocationIsRejectedEvenWithMatchingGeometry() throws IOException {
        Path image = newImage("other-layout.dsk", CPM_3);
        Target correctFormat = mount(0, image, CPM_3, false);
        files.save(correctFormat, "FIRST.COM", new byte[]{1}).join();
        Target incorrectFormat = mount(0, image, CPM_2, false);
        byte[] before = Files.readAllBytes(image);

        CompletionException failure = assertThrows(CompletionException.class,
                () -> files.save(incorrectFormat, "HELLO.COM", new byte[]{2}).join());

        assertEquals("Image directory does not match the selected CP/M format", CpmDiskFiles.errorMessage(failure));
        assertTrue(files.writableTargets().isEmpty());
        assertArrayEquals(before, Files.readAllBytes(image));
    }

    @Test
    public void mountedImageBecomesAvailableWhenItsDirectoryIsWritten() throws IOException {
        byte[] formatted = Files.readAllBytes(newImage("formatted.dsk", CPM_2));
        Path image = temporary.newFile("partial.dsk").toPath();
        Target mounted = mount(0, image, CPM_2, false);
        assertTrue(files.writableTargets().isEmpty());

        Files.write(image, formatted);

        assertEquals(List.of(mounted), files.writableTargets());
        assertTrue(files.list(mounted).isEmpty());
    }

    private Target mount(int drive, Path image, String format, boolean readOnly) throws IOException {
        drives.get(drive).mount(image, format, readOnly);
        return files.mounted(drive).orElseThrow();
    }

    private Path newImage(String name, String profile) throws IOException {
        Path image = temporary.getRoot().toPath().resolve(name);
        DriveIO.format(image, format(profile));
        return image;
    }

    private static void seedFileInUserArea(Path image, String name, byte[] program, int user, int extents) throws IOException {
        CpmFormat format = format(CPM_2);
        try (DriveIO disk = new DriveIO(image, format, READ, WRITE)) {
            CpmFileSystem filesystem = new CpmFileSystem(disk);
            filesystem.writeFileBytes(name, program);
            Position directory = format.blockToPosition(0);
            ByteBuffer record = disk.readRecord(directory);
            for (int i = 0; i < extents; i++) record.put(i * 32, (byte) user);
            disk.writeRecord(directory, record);
        }
    }

    private static CpmFormat format(String id) {
        return CpmFormat.load(CpmFormat.defaultPath()).stream()
                .filter(format -> format.id.equals(id)).findFirst().orElseThrow();
    }

    private static MachineControl stoppedMachine(boolean timedRunning) {
        MachineControl machine = mock(MachineControl.class);
        expect(machine.isTimedRunning()).andReturn(timedRunning).anyTimes();
        expect(machine.mutate(anyObject())).andAnswer(() -> {
            Runnable mutation = getCurrentArgument(0);
            try {
                mutation.run();
                return CompletableFuture.completedFuture(null);
            } catch (RuntimeException failure) {
                return CompletableFuture.failedFuture(failure);
            }
        }).anyTimes();
        replay(machine);
        return machine;
    }
}
