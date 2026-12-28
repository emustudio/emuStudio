# pc-disk

Fixed disk adapter (IBM Xebec) of the IBM PC/XT with two drives. It is part of [emuStudio](https://www.emustudio.net/).

- The adapter needs its option ROM, which is not distributed with emuStudio. The computer has no fixed disks without it.
- Images are raw, with sectors of 512 bytes. The size of an image determines the drive type:

| Type  | Cylinders | Heads | Sectors per track | Bytes      |
|-------|-----------|-------|-------------------|------------|
| 5 MB  | 306       | 2     | 17                | 5,326,848  |
| 10 MB | 306       | 4     | 17                | 10,653,696 |
| 15 MB | 306       | 6     | 17                | 15,980,544 |
| 25 MB | 375       | 8     | 17                | 26,112,000 |

- The window mounts and unmounts images and switches the write protection. It saves the choice to the settings.
- A mounted image is locked, so no other program can change it.

Connect it to `pc-dma`, `pc-pic`, the memory of `ibm-xt-board`, and the board to it.

## Settings

| Name                         | Description                                                                      |
|------------------------------|----------------------------------------------------------------------------------|
| `option_rom`                 | Option ROM of the adapter (up to 32 KiB), mapped at C8000h                       |
| `image_0`, `image_1`         | Images mounted at start. A relative path starts in `media/` of the installation. |
| `read_only_0`, `read_only_1` | If the drives are write-protected (default false)                                |
| `irq`                        | Interrupt request line (default 5)                                               |
| `dma_channel`                | DMA channel (default 3)                                                          |

See the [documentation].

[documentation]: https://www.emustudio.net/documentation/user/ibmpcxt/pc-disk
