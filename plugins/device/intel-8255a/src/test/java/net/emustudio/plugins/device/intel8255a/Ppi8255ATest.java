/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.intel8255a;

import org.junit.Test;

import static net.emustudio.plugins.device.intel8255a.Ppi8255A.CONTROL;
import static net.emustudio.plugins.device.intel8255a.Ppi8255A.PORT_A;
import static net.emustudio.plugins.device.intel8255a.Ppi8255A.PORT_B;
import static net.emustudio.plugins.device.intel8255a.Ppi8255A.PORT_C;
import static org.junit.Assert.assertEquals;

public class Ppi8255ATest {
    private final Ppi8255A ppi = new Ppi8255A();

    @Test
    public void resetLeavesAllPortsReadingExternalPins() {
        ppi.write(CONTROL, 0x80);
        ppi.write(PORT_A, 0x12);
        ppi.write(PORT_B, 0x34);
        ppi.write(PORT_C, 0x56);
        ppi.setInputPins(PORT_A, 0x78);
        ppi.setInputPins(PORT_B, 0x9a);
        ppi.setInputPins(PORT_C, 0xbc);

        ppi.reset();

        assertEquals(0x9b, ppi.controlWord());
        assertEquals(0xff, ppi.read(CONTROL));
        assertEquals(0x78, ppi.read(PORT_A));
        assertEquals(0x9a, ppi.read(PORT_B));
        assertEquals(0xbc, ppi.read(PORT_C));
        assertEquals(0, ppi.outputMask(PORT_A));
        assertEquals(0, ppi.outputMask(PORT_B));
        assertEquals(0, ppi.outputMask(PORT_C));

        ppi.write(CONTROL, 0x80);
        assertEquals(0, ppi.read(PORT_A));
        assertEquals(0, ppi.read(PORT_B));
        assertEquals(0, ppi.read(PORT_C));
    }

    @Test
    public void modeZeroCombinesSeparatePortCNibblesAndChangesOneOutputAtATime() {
        ppi.setInputPins(PORT_C, 0xe3);
        ppi.write(CONTROL, 0x88);
        ppi.write(PORT_A, 0xab);
        ppi.write(PORT_B, 0x12);
        ppi.write(PORT_C, 0x5c);

        assertEquals(0xab, ppi.read(PORT_A));
        assertEquals(0x12, ppi.outputPins(PORT_B));
        assertEquals(0xec, ppi.read(PORT_C));
        assertEquals(0x0f, ppi.outputMask(PORT_C));

        ppi.write(CONTROL, 0x01); // Set PC0.
        ppi.write(CONTROL, 0x06); // Reset PC3.
        ppi.write(CONTROL, 0x0e); // PC7 is an input.
        assertEquals(0xe5, ppi.read(PORT_C));
        assertEquals(0x05, ppi.outputPins(PORT_C));
        assertEquals(0x88, ppi.controlWord());

        ppi.write(CONTROL, 0x81);
        ppi.write(PORT_C, 0x5c);
        assertEquals(0x53, ppi.read(PORT_C));
        assertEquals(0xf0, ppi.outputMask(PORT_C));
        assertEquals(0, ppi.read(PORT_A));
        assertEquals(0, ppi.read(PORT_B));
    }

    @Test
    public void modeOneLatchesPortAOnStrobeAndAcknowledgesPortBOutput() {
        ppi.write(CONTROL, 0xb4);
        ppi.write(CONTROL, 0x09); // Enable A input interrupt.
        ppi.write(CONTROL, 0x05); // Enable B output interrupt.
        ppi.write(PORT_B, 0x37);
        assertEquals(0x37, ppi.outputPins(PORT_B));
        assertEquals(0x00, ppi.outputPins(PORT_C));

        ppi.setInputPins(PORT_A, 0x21);
        ppi.setInputPins(PORT_C, 0xef); // STB A falls.
        assertEquals(0x20, ppi.outputPins(PORT_C));
        ppi.setInputPins(PORT_A, 0x42);
        ppi.setInputPins(PORT_C, 0xff); // STB A rises.
        ppi.setInputPins(PORT_A, 0x63);
        assertEquals(0x28, ppi.outputPins(PORT_C));
        assertEquals(0x3c, ppi.read(PORT_C)); // INTE flags, rather than STB/ACK levels.

        ppi.setInputPins(PORT_C, 0xfb); // ACK B falls.
        assertEquals(0x2a, ppi.outputPins(PORT_C));
        ppi.setInputPins(PORT_C, 0xff); // ACK B rises.
        assertEquals(0x2b, ppi.outputPins(PORT_C));

        Ppi8255A.Snapshot status = ppi.snapshot();
        assertEquals(0x42, status.portA);
        assertEquals(0x3f, status.portC);
        assertEquals(0x2b, ppi.outputPins(PORT_C));
        assertEquals(0x42, ppi.read(PORT_A));
        assertEquals(0x03, ppi.outputPins(PORT_C));
        ppi.write(CONTROL, 0x04); // Disable B output interrupt.
        assertEquals(0x02, ppi.outputPins(PORT_C));
    }

    @Test
    public void modeOnePlacesPortAOutputAndPortBInputOnTheirOwnHandshakePins() {
        ppi.write(CONTROL, 0xa6);
        ppi.write(CONTROL, 0x0d); // Enable A output interrupt.
        ppi.write(CONTROL, 0x05); // Enable B input interrupt.
        ppi.write(PORT_A, 0x5a);
        ppi.write(PORT_C, 0xff);
        assertEquals(0, ppi.outputPins(PORT_C));
        ppi.write(CONTROL, 0x09); // Set free PC4.
        ppi.write(CONTROL, 0x0b); // Set free PC5.
        assertEquals(0xbb, ppi.outputMask(PORT_C));

        ppi.setInputPins(PORT_B, 0x69);
        ppi.setInputPins(PORT_C, 0xbb); // ACK A and STB B fall together.
        assertEquals(0xb2, ppi.outputPins(PORT_C));
        ppi.setInputPins(PORT_C, 0xff);
        assertEquals(0xbb, ppi.outputPins(PORT_C));
        assertEquals(0xff, ppi.read(PORT_C));
        assertEquals(0x69, ppi.read(PORT_B));
        assertEquals(0xb8, ppi.outputPins(PORT_C));
        assertEquals(0x5a, ppi.read(PORT_A));
    }

    @Test
    public void modeTwoDrivesPortAOnlyDuringAckAndKeepsBothInterruptSourcesIndependent() {
        ppi.write(CONTROL, 0xe0); // Either value of group A's low mode bit selects Mode 2.
        ppi.write(CONTROL, 0x09); // Enable input interrupt.
        ppi.write(PORT_A, 0x95);
        ppi.write(PORT_C, 0x05); // Group B is still Mode 0.
        assertEquals(0, ppi.outputMask(PORT_A));

        ppi.setInputPins(PORT_A, 0xc3);
        ppi.setInputPins(PORT_C, 0xef);
        ppi.setInputPins(PORT_C, 0xff);
        assertEquals(0x3d, ppi.read(PORT_C));

        ppi.setInputPins(PORT_C, 0xbf); // ACK A is active.
        assertEquals(0xff, ppi.outputMask(PORT_A));
        assertEquals(0x95, ppi.outputPins(PORT_A));
        ppi.write(CONTROL, 0x0d); // Enable output interrupt.
        ppi.setInputPins(PORT_C, 0xff);
        assertEquals(0, ppi.outputMask(PORT_A));
        assertEquals(0xfd, ppi.read(PORT_C));

        assertEquals(0xc3, ppi.read(PORT_A));
        assertEquals(0xdd, ppi.read(PORT_C)); // Output interrupt remains pending.
        ppi.write(PORT_A, 0x57);
        assertEquals(0x55, ppi.read(PORT_C));
    }

    @Test
    public void modeSetClearsInterruptEnablesAndReleasesHandshakePins() {
        ppi.write(CONTROL, 0xb6);
        ppi.write(CONTROL, 0x09);
        ppi.write(CONTROL, 0x05);
        ppi.setInputPins(PORT_A, 0x12);
        ppi.setInputPins(PORT_B, 0x34);
        ppi.setInputPins(PORT_C, 0xeb);
        ppi.setInputPins(PORT_C, 0xff);
        assertEquals(0x3f, ppi.read(PORT_C));

        ppi.write(CONTROL, 0xb6);
        assertEquals(0, ppi.read(PORT_C));
        assertEquals(0x12, ppi.read(PORT_A));
        assertEquals(0, ppi.read(PORT_B));

        ppi.write(CONTROL, 0x9b);
        assertEquals(0, ppi.outputMask(PORT_C));
        assertEquals(0xff, ppi.read(PORT_C));
    }

    @Test
    public void modeZeroGroupAControlsPc3WhenGroupBUsesItsHandshakePins() {
        ppi.setInputPins(PORT_C, 0);
        ppi.write(CONTROL, 0x85);
        ppi.write(PORT_C, 0xf8);
        assertEquals(0xfa, ppi.outputPins(PORT_C)); // Free outputs plus OBF B high.
        assertEquals(0xfb, ppi.outputMask(PORT_C));

        ppi.write(CONTROL, 0x8c);
        ppi.write(PORT_C, 0xf8);
        assertEquals(0x03, ppi.outputMask(PORT_C));
    }
}
