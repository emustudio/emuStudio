# 8086-cpu

This project is emulator of Intel 8088 and 8086 CPUs, with the prefetch queue and bus timing.
It is part of [emuStudio](https://www.emustudio.net/).

The CPU needs a memory of 1 MB (e.g. `byte-mem` with `size_kb: 1024`). Hardware (I/O ports, interrupt controller, DMA) is
connected through the context `Context8086.Bus`, which is implemented by a board. Without a board, ports read `0xFF`.

Settings:

- `model`: `8088` (8-bit data bus, 4-byte queue; the default) or `8086` (16-bit data bus, 6-byte queue)
- `frequency_khz`: CPU frequency, 4773 kHz by default. The original 8086 ran at 5000 kHz.

Unit tests compare the CPU with captures of real hardware ([SingleStepTests](https://github.com/SingleStepTests)). Gradle
downloads them on the first run to `.gradle/single-step-tests`.
