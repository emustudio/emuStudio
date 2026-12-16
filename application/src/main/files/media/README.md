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
- **sjasmplus samples** in `zx-spectrum/sjasmplus/`. Load
  `relocation/relocate.tap` with `LOAD ""` to run the relocation demo.
  The companion TapLib example shows how to generate a tape from assembly.
  Build the sources with sjasmplus. The BSD 3-Clause notice covers these
  samples. [sjasmplus examples](https://github.com/z00m128/sjasmplus/tree/master/examples)
- **SpeccyBoot 1.4** in `zx-spectrum/speccyboot/`. This is a firmware ROM for
  the SpeccyBoot Ethernet peripheral. The MIT notice accompanies the ROM.
  [SpeccyBoot source and setup](https://patrikpersson.github.io/speccyboot/emulation.html)

## ZX Spectrum Next

`zx-spectrum-next/test-tools/` contains the MIT-licensed `setautoexec.tap` and
its BASIC source. The tool uses NextZXOS and expects the upstream test suite at
the paths specified in its source. [ZX Spectrum Next test suite](https://github.com/MrKWatkins/ZXSpectrumNextTests)
