/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.mits88dcdd;

import net.emustudio.emulib.io.cpmfs.CpmFileSystem;
import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.emulib.io.cpmfs.DriveIO;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88dcdd.drive.DiskController;
import net.emustudio.plugins.device.mits88dcdd.drive.Drive;
import org.easymock.Capture;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Function;

import static java.nio.file.StandardOpenOption.READ;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class CpmProgramLoaderTest {
    private static final Path CATALOG = Path.of("src/main/files/examples/altair8800/cpm-formats.yaml");

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private CpmFormatCatalog catalog;
    private CpmFormat format;
    private DcddSettings settings;
    private DiskController controller;
    private Dialogs dialogs;
    private Path image;

    @Before
    public void setUp() throws Exception {
        catalog = CpmFormatCatalog.load(CATALOG);
        format = catalog.find("cpm2-simh").orElseThrow();
        image = folder.getRoot().toPath().resolve("disk.dsk");
        DriveIO.format(image, format);

        settings = new DcddSettings(new TestSettings());
        controller = new DiskController(createNiceMock(Context8080.class), settings);
        dialogs = createMock(Dialogs.class);
    }

    @After
    public void tearDown() {
        controller.destroy();
    }

    private static CompiledProgram<ByteCode> program(Path outputFile, ByteCode.Block... blocks) {
        return new CompiledProgram<>(new ByteCode(List.of(blocks)), outputFile, OptionalInt.empty());
    }

    private byte[] readFile(String name) throws IOException {
        try (DriveIO io = new DriveIO(image, format, READ)) {
            return new CpmFileSystem(io).readFileBytes(name);
        }
    }

    @Test
    public void testProgramIsSavedAsComFile() throws Exception {
        controller.mount(1, image);
        CompiledProgram<ByteCode> program = program(Path.of("hello-world.hex"),
                new ByteCode.Block(0x100, new byte[]{1, 2}),
                new ByteCode.Block(0x104, new byte[]{5}));
        expect(dialogs.readString(anyString(), eq(CpmProgramLoader.TITLE), eq("HELLO-WO.COM")))
                .andReturn(Optional.of(" hello.com "));
        dialogs.showInfo(anyString(), eq(CpmProgramLoader.TITLE));
        replay(dialogs);

        CpmProgramLoader loader = new CpmProgramLoader(controller, settings, catalog, dialogs);
        assertTrue(loader.canLoad(program));
        loader.load(program);

        controller.umount(1);
        byte[] content = readFile("HELLO.COM");
        assertArrayEquals(new byte[]{1, 2, 0, 0, 5}, Arrays.copyOf(content, 5));
        verify(dialogs);
    }

    @Test
    public void testExistingFileIsReplacedAfterConfirmation() throws Exception {
        controller.mount(0, image);
        expect(dialogs.readString(anyString(), anyString(), anyString())).andReturn(Optional.of("X.COM")).times(2);
        expect(dialogs.ask(anyString(), anyString())).andReturn(Dialogs.Answer.YES);
        dialogs.showInfo(anyString(), anyString());
        expectLastCall().times(2);
        replay(dialogs);
        CpmProgramLoader loader = new CpmProgramLoader(controller, settings, catalog, dialogs);

        loader.load(program(Path.of("x.hex"), new ByteCode.Block(0x100, new byte[]{1})));
        loader.load(program(Path.of("x.hex"), new ByteCode.Block(0x100, new byte[]{2})));

        controller.umount(0);
        assertEquals(2, readFile("X.COM")[0]);
        verify(dialogs);
    }

    @Test
    public void testExistingFileIsKeptIfNotConfirmed() throws Exception {
        controller.mount(0, image);
        expect(dialogs.readString(anyString(), anyString(), anyString())).andReturn(Optional.of("X.COM")).times(2);
        expect(dialogs.ask(anyString(), anyString())).andReturn(Dialogs.Answer.NO);
        dialogs.showInfo(anyString(), anyString());
        replay(dialogs);
        CpmProgramLoader loader = new CpmProgramLoader(controller, settings, catalog, dialogs);

        loader.load(program(Path.of("x.hex"), new ByteCode.Block(0x100, new byte[]{1})));
        loader.load(program(Path.of("x.hex"), new ByteCode.Block(0x100, new byte[]{2})));

        controller.umount(0);
        assertEquals(1, readFile("X.COM")[0]);
        verify(dialogs);
    }

    @Test
    public void testCancelledDialogDoesNothing() throws Exception {
        controller.mount(0, image);
        expect(dialogs.readString(anyString(), anyString(), anyString())).andReturn(Optional.empty());
        replay(dialogs);

        new CpmProgramLoader(controller, settings, catalog, dialogs)
                .load(program(Path.of("x.hex"), new ByteCode.Block(0x100, new byte[]{1})));
        verify(dialogs);
    }

    @Test
    public void testUserChoosesDriveIfMoreAreWritable() throws Exception {
        Path other = folder.getRoot().toPath().resolve("other.dsk");
        DriveIO.format(other, format);
        controller.mount(0, other);
        controller.mount(2, image);
        Drive first = controller.getDrive(0);
        Drive second = controller.getDrive(2);
        Capture<Function<Drive, String>> text = newCapture();
        expect(dialogs.choose(anyString(), eq(CpmProgramLoader.TITLE), eq(List.of(first, second)), same(first),
                capture(text))).andReturn(Optional.of(second));
        expect(dialogs.readString(contains("C"), anyString(), anyString())).andReturn(Optional.of("X.COM"));
        dialogs.showInfo(anyString(), anyString());
        replay(dialogs);

        new CpmProgramLoader(controller, settings, catalog, dialogs)
                .load(program(Path.of("x.hex"), new ByteCode.Block(0x100, new byte[]{7})));

        assertEquals("C: disk.dsk", text.getValue().apply(second));
        controller.umount(2);
        assertEquals(7, readFile("X.COM")[0]);
        verify(dialogs);
    }

    @Test
    public void testCancelledChoiceOfDriveDoesNothing() throws Exception {
        Path other = folder.getRoot().toPath().resolve("other.dsk");
        DriveIO.format(other, format);
        controller.mount(0, image);
        controller.mount(1, other);
        expect(dialogs.choose(anyString(), anyString(), anyObject(), anyObject(), anyObject())).andReturn(Optional.empty());
        replay(dialogs);

        new CpmProgramLoader(controller, settings, catalog, dialogs)
                .load(program(Path.of("x.hex"), new ByteCode.Block(0x100, new byte[]{1})));
        verify(dialogs);
    }

    @Test(expected = IOException.class)
    public void testInvalidFileNameIsRejected() throws Exception {
        controller.mount(0, image);
        expect(dialogs.readString(anyString(), anyString(), anyString())).andReturn(Optional.of("TOOLONGNAME.COM"));
        replay(dialogs);

        new CpmProgramLoader(controller, settings, catalog, dialogs)
                .load(program(Path.of("x.hex"), new ByteCode.Block(0x100, new byte[]{1})));
    }

    @Test
    public void testCannotLoadWithoutWritableDrive() {
        replay(dialogs);
        CpmProgramLoader loader = new CpmProgramLoader(controller, settings, catalog, dialogs);
        assertFalse(loader.canLoad(program(Path.of("x.hex"), new ByteCode.Block(0x100, new byte[]{1}))));
    }

    @Test
    public void testCannotLoadProgramNotStartingAt100h() throws Exception {
        controller.mount(0, image);
        replay(dialogs);
        CpmProgramLoader loader = new CpmProgramLoader(controller, settings, catalog, dialogs);
        assertFalse(loader.canLoad(program(Path.of("x.hex"), new ByteCode.Block(0, new byte[]{1}))));
        assertFalse(loader.canLoad(program(Path.of("x.hex"),
                new ByteCode.Block(0x100, new byte[]{1}), new ByteCode.Block(0x80, new byte[]{1}))));
        assertFalse(CpmProgramLoader.toComFile(new ByteCode(List.of(
                new ByteCode.Block(0x100, new byte[]{1}), new ByteCode.Block(0xFFFF, new byte[]{1, 2})))).isPresent());
    }
}
