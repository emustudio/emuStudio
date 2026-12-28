# zxspectrum-plus3-disk

This project is emulator of the built-in disk drive of ZX Spectrum +3 (controller uPD765A). It is part of
[emuStudio](https://www.emustudio.net/).

- It reads standard and extended disk images `.dsk`, including images of copy-protected disks which have sectors with errors
  or of unusual sizes.
- Disks are always write-protected, and cannot be formatted.
- Port `1FFDh` turns the motor on (bit 3), `2FFDh` is the status and `3FFDh` data of the controller. The computer does not
  decode the whole address, so other addresses can be used, too. The motor cannot be changed while the paging is locked.
- +3DOS finds the drive when the computer starts. Mount a disk and choose *Loader* in the menu of the computer.

Connect it to `zxspectrum-bus` with the model `ZX_SPECTRUM_PLUS_3`.

Settings:

- `image`: disk image mounted at start. The window saves it when you mount another one. A relative path starts in `media/`
  of the emuStudio installation.
