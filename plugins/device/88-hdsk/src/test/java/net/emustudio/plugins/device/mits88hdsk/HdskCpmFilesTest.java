/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import net.emustudio.emulib.application.MachineControl;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.DriveIO;
import net.emustudio.plugins.device.mits88pio.PioBoard;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class HdskCpmFilesTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    private static MachineControl pausedMachine() {
        MachineControl machine = mock(MachineControl.class);
        expect(machine.isTimedRunning()).andReturn(false).anyTimes();
        expect(machine.runWhilePaused(anyObject())).andAnswer(() -> {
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

    @Test
    public void aConflictingUploadLeavesTheEntireBatchUnwritten() throws Exception {
        try (HdskController controller = new HdskController(null)) {
            Path image = temporary.getRoot().toPath().resolve("simh.dsk");
            DriveIO.format(image, HdskCpmFormat.SIMH);
            controller.attach(0, image);
            HdskCpmFiles files = new HdskCpmFiles(controller, null, pausedMachine());
            Path first = Files.writeString(temporary.newFolder("first").toPath().resolve("SAME.TXT"), "first");
            Path second = Files.writeString(temporary.newFolder("second").toPath().resolve("same.txt"), "second");

            var failure = assertThrows(CompletionException.class,
                    () -> files.upload(files.mounted(0), List.of(first, second)).join());

            assertTrue(HdskCpmFiles.errorMessage(failure).contains("already exists"));
            assertTrue(files.list(files.mounted(0)).isEmpty());
        }
    }

    @Test
    public void simhRejectsWritesDuringAGuestTransferAndAfterRemount() throws Exception {
        try (HdskController controller = new HdskController(null)) {
            Path image = temporary.getRoot().toPath().resolve("simh.dsk");
            DriveIO.format(image, HdskCpmFormat.SIMH);
            controller.attach(0, image);
            HdskCpmFiles files = new HdskCpmFiles(controller, null, pausedMachine());
            HdskCpmFiles.Image original = files.mounted(0);
            Path source = Files.writeString(temporary.getRoot().toPath().resolve("READ.TXT"), "data");

            controller.writeData(HdskController.PORT, HdskController.WRITE);
            var activeWrite = assertThrows(CompletionException.class, () -> files.upload(original, List.of(source)).join());
            assertTrue(HdskCpmFiles.errorMessage(activeWrite).contains("guest disk transfer"));

            controller.reset();
            controller.attach(0, image, true);
            assertThrows(IOException.class, () -> files.list(original));
            HdskCpmFiles.Image readOnly = files.mounted(0);
            assertTrue(files.list(readOnly).isEmpty());
            var protectedWrite = assertThrows(CompletionException.class, () -> files.upload(readOnly, List.of(source)).join());
            assertTrue(HdskCpmFiles.errorMessage(protectedWrite).contains("write-protected"));
        }
    }

    @Test
    public void mitsCanDownloadFromAReadOnlyPlatterAndKeepsEmptyFilesEmpty() throws Exception {
        try (MhdskController controller = new MhdskController(new PioBoard(0xA0, 2))) {
            Path image = temporary.getRoot().toPath().resolve("mits.dsk");
            DriveIO.format(image, HdskCpmFormat.MITS);
            controller.attach(0, image, false);
            Path original = Files.writeString(temporary.getRoot().toPath().resolve("TEXT.TXT"), "MITS test\r\n");
            Path empty = temporary.newFile("EMPTY.TXT").toPath();
            HdskCpmFiles files = new HdskCpmFiles(null, controller, pausedMachine());
            files.upload(files.mounted(0), List.of(original, empty)).join();

            controller.attach(0, image, true);
            HdskCpmFiles.Image mounted = files.mounted(0);
            var entries = files.list(mounted);
            Path export = temporary.newFolder("download").toPath();
            files.download(mounted, entries, export);

            assertArrayEquals(Files.readAllBytes(original), Files.readAllBytes(export.resolve("TEXT.TXT")));
            assertEquals(0, Files.size(export.resolve("EMPTY.TXT")));
            assertThrows(CompletionException.class, () -> files.delete(mounted, entries).join());
            assertEquals(entries, files.list(mounted));
        }
    }
}
