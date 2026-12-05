/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcpic;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class Pic8259Test {
    private static final int COMMAND = 0;
    private static final int DATA = 1;

    private static final int READ_REQUESTS = 0x0a;
    private static final int READ_IN_SERVICE = 0x0b;
    private static final int POLL = 0x0c;
    private static final int NON_SPECIFIC_EOI = 0x20;
    private static final int ICW4_8086_MANUAL_EOI = 0x01;
    private static final int ICW4_8086_AUTOMATIC_EOI = 0x03;

    @Test
    public void resetRestoresDefaultMaskVectorPriorityAndAcknowledgmentMode() {
        Pic8259 pic = new Pic8259();
        initializeSinglePic(pic, 0x20, ICW4_8086_AUTOMATIC_EOI);
        pic.writeData(COMMAND, 0x80); // Rotate on automatic EOI.
        pic.raise(2);
        pic.acknowledge(); // Move IRQ3 to highest priority.
        pic.writeData(DATA, 0x08);
        pic.raise(3);
        pic.writeData(COMMAND, POLL | 0x03); // Arm a poll and select the in-service register.

        pic.reset();
        pic.raise(1);
        pic.raise(4);
        int requests = pic.readData(COMMAND);
        int vector = pic.acknowledge();
        int nextVector = pic.acknowledge();

        assertEquals("Reset clears the mask", 0, pic.readData(DATA).intValue());
        assertEquals("Status shows only the IRQ1 and IRQ4 requests raised after reset", 0x12, requests);
        assertEquals("IRQ1 wins at the default vector base and priority", 0x09, vector);
        assertEquals("IRQ4 waits for an end-of-interrupt command", -1, nextVector);
    }

    @Test
    public void resetCancelsAnUnfinishedInitializationSequence() {
        Pic8259 pic = new Pic8259();
        pic.writeData(COMMAND, 0x13); // The controller is waiting for ICW2.

        pic.reset();
        pic.writeData(DATA, 0x02); // Mask IRQ1 with the first data write after reset.
        pic.raise(1);
        pic.raise(3);
        int vector = pic.acknowledge();

        assertEquals(0x02, pic.readData(DATA).intValue());
        assertEquals("IRQ3 uses the reset vector base", 0x0b, vector);
    }

    @Test
    public void singleControllerWithoutIcw4AcceptsTheMaskAfterTheVectorBase() {
        Pic8259 pic = new Pic8259();

        pic.writeData(COMMAND, 0x12); // Single controller, no ICW4.
        pic.writeData(DATA, 0xff); // ICW2 uses only the top five bits.
        pic.writeData(DATA, 0x01); // Mask IRQ0.
        pic.raise(0);
        pic.raise(7);
        int vector = pic.acknowledge();

        assertEquals(0x01, pic.readData(DATA).intValue());
        assertEquals("IRQ7 uses the top vector of the aligned F8h base", 0xff, vector);
    }

    @Test
    public void cascadedInitializationWithoutIcw4AcceptsTheMaskAfterIcw3() {
        Pic8259 pic = new Pic8259();

        pic.writeData(COMMAND, 0x10); // Cascaded initialization sequence, no ICW4.
        pic.writeData(DATA, 0x30); // ICW2: vector base.
        pic.writeData(DATA, 0x04); // ICW3: slave connected to IRQ2.
        int maskAfterIcw3 = pic.readData(DATA);
        pic.writeData(DATA, 0x02); // Mask IRQ1.
        pic.raise(1);
        pic.raise(4);
        int vector = pic.acknowledge();

        assertEquals("ICW3 does not set the interrupt mask", 0, maskAfterIcw3);
        assertEquals(0x02, pic.readData(DATA).intValue());
        assertEquals(0x34, vector);
    }

    @Test
    public void cascadedInitializationUsesIcw4ToEnableAutomaticEoi() {
        Pic8259 pic = new Pic8259();

        pic.writeData(COMMAND, 0x11); // Cascaded initialization sequence, ICW4 required.
        pic.writeData(DATA, 0x30); // ICW2: vector base.
        pic.writeData(DATA, 0x04); // ICW3: slave connected to IRQ2.
        pic.writeData(DATA, 0x03); // ICW4: 8086 mode with automatic EOI.
        pic.writeData(DATA, 0x02); // Mask IRQ1.
        pic.raise(1);
        pic.raise(3);
        pic.raise(5);
        int firstVector = pic.acknowledge();
        int secondVector = pic.acknowledge();

        assertEquals(0x02, pic.readData(DATA).intValue());
        assertEquals("Masked IRQ1 is skipped", 0x33, firstVector);
        assertEquals("IRQ5 can follow IRQ3 without an EOI", 0x35, secondVector);
    }

    @Test
    public void startingInitializationClearsPendingAndInServiceInterruptsAndTheMask() {
        Pic8259 pic = new Pic8259();
        pic.reset();
        pic.raise(2);
        pic.acknowledge(); // Put IRQ2 in service before reinitializing.
        pic.writeData(DATA, 0x80);
        pic.raise(7);

        pic.writeData(COMMAND, 0x13); // Start a fresh single-controller initialization with ICW4.
        int requests = pic.readData(COMMAND);
        pic.writeData(COMMAND, READ_IN_SERVICE);
        int inService = pic.readData(COMMAND);

        assertEquals(0, requests);
        assertEquals(0, inService);
        assertEquals(0, pic.readData(DATA).intValue());
        assertEquals(-1, pic.acknowledge());
    }

    @Test
    public void maskedRequestStaysLatchedUntilTheGuestUnmasksIt() {
        Pic8259 pic = new Pic8259();
        pic.reset();
        pic.writeData(DATA, 0x80);

        pic.raise(7);
        int vectorWhileMasked = pic.acknowledge();

        assertEquals(-1, vectorWhileMasked);
        assertEquals("IRQ7 is visible in the request register while masked", 0x80, pic.readData(COMMAND).intValue());

        // The guest unmasks the pending request without a new edge on IRQ7.
        pic.writeData(DATA, 0x00);
        int vectorAfterUnmasking = pic.acknowledge();

        assertEquals(0x0f, vectorAfterUnmasking);
        assertEquals(0, pic.readData(COMMAND).intValue());
    }

    @Test
    public void repeatedEdgesBeforeAcknowledgmentLatchOneRequest() {
        Pic8259 pic = new Pic8259();
        // Automatic EOI leaves no in-service IRQ to block a duplicate request.
        initializeSinglePic(pic, 0x20, ICW4_8086_AUTOMATIC_EOI);
        pic.raise(4);
        pic.raise(4);

        int firstVector = pic.acknowledge();
        int secondVector = pic.acknowledge();

        assertEquals(0x24, firstVector);
        assertEquals(-1, secondVector);
    }

    @Test
    public void edgeArrivingDuringServiceWaitsForEoiOnTheSameLine() {
        Pic8259 pic = new Pic8259();
        pic.reset();
        pic.raise(4);
        pic.acknowledge(); // Start handling the first IRQ4 edge.

        pic.raise(4);
        int vectorDuringService = pic.acknowledge();

        assertEquals(-1, vectorDuringService);
        assertEquals("The new IRQ4 edge is pending", 0x10, pic.readData(COMMAND).intValue());

        // The second IRQ4 can run once the handler ends the first service.
        pic.writeData(COMMAND, NON_SPECIFIC_EOI);
        int nextVector = pic.acknowledge();

        assertEquals(0x0c, nextVector);
        assertEquals(0, pic.readData(COMMAND).intValue());
    }

    @Test
    public void fixedPriorityAllowsHigherIrqToPreemptAndReleasesNestedServiceInOrder() {
        Pic8259 pic = new Pic8259();
        initializeSinglePic(pic, 0x20, ICW4_8086_MANUAL_EOI);
        pic.raise(6);
        pic.raise(3);

        // IRQ3 wins even though IRQ6 arrived first. IRQ6 waits while IRQ3 is active.
        int initialVector = pic.acknowledge();
        int vectorDuringIrq3 = pic.acknowledge();

        assertEquals(0x23, initialVector);
        assertEquals(-1, vectorDuringIrq3);

        // A higher-priority IRQ1 can interrupt the IRQ3 handler.
        pic.raise(1);
        int nestedVector = pic.acknowledge();
        pic.writeData(COMMAND, READ_IN_SERVICE);
        int nestedService = pic.readData(COMMAND);

        assertEquals(0x21, nestedVector);
        assertEquals("IRQ1 and IRQ3 are in service", 0x0a, nestedService);

        // The nested handler ends first. IRQ3 still blocks the pending IRQ6.
        pic.writeData(COMMAND, NON_SPECIFIC_EOI);
        int remainingService = pic.readData(COMMAND);
        int vectorAfterNestedEoi = pic.acknowledge();

        assertEquals("IRQ3 is still in service", 0x08, remainingService);
        assertEquals(-1, vectorAfterNestedEoi);

        // Ending IRQ3 service releases the waiting IRQ6.
        pic.writeData(COMMAND, NON_SPECIFIC_EOI);
        int finalVector = pic.acknowledge();

        assertEquals(0x26, finalVector);
        assertEquals("Only IRQ6 is in service", 0x40, pic.readData(COMMAND).intValue());
    }

    @Test
    public void specificEoiClearsTheNamedIrqAndLeavesTheNestedHandlerActive() {
        Pic8259 pic = new Pic8259();
        pic.reset();
        pic.raise(5);
        pic.acknowledge(); // Start IRQ5 service before letting IRQ2 preempt it.
        pic.raise(2);
        pic.acknowledge();
        pic.writeData(COMMAND, READ_IN_SERVICE);

        pic.writeData(COMMAND, 0x65); // Specific EOI for IRQ5 while IRQ2 is also in service.
        int remainingService = pic.readData(COMMAND);

        assertEquals("IRQ2 is still in service", 0x04, remainingService);
    }

    @Test
    public void commandReadsSwitchBetweenPendingAndInServiceBits() {
        Pic8259 pic = new Pic8259();
        pic.reset();
        pic.raise(2);
        pic.acknowledge(); // IRQ2 is in service when the lower-priority IRQ6 arrives.
        pic.writeData(DATA, 0x80);
        pic.raise(6);

        int defaultStatus = pic.readData(COMMAND);
        pic.writeData(COMMAND, READ_IN_SERVICE);
        int service = pic.readData(COMMAND);
        int mask = pic.readData(DATA);
        int serviceAfterMaskRead = pic.readData(COMMAND);
        pic.writeData(COMMAND, READ_REQUESTS);
        int requests = pic.readData(COMMAND);

        assertEquals("Status defaults to the request register", 0x40, defaultStatus);
        assertEquals("IRQ2 is in service", 0x04, service);
        assertEquals(0x80, mask);
        assertEquals("A data-port read leaves the status selection in place", 0x04, serviceAfterMaskRead);
        assertEquals("IRQ6 is still pending", 0x40, requests);
    }

    @Test
    public void pollAcknowledgesOneIrqAndThenReturnsToTheSelectedStatusRegister() {
        Pic8259 pic = new Pic8259();
        initializeSinglePic(pic, 0x30, ICW4_8086_MANUAL_EOI);
        pic.writeData(DATA, 0x01);
        pic.raise(0);
        pic.raise(5);
        pic.writeData(COMMAND, READ_IN_SERVICE);

        pic.writeData(COMMAND, POLL);
        int mask = pic.readData(DATA);
        int pollResult = pic.readData(COMMAND);
        int statusAfterPoll = pic.readData(COMMAND);
        pic.writeData(COMMAND, READ_REQUESTS);
        int remainingRequests = pic.readData(COMMAND);

        assertEquals("Reading the mask leaves the poll armed", 0x01, mask);
        assertEquals("Poll reports the unmasked IRQ number with the valid bit set", 0x85, pollResult);
        assertEquals("IRQ5 entered service and the next read returns the in-service register", 0x20, statusAfterPoll);
        assertEquals("Only masked IRQ0 remains pending", 0x01, remainingRequests);
    }

    @Test
    public void pollReturnsZeroWhenInServicePriorityBlocksThePendingIrq() {
        Pic8259 pic = new Pic8259();
        pic.reset();
        pic.raise(1);
        pic.acknowledge(); // Keep IRQ1 in service so that it blocks IRQ3.
        pic.raise(3);

        pic.writeData(COMMAND, POLL);
        int pollResult = pic.readData(COMMAND);
        int requestsAfterPoll = pic.readData(COMMAND);

        assertEquals(0, pollResult);
        assertEquals("Blocked IRQ3 remains pending and poll mode is consumed", 0x08, requestsAfterPoll);
    }

    @Test
    public void rotateOnNonSpecificEoiLowersThePriorityOfTheCompletedIrq() {
        Pic8259 pic = new Pic8259();
        pic.reset();
        pic.raise(2);
        pic.acknowledge(); // Put IRQ2 in service before queuing IRQ1 and IRQ3.
        pic.raise(1);
        pic.raise(3);
        pic.writeData(COMMAND, READ_IN_SERVICE);

        pic.writeData(COMMAND, 0xa0); // Rotate on non-specific EOI.
        int nextVector = pic.acknowledge();
        int service = pic.readData(COMMAND);

        assertEquals("IRQ3 now has higher priority than IRQ1", 0x0b, nextVector);
        assertEquals("IRQ2 has left service", 0x08, service);
    }

    @Test
    public void rotateOnNonSpecificEoiWithoutAnActiveIrqPreservesRequestsAndPriority() {
        Pic8259 pic = new Pic8259();
        pic.reset();
        pic.writeData(COMMAND, 0xc3); // Make IRQ3 lowest priority so IRQ5 comes before IRQ0.
        pic.raise(0);
        pic.raise(5);

        pic.writeData(COMMAND, 0xa0); // Rotate on non-specific EOI with no IRQ in service.
        int requests = pic.readData(COMMAND);
        int nextVector = pic.acknowledge();

        assertEquals("IRQ0 and IRQ5 are still pending after the EOI", 0x21, requests);
        assertEquals("IRQ5 still leads IRQ0 in the rotated order", 0x0d, nextVector);
    }

    @Test
    public void rotateOnSpecificEoiUsesTheNamedIrqToSetPriority() {
        Pic8259 pic = new Pic8259();
        pic.reset();
        pic.raise(3);
        pic.acknowledge(); // Start IRQ3 service before letting IRQ1 preempt it.
        pic.raise(1);
        pic.acknowledge();
        pic.raise(4);
        pic.writeData(COMMAND, READ_IN_SERVICE);

        pic.writeData(COMMAND, 0xe3); // Rotate on specific EOI for IRQ3.
        int nextVector = pic.acknowledge();
        int service = pic.readData(COMMAND);

        assertEquals("IRQ4 can now preempt IRQ1", 0x0c, nextVector);
        assertEquals("IRQ1 and IRQ4 are in service", 0x12, service);
    }

    @Test
    public void settingLowestPriorityOrdersIrqsAcrossTheWrapFromSevenToZero() {
        Pic8259 pic = new Pic8259();
        pic.reset();
        pic.writeData(COMMAND, 0xc5); // Make IRQ5 lowest priority. IRQ6 and IRQ7 precede IRQ0.
        pic.raise(0);
        pic.raise(7);

        int firstVector = pic.acknowledge();
        int vectorDuringIrq7 = pic.acknowledge();

        assertEquals(0x0f, firstVector);
        assertEquals("IRQ0 is behind the active IRQ7 in the rotated order", -1, vectorDuringIrq7);

        // Once IRQ7 completes, IRQ0 is next in the rotated order.
        pic.writeData(COMMAND, NON_SPECIFIC_EOI);
        int nextVector = pic.acknowledge();

        assertEquals(0x08, nextVector);
    }

    @Test
    public void automaticEoiLeavesNoIrqInServiceAndKeepsFixedPriorityByDefault() {
        Pic8259 pic = new Pic8259();
        initializeSinglePic(pic, 0x20, ICW4_8086_AUTOMATIC_EOI);
        pic.raise(1);
        pic.raise(5);
        pic.writeData(COMMAND, READ_IN_SERVICE);

        int firstVector = pic.acknowledge();
        pic.raise(1);
        int repeatedVector = pic.acknowledge();
        int lowerPriorityVector = pic.acknowledge();

        assertEquals(0x21, firstVector);
        assertEquals("A fresh IRQ1 edge still has priority over IRQ5", 0x21, repeatedVector);
        assertEquals("IRQ5 can run without a manual EOI for IRQ1", 0x25, lowerPriorityVector);
        assertEquals(0, pic.readData(COMMAND).intValue());
    }

    @Test
    public void automaticEoiRotationGivesAnotherPendingLinePriorityOverARepeatedEdge() {
        Pic8259 pic = new Pic8259();
        initializeSinglePic(pic, 0x20, ICW4_8086_AUTOMATIC_EOI);
        pic.writeData(COMMAND, 0x80); // Enable rotation on automatic EOI.
        pic.raise(0);
        pic.raise(1);
        pic.acknowledge(); // Service IRQ0 once to move IRQ1 to highest priority.

        pic.raise(0);
        int nextVector = pic.acknowledge();
        int repeatedVector = pic.acknowledge();

        assertEquals("IRQ1 gets a turn before the next IRQ0", 0x21, nextVector);
        assertEquals(0x20, repeatedVector);
    }

    @Test
    public void clearingAutomaticEoiRotationKeepsTheCurrentPriorityOnLaterAcknowledgments() {
        Pic8259 pic = new Pic8259();
        initializeSinglePic(pic, 0x20, ICW4_8086_AUTOMATIC_EOI);
        pic.writeData(COMMAND, 0x80); // Enable rotation on automatic EOI.
        pic.raise(2);
        pic.acknowledge(); // Move IRQ3 to highest priority.

        // Servicing IRQ4 must leave IRQ3 first after rotation is disabled.
        pic.writeData(COMMAND, 0x00);
        pic.raise(4);
        int vectorDuringFixedPriority = pic.acknowledge();
        pic.raise(0);
        pic.raise(3);
        pic.raise(5);
        int nextVector = pic.acknowledge();

        assertEquals(0x24, vectorDuringFixedPriority);
        assertEquals("IRQ3 still leads the priority order", 0x23, nextVector);
    }

    private static void initializeSinglePic(Pic8259 pic, int vectorBase, int icw4) {
        pic.writeData(COMMAND, 0x13); // Single controller, ICW4 required.
        pic.writeData(DATA, vectorBase);
        pic.writeData(DATA, icw4);
    }
}
