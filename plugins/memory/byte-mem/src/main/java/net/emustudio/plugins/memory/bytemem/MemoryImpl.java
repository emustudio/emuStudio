/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.memory.bytemem;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.ProgramLoader;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.memory.bytemem.api.AddressRange;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import net.emustudio.plugins.memory.bytemem.gui.MemoryWindow;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Byte memory of 64 kB, with banks and ROM.
 */
public class MemoryImpl extends AbstractPlugin implements Memory {
    public static final String SETTING_BANKS = "banks";
    public static final String SETTING_COMMON_BOUNDARY = "common_boundary";
    public static final String SETTING_IMAGES = "images";
    public static final String SETTING_IMAGE_ADDRESSES = "image_addresses";
    public static final String SETTING_IMAGE_BANKS = "image_banks";
    public static final String SETTING_ROM_STARTS = "rom_starts";
    public static final String SETTING_ROM_ENDS = "rom_ends";

    private final MemoryContextImpl context;
    private final MemoryImage image;
    private MemoryWindow window; // UI thread only

    public MemoryImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        this.context = new MemoryContextImpl(
                settings.getInt(SETTING_BANKS).orElse(1),
                settings.getInt(SETTING_COMMON_BOUNDARY).orElse(0)
        );
        this.image = new MemoryImage(context);
        for (AddressRange range : readRomRanges(settings)) {
            context.setReadOnly(range, true);
        }
        applicationApi.getContextPool().register(MemoryContext.class, context);
        applicationApi.getContextPool().register(ByteMemoryContext.class, context);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        applicationApi.getContextPool().get(CompilerContext.class)
                .ifPresent(compiler -> compiler.addProgramLoader("memory", new Loader()));

        Debugging debugging = applicationApi.getDebugging();
        debugging.register(Symbol.value("bank", "Selected bank of the memory", ValueType.number(8),
                context::getSelectedBank));
        debugging.register(Symbol.function("mem", "Byte of the memory at an address", ValueType.number(8),
                List.of(ValueType.number(16)), arguments -> context.peek((int) arguments.number(0)) & 0xFF));

        loadImages();
    }

    @Override
    public void reset() {
        // The memory keeps its content
    }

    @Override
    public void destroy() {
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return true;
    }

    @Override
    public void showGUI() {
        if (window == null) {
            window = new MemoryWindow(getDescriptor().getTitle(), applicationApi, context, image);
        }
        window.show();
    }

    private void loadImages() throws PluginInitializationException {
        List<Path> images = settings.getList(SETTING_IMAGES, Path.class).orElse(List.of());
        List<Long> addresses = settings.getList(SETTING_IMAGE_ADDRESSES, Long.class).orElse(List.of());
        List<Long> banks = settings.getList(SETTING_IMAGE_BANKS, Long.class).orElse(List.of());
        if (addresses.size() > images.size() || banks.size() > images.size()) {
            throw new PluginInitializationException("Settings " + SETTING_IMAGE_ADDRESSES + " and "
                    + SETTING_IMAGE_BANKS + " must not have more items than " + SETTING_IMAGES);
        }
        for (int i = 0; i < images.size(); i++) {
            Path file = images.get(i);
            long address = (i < addresses.size()) ? addresses.get(i) : 0;
            long bank = (i < banks.size()) ? banks.get(i) : 0;
            if (address < 0 || address >= MemoryContextImpl.SIZE) {
                throw new PluginInitializationException("Cannot load image " + file + ": address "
                        + Numbers.formatHex(address, 32) + " is out of the memory");
            }
            try {
                image.load(file, (int) Math.min(bank, Integer.MAX_VALUE), (int) address);
            } catch (IOException e) {
                throw new PluginInitializationException("Cannot load image " + file + ": " + e.getMessage(), e);
            }
        }
    }

    private static List<AddressRange> readRomRanges(PluginSettings settings) {
        List<Long> starts = settings.getList(SETTING_ROM_STARTS, Long.class).orElse(List.of());
        List<Long> ends = settings.getList(SETTING_ROM_ENDS, Long.class).orElse(List.of());
        if (starts.size() != ends.size()) {
            throw new IllegalArgumentException("Settings " + SETTING_ROM_STARTS + " and " + SETTING_ROM_ENDS
                    + " must have the same number of items, but they have " + starts.size() + " and " + ends.size());
        }
        AddressRange[] ranges = new AddressRange[starts.size()];
        for (int i = 0; i < ranges.length; i++) {
            long start = starts.get(i);
            long end = ends.get(i);
            if (start < 0 || end >= MemoryContextImpl.SIZE || start > end) {
                throw new IllegalArgumentException("ROM range " + Numbers.formatHex(start, 32) + " - "
                        + Numbers.formatHex(end, 32) + " is not valid; addresses must be from 0x0000 to 0xFFFF");
            }
            ranges[i] = new AddressRange((int) start, (int) end);
        }
        return List.of(ranges);
    }

    private final class Loader implements ProgramLoader<ByteCode> {

        @Override
        public boolean canLoad(CompiledProgram<ByteCode> program) {
            Object payload = program.getPayload();
            return (payload instanceof ByteCode) && MemoryImage.fits((ByteCode) payload);
        }

        @Override
        public void load(CompiledProgram<ByteCode> program) throws IOException {
            image.load(program.getPayload());
        }
    }
}
