/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.bytemem.gui;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.memory.bytemem.MemoryContextImpl;
import net.emustudio.plugins.memory.bytemem.api.AddressRange;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Dialogs which ask for addresses in the memory. If an answer is wrong, the dialog says why and stays open.
 */
final class AddressDialog {
    private static final int ADDRESS_LENGTH = 10;
    private static final int LINE_LENGTH = 48;
    private static final String ADDRESS_HELP = "For example 0x100, 100h or 256";

    private final GUI gui;
    private final MemoryContextImpl memory;

    AddressDialog(GUI gui, MemoryContextImpl memory) {
        this.gui = Objects.requireNonNull(gui);
        this.memory = Objects.requireNonNull(memory);
    }

    /**
     * Asks for an address.
     *
     * @param title   dialog title
     * @param confirm text of the button which confirms the dialog
     * @param initial address offered at first
     * @return address; empty if the user cancelled the dialog
     */
    Optional<Integer> askAddress(String title, String confirm, int initial) {
        Window window = gui.dialog(title);
        TextField address = addressField(window, "Address:", initial);
        return ask(window, confirm, () -> parseAddress(address.getText()));
    }

    /**
     * Asks for a range of addresses.
     *
     * @param title   dialog title
     * @param confirm text of the button which confirms the dialog
     * @param note    what happens with the range
     * @param initial address offered at first
     * @return range; empty if the user cancelled the dialog
     */
    Optional<AddressRange> askRange(String title, String confirm, String note, int initial) {
        Window window = gui.dialog(title);
        TextField from = addressField(window, "First address:", initial);
        TextField to = addressField(window, "Last address:", initial);
        window.label(note).wrap(LINE_LENGTH).style(Style.MUTED);
        return ask(window, confirm, () -> parseRange(from.getText(), to.getText()));
    }

    /**
     * Asks where to load an image. The dialog has only the questions which make sense; there must be at least one.
     *
     * @param title      dialog title
     * @param fileName   name of the image
     * @param askAddress true if the image does not have its own addresses
     * @param banks      number of banks in the memory
     * @param bank       bank offered at first
     * @return place; empty if the user cancelled the dialog
     */
    Optional<ImagePlace> askImagePlace(String title, String fileName, boolean askAddress, int banks, int bank) {
        Window window = gui.dialog(title);
        window.label(fileName).style(Style.BOLD);
        TextField address = askAddress ? addressField(window, "Address:", 0) : null;
        Choice<Integer> bankChoice = (banks > 1)
                ? window.choice("Bank:", IntStream.range(0, banks).boxed().collect(Collectors.toList())).select(bank)
                : null;
        return ask(window, "Load", () -> new ImagePlace(
                (bankChoice == null) ? bank : bankChoice.getSelected().orElse(bank),
                (address == null) ? 0 : parseAddress(address.getText())));
    }

    int parseAddress(String text) {
        try {
            int address = Numbers.parseInt(text.trim());
            if (address >= 0 && address < memory.getSize()) {
                return address;
            }
        } catch (NumberFormatException ignored) {
            // the message below explains it better
        }
        throw new IllegalArgumentException("Address must be from " + memory.formatAddress(0) + " to "
                + memory.formatAddress(memory.getSize() - 1));
    }

    AddressRange parseRange(String from, String to) {
        int first = parseAddress(from);
        int last = parseAddress(to);
        if (first > last) {
            throw new IllegalArgumentException("The first address must not be after the last one");
        }
        return new AddressRange(first, last);
    }

    private TextField addressField(Window window, String label, int initial) {
        return window.textField(label).length(ADDRESS_LENGTH).text(memory.formatAddress(initial)).tooltip(ADDRESS_HELP);
    }

    private static <T> Optional<T> ask(Window window, String confirm, Supplier<T> parser) {
        Answer<T> answer = new Answer<>();
        Label error = window.label("").wrap(LINE_LENGTH).style(Style.ERROR);
        Panel buttons = window.row();
        buttons.label("").grow();
        buttons.button(confirm, () -> {
            try {
                answer.value = parser.get();
                window.close();
            } catch (IllegalArgumentException e) {
                error.text(e.getMessage());
            }
        }).primary();
        buttons.button("Cancel", window::close);
        window.show();
        return Optional.ofNullable(answer.value);
    }

    private static final class Answer<T> {
        private volatile T value;
    }

    /**
     * Where to load an image.
     */
    static final class ImagePlace {
        final int bank;
        final int address;

        ImagePlace(int bank, int address) {
            this.bank = bank;
            this.address = address;
        }
    }
}
