# pc-floppy

Floppy disk controller (NEC uPD765) of the IBM PC/XT with four drives. It is part of
[emuStudio](https://www.emustudio.net/).

- Images are raw, with 40 cylinders and sectors of 512 bytes. The size of an image determines the format: 160, 180, 320 or
  360 KiB.
- The window mounts and unmounts images and switches the write protection. It saves the choice to the settings.
- A mounted image is locked, so no other program can change it.

Connect it to `pc-dma`, `pc-pic`, the memory of `ibm-xt-board`, and the board to it.

## Settings

| Name                            | Description                                                                      |
|---------------------------------|----------------------------------------------------------------------------------|
| `image_a` ... `image_d`         | Images mounted at start. A relative path starts in `media/` of the installation. |
| `read_only_a` ... `read_only_d` | If the drives are write-protected (default true)                                 |
| `irq`                           | Interrupt request line (default 6)                                               |
| `dma_channel`                   | DMA channel (default 2)                                                          |

See the [documentation].

[documentation]: https://www.emustudio.net/documentation/user/ibmpcxt/pc-floppy
