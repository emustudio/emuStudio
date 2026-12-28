# byte-mem

This project is emulator of "byte" operating memory for various machines (memory operating on byte cells). It is part
of [emuStudio](https://www.emustudio.net/).

The official documentation can be
found [here](https://www.emustudio.net/docuser/mits_altair_8800/index/#operating-memory-code-standard-mem-code)

The size is 64 kB, or 1 MB for CPUs with 20-bit addresses such as Intel 8086 (setting `size_kb`).

Images can be binary files, Intel HEX files, and ZX Spectrum tapes (TAP and TZX). Of a tape, only CODE files are loaded,
at the addresses in their headers; BASIC programs are skipped. To load a tape as the real computer does, use the audio
tape player.

Cells which have a label of the compiled program, or an annotation, have a colored background in the memory window. The
tooltip of a cell shows their texts. Annotations belong to addresses which the CPU sees, so they are in all banks.
