# ZX Spectrum

## ROMs

Amstrad have kindly given their permission for the redistribution of their copyrighted material but retain that copyright.
The ROMs are not free software; see [ROMS-LICENSE.txt](ROMS-LICENSE.txt).

| Virtual computer                           | Files                         |
|--------------------------------------------|-------------------------------|
| ZX Spectrum 16K, 48K (all issues, NTSC), + | `48.rom`                      |
| ZX Spectrum 128K                           | `128-0.rom`, `128-1.rom`      |
| ZX Spectrum +2                             | `plus2-0.rom`, `plus2-1.rom`  |
| ZX Spectrum +2A, +2B, +3                   | `plus3-0.rom` - `plus3-3.rom` |

[OpenSE BASIC](opense-basic/README.md) is a free replacement of these ROMs.

## Tapes

Load the tapes with `LOAD ""` using Audio Tape Player.

- [ZX Diagnostics](diagnostics/README.md) tests RAM, interrupts, ULA and keyboard.
- [Z80 interrupt test](int-skip/README.md) checks when the CPU accepts interrupts.
- [sjasmplus relocation demo](sjasmplus/README.md) is an example for the sjasmplus assembler.
- **z80test 1.2a** by Patrik Rak in `z80test/` checks all Z80 instructions, flags and the MEMPTR register. Start with
  `z80full.tap`; [readme.txt](z80test/readme.txt) describes the other tapes. The screen pattern of `z80ccfscr.tap` shows how
  the CPU sets bits 5 and 3 after `CCF`. MIT license, sources are in `src/`.
  [Release page](https://github.com/raxoft/z80test/releases/tag/v1.2a)
