/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugging;

import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.TextFieldWidget;
import net.emustudio.application.ui.WindowWidget;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.ui.Dialogs;
import org.junit.Test;

import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class TargetFrequencyTest {

    @Test
    public void testTargetFrequencyIsReadWithUnits() {
        assertEquals(500, TargetFrequency.parse("500"), 0);
        assertEquals(500, TargetFrequency.parse(" 500 kHz "), 0);
        assertEquals(2000, TargetFrequency.parse("2MHz"), 0);
        assertEquals(3546.895, TargetFrequency.parse("3.546895 MHz"), 0);
        assertEquals(1_500_000, TargetFrequency.parse("1.5 ghz"), 0);
        assertEquals(Double.POSITIVE_INFINITY, TargetFrequency.parse("Unlimited"), 0);
    }

    @Test
    public void testInvalidTargetFrequencyIsRejected() {
        assertThrows(NumberFormatException.class, () -> TargetFrequency.parse(""));
        assertThrows(NumberFormatException.class, () -> TargetFrequency.parse("fast"));
        assertThrows(NumberFormatException.class, () -> TargetFrequency.parse("500 Hz"));
        assertThrows(NumberFormatException.class, () -> TargetFrequency.parse("-5"));
        assertThrows(NumberFormatException.class, () -> TargetFrequency.parse("1e3"));
    }

    @Test
    public void testTargetFrequencyIsShownWithUnit() {
        assertEquals("500 kHz", TargetFrequency.format(500));
        assertEquals("2 MHz", TargetFrequency.format(2000));
        assertEquals("3.546895 MHz", TargetFrequency.format(3546.895));
        assertEquals("1.5 GHz", TargetFrequency.format(1_500_000));
        assertEquals("unlimited", TargetFrequency.format(Double.POSITIVE_INFINITY));
    }

    @Test
    public void testShownTargetFrequencyIsReadBackExactly() {
        for (double kHz : new double[]{1789.773, 5064.836, 3546.895, 0.5, 2_500_000.25}) {
            assertEquals(kHz, TargetFrequency.parse(TargetFrequency.format(kHz)), 0);
        }
        assertEquals("1.789773 MHz", TargetFrequency.format(1789.773));
    }

    @Test
    public void testRejectedFrequencyIsReportedAndTheCurrentOneIsShown() {
        CPU cpu = mock(CPU.class);
        PluginDescriptor descriptor = mock(PluginDescriptor.class);
        CPUContext context = mock(CPUContext.class);
        Dialogs dialogs = mock(Dialogs.class);
        when(cpu.getDescriptor()).thenReturn(descriptor);
        when(descriptor.getSetting(any())).thenReturn(Optional.empty());
        when(context.getTargetFrequencyKHz()).thenReturn(2000.0);
        doThrow(new IllegalArgumentException("Too fast")).when(cpu).setTargetFrequencyKHz(9000);
        WindowWidget window = new PluginWindows(Display.NONE).window("w");
        new TargetFrequency(cpu, context, dialogs).build(window);
        TextFieldWidget field = (TextFieldWidget) window.getChildren().get(0);

        for (String text : new String[]{"fast", "9 MHz"}) {
            field.userEdited(text);
            field.userEnter();
            assertEquals("2 MHz", field.getText());
        }

        verify(dialogs).showError(contains("'fast' is not a frequency"), any());
        verify(dialogs).showError(eq("Too fast"), any());
    }
}
