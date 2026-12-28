# zxspectrum-bus

This project is emulator of the bus of ZX Spectrum computers: it connects the CPU, memory and devices.
It is part of [emuStudio](https://www.emustudio.net/).

- It pages ROM and RAM of the chosen model.
- The CPU waits when the ULA reads the screen from the same memory (contention), and unused ports return what the ULA
  reads at that moment (floating bus).
- Several devices can share a port. It has built-in joystick ports of the model: Kempston, or two ports of
  Didaktik Gama. The joystick is controlled in the window of `zxspectrum-ula`.
- The ROM of a disk interface can replace the ROM of the computer (`zxspectrum-beta128`).
- Other devices which can be connected: `kempston-joystick`, `audio-ay3_8910-chip`, `audiotape-player`,
  `zxspectrum-beta128` and `zxspectrum-plus3-disk`.
- A tape player plays to the EAR input by writing 0 or 1 to the bus as to a device.

## Connections

Connect the CPU to the bus (not to the memory), and the bus to the CPU and to the memory. Connect the compiler to the
memory, and other devices to the bus. The CPU must be `z80-cpu`, because the bus needs its cycles; set its
`frequency_khz` by the table.

## Settings

- `model`: model of the computer.
- `roms`: ROM files of 16384 bytes, in the order of pages. Relative paths start in `media/` of the emuStudio
  installation. Models with one ROM can load it to the memory instead; then programs can overwrite it. Other models need
  all of them.
- `timing`: `early`, `late` or `model` (default). With the late timing, the ULA reads the screen one cycle later against
  the interrupt, and the interrupt lasts one cycle longer. `model` means late for the 128K and +2, and early for others.

| `model`                                                                                                          | ROMs | RAM    | kHz    |
|------------------------------------------------------------------------------------------------------------------|------|--------|--------|
| `ZX_SPECTRUM_16K`                                                                                                | 1    | 16 kB  | 3500   |
| `ZX_SPECTRUM_48K`, `ZX_SPECTRUM_48K_ISSUE_2`, `ZX_SPECTRUM_48K_ISSUE_3`, `ZX_SPECTRUM_48K_NTSC`, `ZX_SPECTRUM_PLUS` | 1    | 48 kB  | 3500   |
| `TIMEX_TC2048`                                                                                                   | 1    | 48 kB  | 3500   |
| `DIDAKTIK_GAMA_89`                                                                                               | 1    | 80 kB  | 3500   |
| `ZX_SPECTRUM_128K`, `ZX_SPECTRUM_PLUS_2`                                                                         | 2    | 128 kB | 3546.9 |
| `ZX_SPECTRUM_PLUS_2A`, `ZX_SPECTRUM_PLUS_2B`, `ZX_SPECTRUM_PLUS_3`                                                 | 4    | 128 kB | 3546.9 |
| `PENTAGON_128K`                                                                                                  | 2    | 128 kB | 3584   |

Models with more than 48 kB of RAM need `byte-mem` with `banks = 2` and `common_boundary = 65536`.

## Accuracy

The CPU waits at the same T-states as in the real computer: at reads and writes of the memory and ports, and in internal
cycles of instructions if an address of the contended memory stays on the address bus. Amstrad models (+2A, +2B, +3) do
not contend ports and internal cycles, and Pentagon does not contend anything.

If register I points to the contended memory, the CPU refreshes it while the ULA reads the screen, and the picture has
"snow". Models with the Sinclair ULA have it: 16K, 48K, 128K and +2. The ULA reads a wrong column of the screen, which
register R gives, or it repeats the previous column. Programs do not crash by it, as some real computers do.

On the 128K and +2, reading port `7FFDh` changes the paging, as the real hardware does.

Test programs of ZX Spectrum were used to check the timing. Known differences:

- Real computers have either "early" or "late" timing; see the setting `timing`. The 128K version of *ZX Spectrum
  Timing Tests* passes only with the late one. The 48K version passes with the early one; with the late one, 4 of its 71
  results differ from the values of a real computer (tests 7, 12, 27 and 34). There the interrupt starts exactly when an
  instruction ends. The emulator always accepts it; the real late 48K seems to accept it only if the instruction ended
  with an opcode fetch of 4 cycles.
- On photos of real computers, snow does not appear in the last two columns of the screen; here it does.
- Snow does not change what a program reads from the floating bus.
- The floating bus of Amstrad models is not emulated.
