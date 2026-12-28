/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88hdsk;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.cpu.CPU.RunState;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8080.CpuImpl;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88pio.PioBoard;
import org.easymock.Capture;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Path;

import static org.easymock.EasyMock.anyObject;
import static org.easymock.EasyMock.capture;
import static org.easymock.EasyMock.createNiceMock;
import static org.easymock.EasyMock.eq;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.newCapture;
import static org.easymock.EasyMock.replay;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class MhdskBootTest {
    private static final int BOOT_ADDRESS = 0xFC00;

    @Rule
    public TemporaryFolder files = new TemporaryFolder();

    private final Ram ram = new Ram();

    @Test
    public void testSimhBootRomLoadsSectorThrough8080AndPio() throws Exception {
        try (InputStream input = getClass().getResourceAsStream("/mhdsk-boot.bin")) {
            assertNotNull(input);
            byte[] rom = input.readAllBytes();
            System.arraycopy(rom, 0, ram.cells, BOOT_ADDRESS, rom.length);
        }
        byte[] sector = new byte[256];
        for (int i = 0; i < sector.length; i++) {
            sector[i] = (byte) (i * 7);
        }
        sector[0] = 0x76; // the loaded program is HLT
        sector[40] = sector[41] = sector[43] = 0;
        sector[42] = 1; // HDBL header: first sector zero, one sector to load

        PioBoard pio = new PioBoard(0xA0, 2);
        try (MhdskController controller = new MhdskController(pio)) {
            Path image = files.getRoot().toPath().resolve("boot.dsk");
            controller.createImage(image);
            try (RandomAccessFile file = new RandomAccessFile(image.toFile(), "rw")) {
                file.write(sector);
            }
            controller.attach(0, image, false);
            pio.attachPeripheral(controller);

            CpuImpl cpu = createCpu(pio);
            cpu.reset(BOOT_ADDRESS);
            RunState state = RunState.STATE_STOPPED_BREAK;
            for (int steps = 0; steps < 200000 && state == RunState.STATE_STOPPED_BREAK; steps++) {
                state = cpu.step();
            }

            assertEquals(RunState.STATE_STOPPED_NORMAL, state);
            for (int i = 0; i < sector.length; i++) {
                assertEquals("Byte " + i, sector[i], ram.cells[i]);
            }
        }
    }

    private CpuImpl createCpu(PioBoard pio) throws Exception {
        Capture<Context8080> context = newCapture();
        ContextPool pool = createNiceMock(ContextPool.class);
        pool.register(eq(Context8080.class), capture(context));
        expect(pool.getOrThrow(MemoryContext.class)).andReturn(ram).anyTimes();

        Annotations annotations = createNiceMock(Annotations.class);
        Debugging debugging = createNiceMock(Debugging.class);
        ApplicationApi api = createNiceMock(ApplicationApi.class);
        expect(api.getContextPool()).andReturn(pool).anyTimes();
        expect(api.getAnnotations()).andReturn(annotations).anyTimes();
        expect(api.getDebugging()).andReturn(debugging).anyTimes();
        replay(pool, annotations, debugging, api);

        CpuImpl cpu = new CpuImpl(0, api, new TestSettings());
        cpu.initialize();
        for (int port = 0xA0; port <= 0xA7; port++) {
            assertTrue(context.getValue().attachDevice(port, pio));
        }
        ConsoleAndSwitches console = new ConsoleAndSwitches();
        for (int port : new int[]{0x10, 0x11, 0xFF}) {
            assertTrue(context.getValue().attachDevice(port, console));
        }
        return cpu;
    }

    private static final class Ram extends AbstractMemoryContext<Byte> {
        private final byte[] cells = new byte[0x10000];

        @Override
        public Byte read(int address) {
            return cells[address];
        }

        @Override
        public Byte[] read(int address, int count) {
            Byte[] values = new Byte[count];
            for (int i = 0; i < count; i++) {
                values[i] = cells[address + i];
            }
            return values;
        }

        @Override
        public Byte peek(int address) {
            return cells[address];
        }

        @Override
        public void write(int address, Byte value) {
            cells[address] = value;
        }

        @Override
        public void write(int address, Byte[] values) {
            for (int i = 0; i < values.length; i++) {
                cells[address + i] = values[i];
            }
        }

        @Override
        public Class<Byte> getCellType() {
            return Byte.class;
        }
    }

    private static final class ConsoleAndSwitches implements DeviceContext<Byte> {
        @Override
        public Class<Byte> getDataType() {
            return Byte.class;
        }

        @Override
        public boolean canRead() {
            return true;
        }

        @Override
        public boolean canWrite() {
            return true;
        }

        @Override
        public Byte read(int port) {
            return (byte) ((port & 0xFF) == 0x10 ? 2 : 0); // the transmitter is ready
        }

        @Override
        public void write(int port, Byte value) {
        }
    }
}
