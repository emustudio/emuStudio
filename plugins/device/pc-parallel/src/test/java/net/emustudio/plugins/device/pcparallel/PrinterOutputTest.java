/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcparallel;

import org.junit.Test;

import javax.print.*;
import java.awt.image.BufferedImage;
import java.awt.print.PageFormat;
import java.awt.print.Printable;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class PrinterOutputTest {
    @Test
    public void sendsTheOriginalBytesToACompatibleQueue() throws Exception {
        byte[] rawData = {0, 13, 10, (byte) 0xf0, (byte) 0xff};
        PrintService queue = mock(PrintService.class);
        DocPrintJob job = mock(DocPrintJob.class);
        org.easymock.Capture<Doc> document = newCapture();
        expect(queue.isDocFlavorSupported(DocFlavor.BYTE_ARRAY.AUTOSENSE)).andReturn(true);
        expect(queue.createPrintJob()).andReturn(job);
        job.print(capture(document), isNull());
        replay(queue, job);

        PrinterOutput.submitRaw(queue, rawData);

        assertEquals(DocFlavor.BYTE_ARRAY.AUTOSENSE, document.getValue().getDocFlavor());
        assertArrayEquals(rawData, (byte[]) document.getValue().getPrintData());
        verify(queue, job);
    }

    @Test
    public void rejectsAnUnsupportedQueueBeforeCreatingAJob() {
        PrintService queue = mock(PrintService.class);
        expect(queue.isDocFlavorSupported(DocFlavor.BYTE_ARRAY.AUTOSENSE)).andReturn(false);
        expect(queue.getName()).andReturn("Text only");
        replay(queue);

        var error = assertThrows(PrintException.class, () -> PrinterOutput.submitRaw(queue, new byte[]{(byte) 0xe9}));

        assertTrue(error.getMessage().contains("Text only"));
        verify(queue);
    }

    @Test
    public void formFeedStartsAnotherPageWithoutAnEmptyPageAtTheEnd() throws Exception {
        Printable document = PrinterOutput.text(new byte[]{'A', '\r', '\n', 'B', '\f', 'C', '\f'});
        var graphics = new BufferedImage(600, 800, BufferedImage.TYPE_INT_ARGB).createGraphics();
        var page = new PageFormat();

        try {
            assertEquals(Printable.PAGE_EXISTS, document.print(graphics, page, 0));
            assertEquals(Printable.PAGE_EXISTS, document.print(graphics, page, 1));
            assertEquals(Printable.NO_SUCH_PAGE, document.print(graphics, page, 2));
        } finally {
            graphics.dispose();
        }
    }

    @Test
    public void screenTextKeepsLinesAndLeavesOutControlCodes() {
        byte[] bytes = {'A', '\r', '\n', 27, 'B', '\r', 'C', '\n', 'D', '\f', '\t', (byte) 0xC4, 0};

        assertEquals("A\nB\nC\nD\n\t\u2500", PrinterOutput.screenText(bytes, false));
    }
}
