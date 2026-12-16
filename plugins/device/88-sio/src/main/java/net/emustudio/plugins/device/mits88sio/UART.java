/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88sio;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.concurrent.ThreadSafe;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Universal Asynchronous Receiver Transmitter (UART)
 *
 * <p>
 * Status port IN:
 * <p>
 * 7 - 0 - device ready; 1 - not ready
 * 6 - N/A
 * 5 - 1 - data ready (for writing to output device - CPU); 0 - not ready
 * 4 - 1 - data overflow; 0 - OK
 * 3 - 1 - framing error; 0 - OK
 * 2 - 1 - parity error; 0 - OK
 * 1 - 1 - transmitter buffer empty (i.e. ready for receive data from CPU)
 * 0 - 1 - data from input device is ready to be read
 */
@ThreadSafe
public class UART {
    private final static Logger LOGGER = LoggerFactory.getLogger(UART.class);
    private final static int OUTPUT_DEVICE_READY = 0x80;
    private final static int DATA_AVAILABLE = 0x20;
    private final static int DATA_OVERFLOW = 0x10;
    private final static int XMITTER_BUFFER_EMPTY = 0x2; // ready to receive data from device
    private final static int INPUT_DEVICE_READY = 0x1; // ready to send data to CPU

    private final static Map<Integer, Byte> RST_MAP = Map.of(
            0, (byte) 0xC7,
            1, (byte) 0xCF,
            2, (byte) 0xD7,
            3, (byte) 0xDF,
            4, (byte) 0xE7,
            5, (byte) 0xEF,
            6, (byte) 0xF7,
            7, (byte) 0xFF
    );

    private final Queue<Byte> bufferFromDevice = new ConcurrentLinkedQueue<>();
    private final Lock bufferAndStatusLock = new ReentrantLock();
    private final Context8080 cpu;
    private final boolean use2SioControlRegister;
    private final List<Observer> observers = new ArrayList<>();
    private volatile DeviceContext<Byte, Byte> device;
    private byte statusRegister = XMITTER_BUFFER_EMPTY;
    private volatile boolean interruptsSupported;
    private volatile boolean inputInterruptEnabled;
    private volatile boolean outputInterruptEnabled;
    private volatile byte[] inputRstInterrupt;
    private volatile byte[] outputRstInterrupt;

    public UART(Context8080 cpu, SioUnitSettings settings) {
        this.cpu = Objects.requireNonNull(cpu);
        this.use2SioControlRegister = settings.uses2SioControlRegister();
        this.interruptsSupported = settings.getInterruptsSupported();
        this.inputRstInterrupt = new byte[]{RST_MAP.get(settings.getInputInterruptVector())};
        this.outputRstInterrupt = new byte[]{RST_MAP.get(settings.getOutputInterruptVector())};

        settings.addObserver(() -> {
            this.interruptsSupported = settings.getInterruptsSupported();
            this.inputRstInterrupt = new byte[]{RST_MAP.get(settings.getInputInterruptVector())};
            this.outputRstInterrupt = new byte[]{RST_MAP.get(settings.getOutputInterruptVector())};
        });
    }

    public DeviceContext<Byte, Byte> getDevice() {
        return device;
    }

    public void setDevice(DeviceContext<Byte, Byte> device) {
        this.device = device;
        if (device == null) {
            LOGGER.info("[88-SIO] Device disconnected");
        } else {
            LOGGER.info("[88-SIO, device={}] Device was attached", device.getName());
        }
    }

    void reset(boolean guiSupported) {
        if (guiSupported) {
            bufferFromDevice.clear();
        }
        setStatus((byte) 0); // disable interrupts
        statusRegister = XMITTER_BUFFER_EMPTY;
    }

    public void receiveFromDevice(byte data) {
        bufferAndStatusLock.lock();
        int status = statusRegister;

        try {
            if (bufferFromDevice.isEmpty()) {
                status |= DATA_OVERFLOW;
            } else {
                status = (byte) (status & (~DATA_OVERFLOW));
            }
            status = (byte) (status | DATA_AVAILABLE | INPUT_DEVICE_READY);
            bufferFromDevice.add(data);
            statusRegister = (byte) status;
        } finally {
            bufferAndStatusLock.unlock();

            if (interruptsSupported && inputInterruptEnabled && cpu.isInterruptSupported()) {
                cpu.signalInterrupt(inputRstInterrupt);
            }
            notifyNewData(data);
            notifyStatusChanged(status);
        }
    }

    public void sendToDevice(byte data) {
        DeviceContext<Byte, Byte> tmpDevice = device;
        if (tmpDevice != null) {
            tmpDevice.writeData(0, data);
            signalOutputInterrupt();
        }
    }

    private void signalOutputInterrupt() {
        if (interruptsSupported && outputInterruptEnabled && cpu.isInterruptSupported()) {
            cpu.signalInterrupt(outputRstInterrupt);
        }
    }

    public byte readBuffer() {
        Byte bufferData;
        int status = 0;
        bufferAndStatusLock.lock();
        try {
            bufferData = bufferFromDevice.poll();
            if (bufferData == null) {
                return (byte) 0;
            }
            if (bufferFromDevice.isEmpty()) {
                statusRegister = XMITTER_BUFFER_EMPTY;
            } else {
                statusRegister = (byte) (XMITTER_BUFFER_EMPTY | DATA_AVAILABLE | INPUT_DEVICE_READY);
            }
            status = statusRegister;
            return bufferData;
        } finally {
            bufferAndStatusLock.unlock();
            notifyNoData();
            notifyStatusChanged(status);
        }
    }

    public byte getStatus() {
        return statusRegister;
    }

    public void setStatus(byte status) {
        if (use2SioControlRegister) {
            // On the 88-2SIO, bits 1 and 0 select the clock divider or master reset.
            boolean masterReset = (status & 0x03) == 0x03;
            inputInterruptEnabled = !masterReset && (status & 0x80) != 0;
            boolean wasOutputEnabled = outputInterruptEnabled;
            outputInterruptEnabled = !masterReset && (status & 0x60) == 0x20;
            if (!wasOutputEnabled && (getStatus() & XMITTER_BUFFER_EMPTY) != 0) {
                signalOutputInterrupt();
            }
        } else {
            inputInterruptEnabled = (status & 1) == 1;
            outputInterruptEnabled = (status & 2) == 2;
        }
    }

    public void addObserver(Observer observer) {
        observers.add(observer);
    }

    private void notifyStatusChanged(int status) {
        observers.forEach(o -> o.statusChanged(status));
    }

    private void notifyNewData(byte data) {
        observers.forEach(o -> o.dataAvailable(data));
    }

    private void notifyNoData() {
        observers.forEach(Observer::noData);
    }

    public interface Observer {
        void statusChanged(int status);

        void dataAvailable(byte data);

        void noData();
    }

    public static class DeviceChannel implements DeviceContext<Byte, Byte> {
        private UART uart;

        public void setUART(UART uart) {
            this.uart = uart;
        }

        @Override
        public Byte readData(int address) {
            return (byte) 0; // Attached device cannot read back what it already wrote
        }

        @Override
        public void writeData(int address, Byte data) {
            if (uart != null) {
                uart.receiveFromDevice(data);
            }
        }

        @Override
        public Class<Byte> getReadType() {
            return Byte.class;
        }

        @Override
        public Class<Byte> getWriteType() {
            return Byte.class;
        }

        @Override
        public String getName() {
            return "88-SIO Serial Port";
        }
    }
}
