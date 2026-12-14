/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.altair8800.frontpanel;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import org.junit.Before;
import org.junit.Test;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import static net.emustudio.emulib.plugin.cpu.CPU.RunState.STATE_STOPPED_BREAK;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class FrontPanelTest {
    private final DeviceImpl device = new DeviceImpl(1, ApplicationApi.UNAVAILABLE, PluginSettings.UNAVAILABLE);
    private final GUI gui = createMock(GUI.class);
    private final MachineControl control = createNiceMock(MachineControl.class);
    private final Context8080 bus = createMock(Context8080.class);

    @Before
    public void setUp() {
        expect(gui.panel(anyString(), anyString(), anyString())).andAnswer(JPanel::new).anyTimes();
        expect(gui.label(anyString())).andAnswer(() -> new JLabel((String) getCurrentArgument(0))).anyTimes();
        expect(gui.button(anyString())).andAnswer(() -> new JButton((String) getCurrentArgument(0))).anyTimes();
        replay(gui);
        expect(bus.sample()).andReturn(new Context8080.Sample(0, 0, 0)).anyTimes();
        expect(control.getRunState()).andReturn(STATE_STOPPED_BREAK).anyTimes();
    }

    @Test
    public void switchesFeedTheSensePortAndPanelMemoryCommands() throws Exception {
        expect(control.runWhilePaused(anyObject(Runnable.class))).andAnswer(() -> {
            ((Runnable) getCurrentArgument(0)).run();
            return CompletableFuture.completedFuture(null);
        }).times(2);
        bus.examine(0x8101);
        expect(bus.getInstructionLocation()).andReturn(0x8101);
        bus.deposit(0x8102, 1);
        replay(control, bus);

        JPanel[] panel = new JPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            panel[0] = new FrontPanel(gui, control, bus, device).component();
            button(panel[0], "15").doClick(0);
            button(panel[0], "8").doClick(0);
            button(panel[0], "0").doClick(0);
            assertEquals(Integer.valueOf(0x81), device.readData(0xFF));
            button(panel[0], "Examine").doClick(0);
        });
        SwingUtilities.invokeAndWait(() -> button(panel[0], "Deposit next").doClick(0));
        SwingUtilities.invokeAndWait(() -> assertTrue(button(panel[0], "Deposit").isEnabled()));
        verify(control, bus);
    }

    @Test
    public void panelShowsOriginalNameplateAndLampLabels() throws Exception {
        replay(control, bus);
        SwingUtilities.invokeAndWait(() -> {
            JPanel panel = new FrontPanel(gui, control, bus, device).component();
            assertEquals(36, lampCount(panel));
            assertTrue(components(panel).filter(JLabel.class::isInstance).map(JLabel.class::cast)
                    .anyMatch(label -> label.getIcon() != null
                            && "MITS Altair 8800 Computer".equals(label.getAccessibleContext().getAccessibleName())));
        });
    }

    @Test
    public void rejectsCpuWithoutFrontPanelSupportBeforeAttachingSensePort() throws Exception {
        ContextPool pool = createMock(ContextPool.class);
        ApplicationApi api = createMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool);
        expect(pool.get(1L, Context8080.class)).andReturn(bus);
        expect(bus.isFrontPanelSupported()).andReturn(false);
        replay(api, pool, bus);

        DeviceImpl panelDevice = new DeviceImpl(1, api, PluginSettings.UNAVAILABLE);
        assertThrows(PluginInitializationException.class, panelDevice::initialize);
        verify(api, pool, bus);
    }

    private static long lampCount(JPanel panel) {
        return components(panel).filter(JLabel.class::isInstance).map(JLabel.class::cast)
                .filter(label -> label.getLabelFor() != null).count();
    }

    private static AbstractButton button(JPanel panel, String text) {
        return components(panel).filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
    }

    private static Stream<Component> components(Component component) {
        Stream<Component> children = component instanceof Container
                ? Stream.of(((Container) component).getComponents()).flatMap(FrontPanelTest::components)
                : Stream.empty();
        return Stream.concat(Stream.of(component), children);
    }
}
