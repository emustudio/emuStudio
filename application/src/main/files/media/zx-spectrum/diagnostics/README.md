# ZX Spectrum Diagnostics 0.37

Tests RAM, interrupts, ULA and keyboard of ZX Spectrum computers. By Dylan Smith and Brendan Alford.

- `testram.tap`: load it with `LOAD ""`, or with the tape loader of a 128K computer.
- `testrom.rom`: replaces the ROM of the ZX Spectrum 48K. Set `roms = ["zx-spectrum/diagnostics/testrom.rom"]` in
  the settings of `zxspectrum-bus`. The test starts by itself. The message *Diagnostic hardware not detected* is expected.

The files are unmodified (`testrom.rom` is `testrom.bin` of the release) and have the GNU LGPL license, version 3; see
[LICENSE.txt](LICENSE.txt) and the [GNU GPL](https://www.gnu.org/licenses/gpl-3.0.html), which it extends. The source code
is at https://github.com/brendanalford/zx-diagnostics/tree/v0.37.
