# OpenSE BASIC 3

OpenSE BASIC by Andrew Owen is a free replacement of the ZX Spectrum 48K ROM ([CC BY-SA 3.0](LICENSE.txt)). Commands are
typed letter by letter, e.g. `load ""`. Timex TC2048 and Didaktik Gama '89 start with it, because their original ROMs cannot
be bundled.

To use it in a ZX Spectrum, change `roms` in the settings of `zxspectrum-bus`. The stub takes the place of the ROMs with
the menu and the editor, so a 128K computer starts directly in BASIC.

| Virtual computer         | `roms`                                                               |
|--------------------------|----------------------------------------------------------------------|
| ZX Spectrum 16K, 48K, +  | `["opense.rom"]`                                                     |
| ZX Spectrum 128K, +2     | `["opense-stub.rom", "opense.rom"]`                                  |
| ZX Spectrum +2A, +2B, +3 | `["opense-stub.rom", "opense.rom", "opense-stub.rom", "opense.rom"]` |

Write the path `zx-spectrum/opense-basic/` before each name.
