/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88pio.PioBoard;
import net.emustudio.plugins.device.mits88pio.api.PioContext;
import org.easymock.Capture;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.easymock.EasyMock.anyObject;
import static org.easymock.EasyMock.capture;
import static org.easymock.EasyMock.createMock;
import static org.easymock.EasyMock.createNiceMock;
import static org.easymock.EasyMock.eq;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.newCapture;
import static org.easymock.EasyMock.replay;
import static org.easymock.EasyMock.verify;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class DeviceImplTest {

    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    private final TestSettings settings = new TestSettings();
    private Context8080 cpu;
    private ContextPool pool; // fails if the device asks for a context which the test does not expect

    @Before
    public void setUp() {
        cpu = createMock(Context8080.class);
        pool = createMock(ContextPool.class);
    }

    @Test
    public void testSimhControllerMountsImagesWithGeometryFromSettings() throws Exception {
        Path image = temporary.newFile("a.dsk").toPath();
        settings.with(HdskSettings.IMAGES, List.of(Path.of(""), image))
                .with(HdskSettings.READ_ONLY, List.of(false, true))
                .with(HdskSettings.SECTOR_SIZES, List.of(0L, 512L))
                .with(HdskSettings.SECTORS_PER_TRACK, List.of(0L, 64L));
        expectSimhContexts();
        Capture<DeviceContext<Byte>> attached = newCapture();
        expect(cpu.attachDevice(eq(0xFD), capture(attached))).andReturn(true);
        cpu.detachDevice(0xFD);

        DeviceImpl device = createDevice();
        device.initialize();
        HdskController controller = (HdskController) attached.getValue();
        assertEquals(Optional.empty(), controller.getImage(0));
        assertEquals(Optional.of(image), controller.getImage(1));
        assertTrue(controller.isReadOnly(1));
        assertEquals(HardDisk.DEFAULT_SECTOR_SIZE, controller.getSectorSize(0));
        assertEquals(HardDisk.DEFAULT_SECTORS_PER_TRACK, controller.getSectorsPerTrack(0));
        assertEquals(512, controller.getSectorSize(1));
        assertEquals(64, controller.getSectorsPerTrack(1));

        device.destroy();
        verify(cpu, pool);
    }

    @Test
    public void testSimhPortConflictDoesNotDetachTheOtherDevice() throws Exception {
        expectSimhContexts();
        expect(cpu.attachDevice(eq(0xFD), anyObject())).andReturn(false);

        DeviceImpl device = createDevice();
        assertThrows(PluginInitializationException.class, device::initialize);

        device.destroy();
        verify(cpu, pool);
    }

    @Test
    public void testInvalidGeometryFailsInitialization() throws Exception {
        settings.with(HdskSettings.SECTOR_SIZES, List.of(137L));
        expectSimhContexts();

        assertThrows(PluginInitializationException.class, createDevice()::initialize);
    }

    @Test
    public void testMitsControllerUsesOnlyThePioBoardAndDisconnectsFromIt() throws Exception {
        settings.with(HdskSettings.CONTROLLER_TYPE, "MITS");
        PioBoard pio = new PioBoard(0xA0, 2);
        expect(pool.getOrThrow(PioContext.class)).andReturn(pio);

        DeviceImpl device = createDevice();
        device.initialize();
        assertEquals(Optional.of("MITS 88-HDSK"), pio.getPeripheralTitle());
        device.destroy();
        assertEquals(Optional.empty(), pio.getPeripheralTitle());
        verify(cpu, pool);
    }

    @Test
    public void testMitsControllerKeepsAnotherPeripheralConnected() throws Exception {
        settings.with(HdskSettings.CONTROLLER_TYPE, "MITS");
        PioBoard pio = new PioBoard(0xA0, 2);
        try (MhdskController other = new MhdskController(pio)) {
            pio.attachPeripheral(other);
            expect(pool.getOrThrow(PioContext.class)).andReturn(pio);

            DeviceImpl device = createDevice();
            assertThrows(PluginInitializationException.class, device::initialize);
            device.destroy();

            assertEquals(Optional.of("MITS 88-HDSK"), pio.getPeripheralTitle());
        }
    }

    @Test
    public void testMitsControllerNeedsTwoPias() throws Exception {
        settings.with(HdskSettings.CONTROLLER_TYPE, "MITS");
        expect(pool.getOrThrow(PioContext.class)).andReturn(new PioBoard(0xA0, 1));

        assertThrows(PluginInitializationException.class, createDevice()::initialize);
    }

    @Test
    public void testRelativeImageIsInMediaAndSavingKeepsItRelative() throws Exception {
        Path relative = Path.of("altair8800", "a.dsk");
        Path image = temporary.newFolder("media", "altair8800").toPath().resolve("a.dsk");
        Files.createFile(image);
        Path absolute = temporary.newFile("b.dsk").toPath();
        settings.with(HdskSettings.IMAGES, List.of(relative, absolute));
        String home = System.getProperty("emustudio.home");
        System.setProperty("emustudio.home", temporary.getRoot().toString());
        try {
            HdskSettings hdskSettings = new HdskSettings(settings);
            assertEquals(Optional.of(image), hdskSettings.getImage(0));
            assertEquals(Optional.of(absolute), hdskSettings.getImage(1));
            try (HdskController controller = new HdskController(null)) {
                controller.attach(0, image, true);
                hdskSettings.saveImage(controller, 0);
            }
            assertEquals(List.of(relative, absolute), settings.values.get(HdskSettings.IMAGES));
            assertEquals(List.of(true), settings.values.get(HdskSettings.READ_ONLY));
        } finally {
            if (home == null) {
                System.clearProperty("emustudio.home");
            } else {
                System.setProperty("emustudio.home", home);
            }
        }
    }

    @Test
    public void testSavingADriveKeepsSettingsOfOtherDrives() throws Exception {
        Path missing = Path.of("not-mounted.dsk"); // for example on a removable disk
        settings.with(HdskSettings.IMAGES, List.of(missing));
        Path image = Files.createFile(temporary.getRoot().toPath().resolve("c.dsk"));
        try (HdskController controller = new HdskController(null)) {
            HdskSettings hdskSettings = new HdskSettings(settings);
            controller.attach(2, image, true);
            hdskSettings.saveImage(controller, 2);
            assertEquals(List.of(missing, Path.of(""), image), settings.values.get(HdskSettings.IMAGES));
            assertEquals(List.of(false, false, true), settings.values.get(HdskSettings.READ_ONLY));

            Path fromDialog = Path.of("from-settings-dialog.dsk");
            settings.with(HdskSettings.IMAGES, List.of(missing, Path.of(""), fromDialog));
            controller.attach(2, image, false);
            hdskSettings.saveReadOnly(controller, 2);
            assertEquals(List.of(missing, Path.of(""), fromDialog), settings.values.get(HdskSettings.IMAGES));
            assertEquals(List.of(), settings.values.get(HdskSettings.READ_ONLY));

            controller.detach(2);
            hdskSettings.saveImage(controller, 2);
            assertEquals(List.of(missing), settings.values.get(HdskSettings.IMAGES));
        }
    }

    @SuppressWarnings("unchecked")
    private void expectSimhContexts() throws PluginInitializationException {
        MemoryContext<Byte> memory = createNiceMock(MemoryContext.class);
        expect(memory.getCellType()).andReturn(Byte.class).anyTimes();
        replay(memory);
        expect(pool.getOrThrow(Context8080.class)).andReturn(cpu);
        expect(pool.getOrThrow(MemoryContext.class)).andReturn(memory);
    }

    private DeviceImpl createDevice() {
        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        replay(api, pool, cpu);
        return new DeviceImpl(0, api, settings);
    }
}
