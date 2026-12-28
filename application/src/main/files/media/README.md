# Media

Each computer has its own directory here. Relative paths of ROMs, disk images, tape images and sound samples in plugin
settings start in this directory, e.g. `zx-spectrum/48.rom`. Absolute paths are used as they are.

## Bundled media

### Altair 8800

- [CP/M 2.2 boot disk](altair8800/cpm22/README.md) with a debugger, an assembler and other tools. Both Altair 8800
  computers have it in drive A.
- [Z80 instruction exerciser](altair8800/zexall/README.md), ZEXDOC and ZEXALL. Both programs are also on the CP/M disk.
- [SIMH boot loader](altair8800/boot/README), which starts the CP/M disk and other disks in the SIMH format.

### ZX Spectrum

The ROMs of all ZX Spectrum models are in `zx-spectrum/`. Amstrad have kindly given their permission for the
redistribution of their copyrighted material but retain that copyright. The ROMs are not free software; see
[ROMS-LICENSE.txt](zx-spectrum/ROMS-LICENSE.txt).

| Virtual computer                           | Files                                     |
|--------------------------------------------|-------------------------------------------|
| ZX Spectrum 16K, 48K (all issues, NTSC), + | `zx-spectrum/48.rom`                      |
| ZX Spectrum 128K                           | `zx-spectrum/128-0.rom`, `128-1.rom`      |
| ZX Spectrum +2                             | `zx-spectrum/plus2-0.rom`, `plus2-1.rom`  |
| ZX Spectrum +2A, +2B, +3                   | `zx-spectrum/plus3-0.rom` - `plus3-3.rom` |

Load the tapes below with `LOAD ""` using Audio Tape Player.

- **z80test 1.2a** by Patrik Rak in `zx-spectrum/z80test/` checks all Z80 instructions, flags and the MEMPTR register.
  Start with `z80full.tap`; [readme.txt](zx-spectrum/z80test/readme.txt) describes the other tapes. The screen pattern of
  `z80ccfscr.tap` shows how the CPU sets bits 5 and 3 after `CCF`. MIT license, sources are in `src/`.
  [Release page](https://github.com/raxoft/z80test/releases/tag/v1.2a)
- **[ZX Diagnostics](zx-spectrum/diagnostics/README.md) 0.37** by Dylan Smith and Brendan Alford tests RAM, interrupts,
  ULA and keyboard. GNU LGPL license.
- **Z80 interrupt test** in `zx-spectrum/int-skip/`. Load `int_skip.tap` with
  `LOAD ""`, or mount `int_skip.trd` on a virtual computer with Beta 128,
  such as the Pentagon 128K, and run `RUN` at the TR-DOS prompt. The source,
  results guide, and MIT license accompany the images. Peter Helcmanovsky
  wrote this
  test. [Int Skip v4.1 source and disk](https://github.com/MrKWatkins/ZXSpectrumNextTests/tree/a388a6111f5a/Tests/ZX48_ZX128/Z80IntSkip)
- **sjasmplus relocation demo** in `zx-spectrum/sjasmplus/`. Load
  `relocation/relocate.tap` with `LOAD ""` to run it. Build the sources with
  sjasmplus. The BSD 3-Clause notice covers this
  demo. [sjasmplus examples](https://github.com/z00m128/sjasmplus/tree/master/examples)

### OpenSE BASIC

OpenSE BASIC 3 by Andrew Owen is a free replacement of the 48K ROM, in `zx-spectrum/opense-basic/`
([CC BY-SA 3.0](zx-spectrum/opense-basic/LICENSE.txt)). Commands are typed letter by letter, e.g. `load ""`. Timex TC2048
and Didaktik Gama '89 start with it, because their original ROMs cannot be bundled.

To use it in a ZX Spectrum, change `roms` in the settings of `zxspectrum-bus`. The stub takes the place of the ROMs with
the menu and the editor, so a 128K computer starts directly in BASIC.

| Virtual computer         | `roms`                                                               |
|--------------------------|----------------------------------------------------------------------|
| ZX Spectrum 16K, 48K, +  | `["opense.rom"]`                                                     |
| ZX Spectrum 128K, +2     | `["opense-stub.rom", "opense.rom"]`                                  |
| ZX Spectrum +2A, +2B, +3 | `["opense-stub.rom", "opense.rom", "opense-stub.rom", "opense.rom"]` |

Write the path `zx-spectrum/opense-basic/` before each name.

## Your own ROMs

These files cannot be distributed with emuStudio. The virtual computers look for them here; create a directory if it does
not exist.

| Virtual computer | Files                                                                   |
|------------------|-------------------------------------------------------------------------|
| Pentagon 128K    | `pentagon-128k/pentagon-0.rom`, `pentagon-1.rom`, `trdos.rom`           |
| Space Invaders   | `space-invaders/invaders.h`, `.g`, `.f`, `.e`; `sounds/0.wav` - `9.wav` |
| IBM PC/XT        | `ibm-pc-xt/xt-bios.bin`; optionally a ROM of the fixed disk adapter     |

The original ROMs of these computers are optional. After copying one, change `roms` in the configuration of the computer.

| Virtual computer | File                        |
|------------------|-----------------------------|
| Didaktik Gama 89 | `didaktik-gama/dgama89.rom` |
| Timex TC2048     | `timex-tc2048/tc2048.rom`   |
