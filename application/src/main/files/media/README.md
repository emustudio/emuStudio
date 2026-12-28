# Media

Each computer has its own directory here. Relative paths of ROMs, disk images, tape images and sound samples in plugin
settings start in this directory, e.g. `zx-spectrum/48.rom`. Absolute paths are used as they are.

## Your own ROMs

These files are not distributed with emuStudio. The virtual computers look for them here; create a directory if it does not
exist.

| Virtual computer                           | Files                                                                   |
|--------------------------------------------|-------------------------------------------------------------------------|
| ZX Spectrum 16K, 48K (all issues, NTSC), + | `zx-spectrum/48.rom`                                                    |
| ZX Spectrum 128K                           | `zx-spectrum/128-0.rom`, `128-1.rom`                                    |
| ZX Spectrum +2                             | `zx-spectrum/plus2-0.rom`, `plus2-1.rom`                                |
| ZX Spectrum +2A, +2B                       | `zx-spectrum/plus2a-0.rom` - `plus2a-3.rom`                             |
| ZX Spectrum +3                             | `zx-spectrum/plus3-0.rom` - `plus3-3.rom`                               |
| Didaktik Gama 89                           | `didaktik-gama/dgama89.rom`                                             |
| Timex TC2048                               | `timex-tc2048/tc2048.rom`                                               |
| Pentagon 128K                              | `pentagon-128k/pentagon-0.rom`, `pentagon-1.rom`, `trdos.rom`           |
| Space Invaders                             | `space-invaders/invaders.h`, `.g`, `.f`, `.e`; `sounds/0.wav` - `9.wav` |
| IBM PC/XT                                  | `ibm-pc-xt/xt-bios.bin`; optionally a ROM of the fixed disk adapter     |

# Bundled media

## Altair 8800

The [SIMH boot loader](altair8800/boot/README) starts a SIMH-format disk on the
Altair 8800. Its source and redistribution notice are in the same directory.

## ZX Spectrum

- **Z80 CCF screen test** in `zx-spectrum/z80test/`. Load `z80ccfscr.tap` with
  `LOAD ""` using Audio Tape Player. The screen pattern shows how the CPU sets
  bits 5 and 3 after `CCF`. The assembly source and MIT license accompany the
  tape. [Patrik Rak's z80test v1.2a release](https://github.com/raxoft/z80test/releases/tag/v1.2a)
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
