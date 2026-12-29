/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88floppy;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.ProgramLoader;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import org.easymock.Capture;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DeviceImplTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    private Context8080 cpu;
    private Dialogs dialogs;
    private TestSettings settings;

    @Before
    public void setUp() {
        cpu = createMock(Context8080.class);
        dialogs = createMock(Dialogs.class);
        settings = new TestSettings();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private DeviceImpl createDevice(CompilerContext<?> compiler) throws PluginInitializationException {
        ContextPool pool = createMock(ContextPool.class);
        expect(pool.getOrThrow(Context8080.class)).andReturn(cpu).anyTimes();
        expect(pool.get(CompilerContext.class)).andReturn(Optional.ofNullable(compiler)).anyTimes();
        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        expect(api.getDialogs()).andReturn(dialogs).anyTimes();
        replay(pool, api, cpu, dialogs);
        return new DeviceImpl(0L, api, settings);
    }

    @Test
    public void testPortsAreAttachedAndDetachedOnDestroy() throws PluginInitializationException {
        settings.with(FloppySettings.STATUS_PORT, 0x18L).with(FloppySettings.CONTROL_PORT, 0x19L).with(FloppySettings.DATA_PORT, 0x1AL);
        Capture<DeviceContext<Byte>> status = newCapture();
        expect(cpu.attachDevice(eq(0x18), capture(status))).andReturn(true);
        expect(cpu.attachDevice(eq(0x19), anyObject())).andReturn(true);
        expect(cpu.attachDevice(eq(0x1A), anyObject())).andReturn(true);
        cpu.detachDevice(0x18);
        cpu.detachDevice(0x19);
        cpu.detachDevice(0x1A);

        DeviceImpl device = createDevice(null);
        device.initialize();
        assertEquals((byte) 0xFF, (byte) status.getValue().read(0x18));
        device.destroy();

        verify(cpu);
    }

    @Test(expected = PluginInitializationException.class)
    public void testTakenPortFailsInitialization() throws PluginInitializationException {
        expect(cpu.attachDevice(eq(0x08), anyObject())).andReturn(true);
        expect(cpu.attachDevice(eq(0x09), anyObject())).andReturn(false);
        createDevice(null).initialize();
    }

    @Test(expected = PluginInitializationException.class)
    public void testSamePortsFailInitialization() throws PluginInitializationException {
        settings.with(FloppySettings.DATA_PORT, 0x08L);
        createDevice(null).initialize();
    }

    @Test(expected = PluginInitializationException.class)
    public void testTooManyDrivesFailInitialization() throws PluginInitializationException {
        settings.with(FloppySettings.SECTOR_SIZES, List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L, 12L, 13L, 14L, 15L, 16L, 17L));
        createDevice(null).initialize();
    }

    @Test(expected = PluginInitializationException.class)
    public void testTooManySectorsPerTrackFailInitialization() throws PluginInitializationException {
        settings.with(FloppySettings.SECTORS_PER_TRACK, List.of(33L));
        createDevice(null).initialize();
    }

    @Test
    public void testZeroGeometryOfADriveMeansTheDefault() throws PluginInitializationException {
        settings.with(FloppySettings.SECTOR_SIZES, List.of(0L, 128L)).with(FloppySettings.SECTORS_PER_TRACK, List.of(0L, 26L));

        FloppySettings floppySettings = new FloppySettings(settings);

        assertEquals(FloppySettings.DEFAULT_SECTOR_SIZE, floppySettings.getSectorSize(0));
        assertEquals(FloppySettings.DEFAULT_SECTORS_PER_TRACK, floppySettings.getSectorsPerTrack(0));
        assertEquals(128, floppySettings.getSectorSize(1));
        assertEquals(26, floppySettings.getSectorsPerTrack(1));
    }

    @Test
    public void testChangeOfADriveKeepsValuesStoredForOtherDrivesSinceTheStart() throws PluginInitializationException {
        Path a = Path.of("a.dsk");
        Path b = Path.of("b.dsk");
        Path c = Path.of("c.dsk");
        settings.with(FloppySettings.IMAGES, List.of(a));
        FloppySettings floppySettings = new FloppySettings(settings);
        // the Settings dialog
        settings.with(FloppySettings.IMAGES, List.of(b))
                .with(FloppySettings.READ_ONLY, List.of(true))
                .with(FloppySettings.SECTOR_SIZES, List.of(128L))
                .with(FloppySettings.CPM_FORMATS, List.of("x"));

        floppySettings.setImage(2, c);
        floppySettings.setReadOnly(2, true);
        floppySettings.setGeometry(2, 256, 16);
        floppySettings.setCpmFormat(2, "y");

        assertEquals(List.of(b, Path.of(""), c), settings.values.get(FloppySettings.IMAGES));
        assertEquals(List.of(true, false, true), settings.values.get(FloppySettings.READ_ONLY));
        assertEquals(List.of(128L, 137L, 256L), settings.values.get(FloppySettings.SECTOR_SIZES));
        assertEquals(List.of(32L, 32L, 16L), settings.values.get(FloppySettings.SECTORS_PER_TRACK));
        assertEquals(List.of("x", "", "y"), settings.values.get(FloppySettings.CPM_FORMATS));

        floppySettings.setImage(2, null);
        assertEquals(List.of(b), settings.values.get(FloppySettings.IMAGES));
    }

    @Test(expected = PluginInitializationException.class)
    public void testUnknownControllerFailsInitialization() throws PluginInitializationException {
        settings.with(FloppySettings.CONTROLLER_TYPE, "unknown");
        createDevice(null).initialize();
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void testImagesFromSettingsAreMountedAndProgramLoaderIsRegistered() throws Exception {
        Path image = folder.newFile("b.dsk").toPath();
        Files.write(image, new byte[137 * 32]);
        settings.with(FloppySettings.IMAGES, List.of(Path.of(""), image))
                .with(FloppySettings.CPM_FORMAT_CATALOG, Path.of("src/main/files/config/88-floppy/cpm-formats.yaml"));
        Capture<DeviceContext<Byte>> status = newCapture();
        expect(cpu.attachDevice(eq(0x08), capture(status))).andReturn(true);
        expect(cpu.attachDevice(anyInt(), anyObject())).andReturn(true).times(2);
        cpu.detachDevice(anyInt());
        expectLastCall().times(3);
        CompilerContext compiler = createMock(CompilerContext.class);
        Capture<ProgramLoader> loader = newCapture();
        compiler.addProgramLoader(eq("CP/M disk"), capture(loader));
        compiler.removeProgramLoader(anyObject());
        replay(compiler);

        DeviceImpl device = createDevice(compiler);
        device.initialize();

        status.getValue().write(0x08, (byte) 1);
        assertEquals((byte) 0xA5, (byte) status.getValue().read(0x08));
        status.getValue().write(0x08, (byte) 0);
        assertEquals((byte) 0xFF, (byte) status.getValue().read(0x08));
        assertTrue(loader.hasCaptured());

        device.destroy();
        verify(compiler, cpu);
    }

    @Test
    public void testRelativeImageIsInMediaAndCatalogInInstallation() throws Exception {
        Path image = folder.newFolder("media", "altair8800").toPath().resolve("a.dsk");
        Files.write(image, new byte[137 * 32]);
        settings.with(FloppySettings.IMAGES, List.of(Path.of("altair8800", "a.dsk")));
        Capture<DeviceContext<Byte>> status = newCapture();
        expect(cpu.attachDevice(eq(0x08), capture(status))).andReturn(true);
        expect(cpu.attachDevice(anyInt(), anyObject())).andReturn(true).times(2);
        cpu.detachDevice(anyInt());
        expectLastCall().times(3);
        String home = System.getProperty("emustudio.home");
        System.setProperty("emustudio.home", folder.getRoot().toString());
        try {
            DeviceImpl device = createDevice(null);
            device.initialize();
            status.getValue().write(0x08, (byte) 0);
            assertEquals((byte) 0xA5, (byte) status.getValue().read(0x08));
            device.destroy();
            assertEquals(
                    folder.getRoot().toPath().resolve("config/88-floppy/cpm-formats.yaml"),
                    new FloppySettings(settings).getCpmFormatCatalog()
            );
        } finally {
            if (home == null) {
                System.clearProperty("emustudio.home");
            } else {
                System.setProperty("emustudio.home", home);
            }
        }
    }

    @Test
    public void testMissingImageIsReported() throws Exception {
        settings.with(FloppySettings.IMAGES, List.of(folder.getRoot().toPath().resolve("missing.dsk")));
        expect(cpu.attachDevice(anyInt(), anyObject())).andReturn(true).times(3);
        dialogs.showError(anyString(), anyString());
        expectLastCall().once();

        createDevice(null).initialize();

        verify(dialogs);
    }
}
