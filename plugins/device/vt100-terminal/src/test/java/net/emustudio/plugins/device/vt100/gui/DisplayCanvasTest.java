/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100.gui;

import net.emustudio.plugins.device.vt100.Display;
import org.junit.After;
import org.junit.Test;

import javax.swing.*;
import java.awt.event.HierarchyEvent;
import java.awt.image.BufferStrategy;
import java.awt.image.BufferedImage;
import java.util.concurrent.LinkedBlockingQueue;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class DisplayCanvasTest {
    private final TestCanvas canvas = new TestCanvas();

    @After
    public void hideCanvas() throws Exception {
        setShowing(false);
    }

    @Test
    public void shownCanvasPaintsDisplay() throws Exception {
        setShowing(true);

        assertNotNull(canvas.paintedFrames.poll(5, SECONDS));
    }

    @Test
    public void hiddenCanvasDisposesBuffers() throws Exception {
        setShowing(true);
        canvas.paintedFrames.poll(5, SECONDS);

        setShowing(false);

        assertNull(canvas.getBufferStrategy());
    }

    @Test
    public void reshownCanvasRepaintsUnchangedDisplayIntoNewBuffers() throws Exception {
        setShowing(true);
        BufferStrategy first = canvas.paintedFrames.poll(5, SECONDS);
        setShowing(false);

        setShowing(true);
        BufferStrategy second = canvas.paintedFrames.poll(5, SECONDS);

        assertNotNull(second);
        assertNotSame(first, second);
    }

    private void setShowing(boolean showing) throws Exception {
        SwingUtilities.invokeAndWait(() -> canvas.setShowing(showing));
    }

    private static class TestCanvas extends DisplayCanvas {
        private final LinkedBlockingQueue<BufferStrategy> paintedFrames = new LinkedBlockingQueue<>();
        private BufferStrategy strategy;
        private boolean showing;

        TestCanvas() {
            super(new Display(80, 24));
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
