# zxspectrum-display

This project is emulator of the screen and keyboard of the ZX Spectrum 48K, which the ULA chip provides. It is part
of [emuStudio](https://www.emustudio.net/).

- The screen shows the bitmap at `4000h - 57FFh` and the colour attributes at `5800h - 5AFFh` of the memory, with
  BRIGHT and FLASH, inside a border.
- The device takes port `FEh` of the Z80 CPU. `OUT` sets the border colour (bits 0-2). `IN` reads the keyboard: each
  zero bit in the high byte of the address selects one half-row of keys, and bits 0-4 of the result are the keys
  (0 = pressed).
- Every 69888 CPU cycles (one frame at 3.5 MHz) it interrupts the CPU, so programs in interrupt mode 1 get the call at
  `0038h` 50 times per emulated second. Set `frequency_khz` of the CPU to `3500`.
- Keys: letters, digits, Enter and Space as on the Spectrum; Shift is CAPS SHIFT; Ctrl and Alt are SYMBOL SHIFT;
  Backspace is DELETE (CAPS SHIFT + 0); arrows are CAPS SHIFT + 5 - 8; punctuation types the symbol with SYMBOL SHIFT.

Settings:

- `border_size`: width of the border in pixels (0, 16, 32 or 48).

## Test computer

[src/test/resources/smoke](src/test/resources/smoke) has a test computer with `byte-mem`, `z80-cpu`, `as-z80` and this
display, and a self-made screen image `zx-test.scr`. Copy the files to the emuStudio directory and run:

    ./emuStudio -cf zx-test.toml -i zx-test.asm automation -p 0

The keys in the picture turn green while they are held, the border turns from magenta to yellow while CAPS SHIFT is
held, and the cell next to `INT` changes colour every 32 interrupts. `zx-cli.asm` waits for 100 interrupts, checks that
no key is held and stops; it tests the device without GUI:

    ./emuStudio -cf zx-test.toml -i zx-cli.asm automation --no-gui -p 0 -w 10000
