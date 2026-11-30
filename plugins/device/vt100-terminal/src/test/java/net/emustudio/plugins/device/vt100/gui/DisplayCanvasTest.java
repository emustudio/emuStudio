/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100.gui;

import net.emustudio.plugins.device.vt100.api.Display;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.event.HierarchyEvent;
import java.awt.image.BufferStrategy;
import java.awt.image.BufferedImage;
import java.util.concurrent.LinkedBlockingQueue;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DisplayCanvasTest {
    @Test
    public void reopeningPaintsUnchangedDisplayWithNewBuffers() throws Exception {
        TestCanvas canvas = new TestCanvas();
        try {
            SwingUtilities.invokeAndWait(() -> canvas.setShowing(true));
            BufferStrategy first = canvas.paintedFrames.poll(5, SECONDS);
            assertNotNull(first);

            SwingUtilities.invokeAndWait(() -> {
                canvas.setShowing(false);
                assertNull(canvas.getBufferStrategy());
                canvas.setShowing(true);
            });
            BufferStrategy second = canvas.paintedFrames.poll(5, SECONDS);
            assertNotNull(second);
            assertNotSame(first, second);
        } finally {
            SwingUtilities.invokeAndWait(() -> canvas.setShowing(false));
        }
    }

    private static class TestCanvas extends DisplayCanvas {
        private final LinkedBlockingQueue<BufferStrategy> paintedFrames = new LinkedBlockingQueue<>();
        private BufferStrategy strategy;
        private boolean showing;

        TestCanvas() {
            super(Display.DUMMY);
            setBounds(0, 0, 80, 40);
        }

        void setShowing(boolean showing) {
            this.showing = showing;
            dispatchEvent(new HierarchyEvent(this, HierarchyEvent.HIERARCHY_CHANGED,
                    this, null, HierarchyEvent.SHOWING_CHANGED));
        }

        @Override
        public boolean isShowing() {
            return showing;
        }

        @Override
        public BufferStrategy getBufferStrategy() {
            return strategy;
        }

        @Override
        public void createBufferStrategy(int numBuffers) {
            BufferedImage buffer = new BufferedImage(getWidth(), getHeight(), BufferedImage.TYPE_INT_RGB);
            BufferStrategy newStrategy = createMock(BufferStrategy.class);
            expect(newStrategy.getDrawGraphics()).andAnswer(buffer::createGraphics).anyTimes();
            expect(newStrategy.contentsRestored()).andReturn(false).anyTimes();
            expect(newStrategy.contentsLost()).andReturn(false).anyTimes();
            newStrategy.show();
            expectLastCall().andAnswer(() -> {
                paintedFrames.add(newStrategy);
                return null;
            }).anyTimes();
            newStrategy.dispose();
            expectLastCall().andAnswer(() -> {
                strategy = null;
                return null;
            }).anyTimes();
            replay(newStrategy);
            strategy = newStrategy;
        }
    }
}
