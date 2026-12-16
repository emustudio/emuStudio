/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ay38910;

import net.emustudio.emulib.plugin.PluginDescriptor;
import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.ApplicationApiImpl;
import net.emustudio.application.cmdline.Utils;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.mock;

public class SpectrumAyPortsTest extends AbstractSwingTest {
    private static final int PROGRAM_START = 0x8000;
    private static final int RESULT_START = 0x9000;
    private static final String SELECT_FIELD = "Register-select port:";
    private static final String DATA_FIELD = "Data-write port:";
    private static final String READBACK_FIELD = "Readback ports:";
    private static final String MASK_FIELD = "Address mask:";

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void defaultSinclairWiringRoutesCanonicalPortsAndAliases() throws Exception {
        Path config = copyStockMachine();
        ContextPoolImpl contexts = new ContextPoolImpl(Utils.EMUSTUDIO_ID);
        try (Machine machine = open(config, contexts)) {
            Z80PortProgram program = new Z80PortProgram();
            program.out(0xFFFD, 0);
            program.out(0xBFFD, 0x51);
            int canonicalRead = program.inToRam(0xFFFD);
            program.out(0xC001, 0);
            program.out(0x8001, 0x79);
            int unclaimedRead = program.inToRam(0x3FFD);
            int aliasRead = program.inToRam(0xC001);

            MemoryContext<Byte> memory = program.run(machine);

            assertEquals("Canonical register read", 0x51, readByte(memory, canonicalRead));
            assertEquals("Unclaimed odd port sees the idle floating bus", 0xFF, readByte(memory, unclaimedRead));
            assertEquals("Alias reads the value written through the data alias", 0x79, readByte(memory, aliasRead));
        }
    }

    @Test
    public void evenAyAliasesShareTheBusWithTheUla() throws Exception {
        Path config = copyStockMachine();
        ContextPoolImpl contexts = new ContextPoolImpl(Utils.EMUSTUDIO_ID);
        try (Machine machine = open(config, contexts)) {
            // The even aliases select and write an AY register on a bus shared with the ULA.
            Z80PortProgram program = new Z80PortProgram();
            program.out(0xC000, 0);
            program.out(0x8000, 0xE5);
            int ayOnlyRead = program.inToRam(0xC001);
            int sharedRead = program.inToRam(0xC000);
            int ulaOnlyRead = program.inToRam(0xC002);

            MemoryContext<Byte> memory = program.run(machine);

            assertEquals("AY alias exposes the full register byte", 0xE5, readByte(memory, ayOnlyRead));
            assertEquals("Both devices drive the even AY alias", 0xA5, readByte(memory, sharedRead));
            assertEquals("The even port outside the AY decoder still reads the ULA", 0xBF, readByte(memory, ulaOnlyRead));
        }
    }

    @Test
    public void savingTheAmstradPresetAllowsDataPortReadbackOnReopen() throws Exception {
        Path config = copyStockMachine();
        ContextPoolImpl initialContexts = new ContextPoolImpl(Utils.EMUSTUDIO_ID);
        try (Machine machine = open(config, initialContexts)) {
            // The virtual computer opens with the Sinclair default.
            JDialog dialog = openAySettings(machine);
            JComboBox<?> presets = findComponent(dialog, JComboBox.class, box -> true);
            assertEquals(AyPortWiring.Preset.SINCLAIR, onEdt(presets::getSelectedItem));
            assertEquals("0xC002", fieldText(dialog, MASK_FIELD));

            runOnEdt(() -> presets.setSelectedItem(AyPortWiring.Preset.AMSTRAD));
            triggerButton(findButton(dialog, "Load"));

            assertEquals("0xFFFD", fieldText(dialog, SELECT_FIELD));
            assertEquals("0xBFFD", fieldText(dialog, DATA_FIELD));
            assertEquals("0xFFFD, 0xBFFD", fieldText(dialog, READBACK_FIELD));
            assertEquals("0xC002", fieldText(dialog, MASK_FIELD));

            triggerButton(findButton(dialog, "Save"));
        }

        // Reopening applies the saved preset, including its extra readback port.
        ContextPoolImpl reopenedContexts = new ContextPoolImpl(Utils.EMUSTUDIO_ID);
        try (Machine machine = open(config, reopenedContexts)) {
            Z80PortProgram program = new Z80PortProgram();
            program.out(0xC001, 1);
            program.out(0x8001, 0xF6);
            int selectPortRead = program.inToRam(0xC001);
            int dataPortRead = program.inToRam(0x8001);

            MemoryContext<Byte> memory = program.run(machine);
            JDialog dialog = openAySettings(machine);
            JComboBox<?> presets = findComponent(dialog, JComboBox.class, box -> true);

            assertEquals("Register 1 keeps the low four bits", 0x06, readByte(memory, selectPortRead));
            assertEquals("Amstrad also reads back through the data port", 0x06, readByte(memory, dataPortRead));
            assertEquals("0xC002", fieldText(dialog, MASK_FIELD));
            assertEquals(AyPortWiring.Preset.AMSTRAD, onEdt(presets::getSelectedItem));
            dismissWithEscape(dialog);
        }
    }

    @Test
    public void savingCustomAddressesRestoresTheFieldsAndRoutesTheirAliasesOnReopen() throws Exception {
        Path config = copyStockMachine();
        ContextPoolImpl initialContexts = new ContextPoolImpl(Utils.EMUSTUDIO_ID);
        try (Machine machine = open(config, initialContexts)) {
            // Enter mixed hexadecimal formats and two readback ports before saving.
            JDialog dialog = openAySettings(machine);
            setText(field(dialog, SELECT_FIELD), "c101");
            setText(field(dialog, DATA_FIELD), "0x8103");
            setText(field(dialog, READBACK_FIELD), "D105, 0Xd107");
            setText(field(dialog, MASK_FIELD), "FFF7");

            triggerButton(findButton(dialog, "Save"));
        }

        // The reopened dialog displays the saved custom wiring without selecting a preset.
        ContextPoolImpl reopenedContexts = new ContextPoolImpl(Utils.EMUSTUDIO_ID);
        try (Machine machine = open(config, reopenedContexts)) {
            JDialog dialog = openAySettings(machine);
            JComboBox<?> presets = findComponent(dialog, JComboBox.class, box -> true);

            assertEquals("0xC101", fieldText(dialog, SELECT_FIELD));
            assertEquals("0x8103", fieldText(dialog, DATA_FIELD));
            assertEquals("0xD105, 0xD107", fieldText(dialog, READBACK_FIELD));
            assertEquals("0xFFF7", fieldText(dialog, MASK_FIELD));
            assertNull(onEdt(presets::getSelectedItem));

            dismissWithEscape(dialog);

            assertFalse("Escape closes AY settings", onEdt(dialog::isDisplayable));

            // Bit 3 is outside the mask, so every custom port also responds at its alias.
            Z80PortProgram program = new Z80PortProgram();
            program.out(0xC109, 1);
            program.out(0x810B, 0xF3);
            int firstCustomRead = program.inToRam(0xD10D);
            int secondCustomRead = program.inToRam(0xD10F);
            int formerSinclairRead = program.inToRam(0xC001);

            MemoryContext<Byte> memory = program.run(machine);

            assertEquals("Alias of the first custom readback port", 0x03, readByte(memory, firstCustomRead));
            assertEquals("Alias of the second custom readback port", 0x03, readByte(memory, secondCustomRead));
            assertEquals("Former Sinclair alias sees the idle floating bus", 0xFF, readByte(memory, formerSinclairRead));
        }
    }

    private void dismissWithEscape(JDialog dialog) {
        runOnEdt(() -> {
            JRootPane root = dialog.getRootPane();
            Object close = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                    .get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
            root.getActionMap().get(close).actionPerformed(new ActionEvent(root, ActionEvent.ACTION_PERFORMED, ""));
        });
    }

    private static int readByte(MemoryContext<Byte> memory, int address) {
        return memory.read(address) & 0xFF;
    }

    private Path copyStockMachine() throws Exception {
        Path copy = folder.getRoot().toPath().resolve("Spectrum.toml");
        Files.copy(Path.of("config", "ZxSpectrum48K.toml"), copy);
        try (ComputerConfig config = ComputerConfig.load(copy)) {
            Path rom = folder.getRoot().toPath().resolve("test.rom");
            Files.write(rom, new byte[16384]);
            config.getDevices().stream().filter(device -> "zxspectrum-bus.jar".equals(device.getPluginFile()))
                    .findFirst().orElseThrow().getPluginSettings().set("rom0FileName", rom.toString());
            config.getConfig().save();
        }
        return copy;
    }

    private Machine open(Path config, ContextPoolImpl contexts) throws Exception {
        ApplicationApiImpl api = new ApplicationApiImpl(contexts, mock(Dialogs.class), new EmuStudioGui());
        VirtualComputer computer = Utils.loadComputer(new AppSettings(Config.inMemory(), false),
                ComputerConfig.load(config), api, contexts);
        try {
            return new Machine(computer, Utils.startEmulation(computer, contexts, api));
        } catch (Exception | Error failure) {
            computer.close();
            throw failure;
        }
    }

    private JDialog openAySettings(Machine machine) {
        VirtualComputer computer = machine.computer;
        Device ay = computer.getDevices().stream().filter(device -> computer.getPluginDescriptor(device)
                .map(PluginDescriptor::title).filter("AY-3-8910"::equals).isPresent())
                .findFirst().orElseThrow();
        SwingUtilities.invokeLater(() -> ay.showSettings(null));
        return waitForWindow(JDialog.class, window -> window.getTitle().equals("AY-3-8910 Settings"));
    }

    private JTextField field(JDialog dialog, String label) {
        return onEdt(() -> (JTextField) findLabel(dialog, label).getLabelFor());
    }

    private String fieldText(JDialog dialog, String label) {
        return onEdt(() -> field(dialog, label).getText());
    }

    private static class Z80PortProgram {
        private final ByteArrayOutputStream code = new ByteArrayOutputStream();
        private int nextResult = RESULT_START;

        void out(int port, int data) {
            emit(0x01, port, port >>> 8); // LD BC,port
            emit(0x3E, data);              // LD A,data
            emit(0xED, 0x79);             // OUT (C),A
        }

        int inToRam(int port) {
            int readbackAddress = nextResult++;
            emit(0x01, port, port >>> 8);                       // LD BC,port
            emit(0xED, 0x78);                                   // IN A,(C)
            emit(0x32, readbackAddress, readbackAddress >>> 8); // LD (result),A
            return readbackAddress;
        }

        private void emit(int... bytes) {
            for (int value : bytes) {
                code.write(value);
            }
        }

        @SuppressWarnings("unchecked")
        MemoryContext<Byte> run(Machine machine) throws Exception {
            emit(0x76); // HALT
            EmulationController execution = machine.emulation;
            execution.reset(PROGRAM_START).get(5, TimeUnit.SECONDS);
            MemoryContext<Byte> memory = (MemoryContext<Byte>) execution.getInspectionMemory().orElseThrow();
            byte[] program = code.toByteArray();
            for (int i = 0; i < program.length; i++) {
                memory.write(PROGRAM_START + i, program[i]);
            }
            execution.start().get(5, TimeUnit.SECONDS);
            assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, execution.runCompletion().get(5, TimeUnit.SECONDS));
            return memory;
        }
    }

    private static final class Machine implements AutoCloseable {
        private final VirtualComputer computer;
        private final EmulationController emulation;

        private Machine(VirtualComputer computer, EmulationController emulation) {
            this.computer = computer;
            this.emulation = emulation;
        }

        @Override
        public void close() {
            emulation.close();
            computer.close();
        }
    }
}
