/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd.gui;

import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.payload.Artifact;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.payload.ByteBlock;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88dcdd.DiskSettings;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmDiskFiles;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.CpmFormat;
import net.emustudio.plugins.device.mits88dcdd.cpmfs.DriveIO;
import net.emustudio.plugins.device.mits88dcdd.drive.DriveCollection;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.AWTEvent;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class CompilerSaveContextTest extends AbstractSwingTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void comPayloadUsesImmutableBuildBytesAfterExportDisappears() throws IOException {
        byte[] sourceBytes = {0x3E, 0x41, (byte) 0xC9};
        Path export = temporary.newFile("hello.hex").toPath();
        ByteCode code = new ByteCode(0x0100, sourceBytes);
        CompiledProgram<ByteCode> build = new CompiledProgram<>(code, OptionalInt.of(0x0100), List.of(), Map.of(),
                SourceCodePosition.ColumnUnit.UNKNOWN, List.of(new Artifact(export, new FileType("Intel HEX", "hex"))));
        sourceBytes[0] = 0;
        Files.delete(export);

        byte[] result = CompilerSaveContext.comBytes(build);

        assertArrayEquals(new byte[]{0x3E, 0x41, (byte) 0xC9}, result);
    }

    @Test
    public void comPayloadRejectsGapsMismatchedEntryAndAddressOverflow() {
        ByteCode sparse = new ByteCode(List.of(new ByteBlock(0x0100, new byte[]{1}), new ByteBlock(0x0102, new byte[]{3})));
        ByteCode relocated = new ByteCode(0x0200, new byte[]{1});
        ByteCode oversized = new ByteCode(0x0100, new byte[0xFF01]);

        assertNull(CompilerSaveContext.comBytes(build(sparse, 0x0100)));
        assertNull(CompilerSaveContext.comBytes(build(relocated, 0x0100)));
        assertNull(CompilerSaveContext.comBytes(build(relocated, 0x0200)));
        assertNull(CompilerSaveContext.comBytes(build(oversized, 0x0100)));
    }

    @Test
    public void cancelingTheModelessWindowCompletesTheLoadAsCanceled() throws Exception {
        CpmFormat format = CpmFormat.load(CpmFormat.defaultPath()).stream()
                .filter(candidate -> candidate.id.equals("cpm2-simh")).findFirst().orElseThrow();
        Path image = temporary.getRoot().toPath().resolve("programs.dsk");
        DriveIO.format(image, format);
        GUI gui = createNiceMock(GUI.class);
        expect(gui.panel(anyString(), anyString(), anyString())).andAnswer(JPanel::new).anyTimes();
        expect(gui.button(anyString())).andAnswer(() -> new JButton((String) getCurrentArgument(0))).anyTimes();
        expect(gui.label(anyString())).andAnswer(() -> new JLabel((String) getCurrentArgument(0))).anyTimes();
        expect(gui.textField(anyString(), anyInt())).andAnswer(() -> new JTextField(getCurrentArgument(0), getCurrentArgument(1)));
        replay(gui);
        var drives = new DriveCollection(createNiceMock(Context8080.class),
                new DiskSettings(PluginSettings.UNAVAILABLE), createNiceMock(Dialogs.class));
        drives.setCpmFormat(image, format.id);
        drives.mount(0, image, false);
        var target = new CompilerSaveContext(gui, new CpmDiskFiles(drives, MachineControl.UNAVAILABLE));
        CompiledProgram<ByteCode> program = build(new ByteCode(0x0100, new byte[]{(byte) 0xC9}), 0x0100);
        AtomicReference<JDialog> window = new AtomicReference<>();
        CountDownLatch windowOpened = new CountDownLatch(1);
        AWTEventListener observeWindow = event -> {
            if (event.getID() == WindowEvent.WINDOW_OPENED && event.getSource() instanceof JDialog) {
                JDialog opened = (JDialog) event.getSource();
                if ("Save to CP/M disk".equals(opened.getTitle())) {
                    window.set(opened);
                    windowOpened.countDown();
                }
            }
        };
        Toolkit.getDefaultToolkit().addAWTEventListener(observeWindow, AWTEvent.WINDOW_EVENT_MASK);

        try {
            CompletableFuture<Void> load = CompletableFuture.runAsync(() -> target.loadProgram(program));
            assertTrue("Save window did not open", windowOpened.await(5, TimeUnit.SECONDS));
            assertFalse(onEdt(window.get()::isModal));
            assertFalse(load.isDone());

            triggerButton(findButton(window.get(), "Cancel"));

            ExecutionException canceled = assertThrows(ExecutionException.class, () -> load.get(5, TimeUnit.SECONDS));
            assertTrue(canceled.getCause() instanceof CancellationException);
        } finally {
            Toolkit.getDefaultToolkit().removeAWTEventListener(observeWindow);
            target.close();
            drives.destroy();
        }
    }

    private static CompiledProgram<ByteCode> build(ByteCode code, int entryPoint) {
        return new CompiledProgram<>(code, OptionalInt.of(entryPoint), List.of(), Map.of(),
                SourceCodePosition.ColumnUnit.UNKNOWN, List.of());
    }
}
