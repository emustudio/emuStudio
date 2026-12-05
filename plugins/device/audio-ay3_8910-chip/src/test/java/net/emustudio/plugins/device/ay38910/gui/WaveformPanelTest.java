/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ay38910.gui;

import net.emustudio.emulib.io.audio.AudioSink;
import net.emustudio.plugins.device.ay38910.Ay38910Chip;
import net.emustudio.plugins.device.ay38910.AyPortWiring;
import org.junit.Test;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WaveformPanelTest {
    @Test
    public void paintingCompletesWhileAnotherThreadHoldsTheChipLock() throws Exception {
        try (Ay38910Chip chip = new Ay38910Chip(AudioSink.NULL, Ay38910Chip.DEFAULT_SAMPLE_RATE,
                () -> 3_500, AyPortWiring.Preset.SINCLAIR.wiring)) {
            WaveformPanel panel = new WaveformPanel(chip);
            panel.setSize(320, 160);
            BufferedImage image = new BufferedImage(320, 160, BufferedImage.TYPE_INT_ARGB);
            CountDownLatch chipLocked = new CountDownLatch(1);
            CountDownLatch releaseChip = new CountDownLatch(1);
            ExecutorService workers = Executors.newFixedThreadPool(2);
            try {
                // Simulate the CPU holding the chip monitor until the test releases it.
                Future<?> lockOwner = workers.submit(() -> {
                    synchronized (chip) {
                        chipLocked.countDown();
                        releaseChip.await();
                    }
                    return null;
                });
                assertTrue("CPU worker acquired the chip monitor", chipLocked.await(2, TimeUnit.SECONDS));

                Future<?> painting = workers.submit(() -> paint(panel, image));
                painting.get(2, TimeUnit.SECONDS);

                assertFalse("Painting completed before the chip monitor was released", lockOwner.isDone());
            } finally {
                releaseChip.countDown();
                workers.shutdownNow();
                assertTrue("Both workers stopped", workers.awaitTermination(2, TimeUnit.SECONDS));
            }
        }
    }

    private static void paint(WaveformPanel panel, BufferedImage image) {
        Graphics2D graphics = image.createGraphics();
        try {
            panel.paint(graphics);
        } finally {
            graphics.dispose();
        }
    }
}
