# pc-dma

DMA controller Intel 8237A of the IBM PC/XT with its page registers. It is part of
[emuStudio](https://www.emustudio.net/).

The motherboard maps the controller to ports 00h - 0Fh and the page registers to ports 80h - 83h. Channel 0 refreshes the
memory, channel 2 serves the floppy drives and channel 3 serves the fixed disks. The window shows the registers of each
channel.

There are no settings. See the [documentation].

[documentation]: https://www.emustudio.net/documentation/user/ibmpcxt/pc-dma
