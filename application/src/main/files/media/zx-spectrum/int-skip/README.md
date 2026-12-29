# Z80 interrupt test

Int Skip 4.1 by Peter Helcmanovsky checks that the CPU does not accept interrupts after `EI` and the prefixes `DD` and `FD`.

- `int_skip.tap`: load it with `LOAD ""`.
- `int_skip.trd`: mount it on a virtual computer with Beta 128, such as the Pentagon 128K, and run `RUN` at the TR-DOS
  prompt.

[int_skip.txt](int_skip.txt) explains the results. The source is `int_skip.asm`. MIT license; see [LICENSE](LICENSE).
[Source and disk](https://github.com/MrKWatkins/ZXSpectrumNextTests/tree/a388a6111f5a/Tests/ZX48_ZX128/Z80IntSkip)
