/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcparallel;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PrinterPortTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void readsBackThePostProbeAndCapturesOnlyOneBytePerStrobe() throws Exception {
        var requests = new ArrayList<Integer>();
        try (var capture = new PrinterCapture(null, "378h")) {
            var port = new PrinterPort(capture, () -> requests.add(7));
            port.write(0, 0xaa);
            assertEquals(0xaa, port.read(0));
            assertEquals(0xd8, port.read(1));
            assertEquals(0, capture.size());

            port.write(0, 0x80);
            port.write(2, 0x1d);
            port.write(2, 0x1d);
            port.write(2, 0x1c);

            assertEquals(0x58, port.read(1));
            assertEquals(0x1c, port.read(2) & 0x1f);
            assertArrayEquals(new byte[]{(byte) 0x80}, capture.snapshot());
            assertEquals(List.of(), requests);

            port.advance(25, 4_773);
            assertEquals(0x18, port.read(1));
            assertEquals(List.of(7), requests);

            port.advance(50, 4_773);
            assertEquals(0xd8, port.read(1));
        }
    }

    @Test
    public void eachPortCapturesItsBytesIndependentlyAndResetPreservesThem() throws Exception {
        var mdaPath = folder.getRoot().toPath().resolve("3bc.raw");
        var primaryPath = folder.getRoot().toPath().resolve("378.raw");

        try (var mda = new PrinterCapture(mdaPath, "3BCh");
             var primary = new PrinterCapture(primaryPath, "378h")) {
            var mdaPort = new PrinterPort(mda, () -> {});
            var primaryPort = new PrinterPort(primary, () -> {});

            strobe(mdaPort, 0xff);
            strobe(primaryPort, 0x00);
            mdaPort.reset();
            strobe(mdaPort, 0x0d);

            assertArrayEquals(new byte[]{(byte) 0xff, 0x0d}, mda.snapshot());
            assertArrayEquals(new byte[]{0x00}, primary.snapshot());
        }

        assertArrayEquals(new byte[]{(byte) 0xff, 0x0d}, Files.readAllBytes(mdaPath));
        assertArrayEquals(new byte[]{0x00}, Files.readAllBytes(primaryPath));
    }

    @Test
    public void clearingOneCaptureStartsAFreshJobWithoutChangingAnotherPort() throws Exception {
        try (var primary = new PrinterCapture(null, "378h");
             var secondary = new PrinterCapture(null, "278h")) {
            var primaryPort = new PrinterPort(primary, () -> {});
            var secondaryPort = new PrinterPort(secondary, () -> {});
            strobe(primaryPort, 0x11);
            strobe(secondaryPort, 0x22);
            primaryPort.advance(100, 4_773);
            byte[] firstJob = primary.snapshot();

            assertTrue(primary.clear());
            strobe(primaryPort, 0x33);

            assertArrayEquals(new byte[]{0x11}, firstJob);
            assertArrayEquals(new byte[]{0x33}, primary.snapshot());
            assertArrayEquals(new byte[]{0x22}, secondary.snapshot());
        }
    }

    private static void strobe(PrinterPort port, int data) {
        port.write(0, data);
        port.write(2, 0x0d);
        port.write(2, 0x0c);
    }
}
