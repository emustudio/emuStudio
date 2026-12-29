/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.memory.bytemem.api.AddressRange;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import net.emustudio.plugins.memory.bytemem.gui.MemoryWindow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Byte memory of any size up to 16 MB, with banks and ROM.
 */
public class MemoryImpl extends AbstractPlugin implements Memory {
    private static final Logger LOGGER = LoggerFactory.getLogger(MemoryImpl.class);

    public static final String SETTING_SIZE = "size";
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
                settings.getString(SETTING_SIZE).map(MemoryImpl::parseSize).orElse(MemoryContextImpl.DEFAULT_SIZE),
                settings.getInt(SETTING_BANKS).orElse(1),
                settings.getInt(SETTING_COMMON_BOUNDARY).orElse(0)
        );
        this.image = new MemoryImage(context);
        for (AddressRange range : readRomRanges()) {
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
                List.of(ValueType.number(context.getAddressBits())), arguments -> context.peek((int) arguments.number(0)) & 0xFF));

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
            window = new MemoryWindow(getDescriptor().getTitle(), applicationApi, context, image, findCpu(),
                    this::saveRomRanges);
        }
        window.show();
    }

    private Optional<CPUContext> findCpu() {
        try {
            return applicationApi.getContextPool().get(CPUContext.class);
        } catch (PluginInitializationException e) {
            return Optional.empty(); // more CPUs, so there is no current instruction
        }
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
            Path file = inMedia(images.get(i));
            long address = (i < addresses.size()) ? addresses.get(i) : 0;
            long bank = (i < banks.size()) ? banks.get(i) : 0;
            if (address < 0 || address >= context.getSize()) {
                throw new PluginInitializationException("Cannot load image " + file + ": address "
                        + Numbers.formatHex(address, 32) + " is out of the memory");
            }
            try {
                image.load(file, (int) Math.min(bank, Integer.MAX_VALUE), (int) address);
            } catch (IOException e) {
                fileFailed(new PluginInitializationException("Cannot load image " + file + ": " + e.getMessage(), e));
            }
        }
    }

    // Without a file the plugin still works, but nobody would see the message in automation
    private void fileFailed(PluginInitializationException e) throws PluginInitializationException {
        if (applicationApi.getRunMode().isAutomation()) {
            throw e;
        }
        LOGGER.warn(e.getMessage(), e);
        applicationApi.getDialogs().showError(e.getMessage(), getDescriptor().getTitle());
    }

    // A relative path starts in directory "media" of the emuStudio installation
    private static Path inMedia(Path path) {
        return Path.of(System.getProperty("emustudio.home", ""), "media").resolve(path);
    }

    /**
     * Parses the size of the memory.
     *
     * @param text number of bytes in any format of {@link Numbers}; {@code K} or {@code M} after it means kB or MB
     * @return number of bytes
     * @throws IllegalArgumentException if the text is not a size from 1 byte to 16 MB
     */
    static int parseSize(String text) {
        String number = text.trim().toUpperCase(Locale.ROOT);
        long unit = number.endsWith("K") ? 1024 : number.endsWith("M") ? 1024 * 1024 : 1;
        if (unit > 1) {
            number = number.substring(0, number.length() - 1).trim();
        }
        try {
            long count = Numbers.parseLong(number);
            if (count >= 1 && count <= MemoryContextImpl.MAX_SIZE / unit) {
                return (int) (count * unit);
            }
        } catch (NumberFormatException ignored) {
            // the message below explains it better
        }
        throw new IllegalArgumentException("Setting " + SETTING_SIZE + " must be from 1 byte to 16M, e.g. 48K, 1M or "
                + "65536, but it is '" + text + "'");
    }

    /**
     * Saves the current ROM ranges to the settings, so the memory has them when the computer is opened again.
     */
    void saveRomRanges() {
        List<AddressRange> ranges = context.getReadOnlyRanges();
        settings.set(SETTING_ROM_STARTS, ranges.stream().map(range -> (long) range.getFrom()).collect(Collectors.toList()));
        settings.set(SETTING_ROM_ENDS, ranges.stream().map(range -> (long) range.getTo()).collect(Collectors.toList()));
    }

    private List<AddressRange> readRomRanges() {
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
            if (start < 0 || end >= context.getSize() || start > end) {
                throw new IllegalArgumentException("ROM range " + Numbers.formatHex(start, 32) + " - "
                        + Numbers.formatHex(end, 32) + " is not valid; addresses must be from "
                        + context.formatAddress(0) + " to " + context.formatAddress(context.getSize() - 1));
            }
            ranges[i] = new AddressRange((int) start, (int) end);
        }
        return List.of(ranges);
    }

    private final class Loader implements ProgramLoader<ByteCode> {

        @Override
        public boolean canLoad(CompiledProgram<ByteCode> program) {
            Object payload = program.getPayload();
            return (payload instanceof ByteCode) && image.fits((ByteCode) payload);
        }

        @Override
        public void load(CompiledProgram<ByteCode> program) throws IOException {
            image.load(program.getPayload());
        }
    }
}
