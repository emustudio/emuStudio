/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.cmdline;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.application.virtualcomputer.ContextPoolImpl;
import net.emustudio.emulib.application.ui.Dialogs;
import org.junit.Test;

import javax.swing.JDialog;
import javax.swing.JToggleButton;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;

public class PackagedSpectrumGuiTest extends AbstractSwingTest {
    @Test
    public void showsKempstonControlsWithOnlyTheBusConnection() throws Exception {
        Path installation = Path.of(System.getProperty("emustudio.test.installation"));
        Path workingDirectory = Path.of(System.getProperty("user.dir"));
        ConfigFiles.setBasePaths(installation, installation);
        try (ComputerConfig config = ComputerConfig.loadForAutomation(installation.resolve("config/ZxSpectrum48K.toml"))) {
            var deviceIds = config.getDevices().stream().collect(Collectors.toMap(
                    device -> device.getPluginName(), device -> device.getPluginId()));
            assertEquals(List.of(deviceIds.get("zxspectrum-bus")), config.getConnections().stream()
                    .filter(connection -> deviceIds.get("kempston-joystick").equals(connection.getFromPluginId()))
                    .map(PluginConnection::getToPluginId)
                    .collect(Collectors.toList()));
            config.getMemory().orElseThrow().getPluginSettings().remove("imageName0");

            var computer = Utils.loadComputer(new AppSettings(Config.inMemory(), false), config,
                    mock(Dialogs.class), new ContextPoolImpl(Utils.EMUSTUDIO_ID), new EmuStudioGui());
            try {
                var ula = computer.getDevices().stream()
                        .filter(device -> "ZX Spectrum ULA".equals(device.getTitle()))
                        .findFirst().orElseThrow();
                runOnEdt(() -> ula.showGUI(null));

                JDialog display = waitForWindow(JDialog.class, window -> "ZX Spectrum".equals(window.getTitle()));
                findComponent(display, JToggleButton.class, button -> "Kempston".equals(button.getText()));
                findButton(display, "Bind keys…");
            } finally {
                runOnEdt(computer::close);
            }
        } finally {
            ConfigFiles.setBasePaths(workingDirectory, workingDirectory);
        }
    }
}
