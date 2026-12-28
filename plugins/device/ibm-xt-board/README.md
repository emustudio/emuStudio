# ibm-xt-board

Motherboard of the IBM PC/XT (5160). It is part of [emuStudio](https://www.emustudio.net/).

- Maps conventional RAM, display RAM, the option ROM of the fixed disk adapter (C8000h) and BIOS at the end of the first
  MiB. Other addresses read as FFh.
- Decodes I/O ports of the devices, and passes interrupts and DMA between them and the CPU. Expansion cards, such as
  `pc-serial` and `pc-parallel`, attach their ports to it.
- Contains the keyboard and the Intel 8255A with the configuration switches. Switches are set according to the
  connected hardware.
- The window shows the connected hardware, the switches, and registers of the 8255A.

BIOS is not distributed with emuStudio. The computer does not start without it.

Connect it to a byte memory with 1 MiB, `8086-cpu`, `pc-pic`, `pc-pit`, `pc-dma`, `pc-floppy`, `pc-disk`, `pc-video` and
`pc-speaker`. The coprocessor `i8087-coprocessor` is optional.

## Settings

| Name             | Description                                                                                          |
|------------------|------------------------------------------------------------------------------------------------------|
| `firmware`       | ROM with BIOS (default `ibm-pc-xt/xt-bios.bin`). A relative path starts in `media/` of the installation. |
| `ram_kb`         | Conventional RAM: 64 - 640 KiB in steps of 64 (default 640)                                           |
| `input_file`     | ASCII file with keys typed after start                                                                |
| `input_delay_ms` | Delay before the first typed key in milliseconds of the emulated time (default 2500)                  |

The file with keys can contain `\n` or `\r` (Enter), `\t` (Tab), `\b` (Backspace), `\e` (Esc), `\\` (backslash) and
`\xHH`, which sends the scan code HH.

See the [documentation].

[documentation]: https://www.emustudio.net/documentation/user/ibmpcxt/ibm-xt-board
