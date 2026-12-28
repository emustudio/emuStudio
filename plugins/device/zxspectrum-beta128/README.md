# zxspectrum-beta128

This project is emulator of the Beta 128 disk interface for ZX Spectrum computers, with TR-DOS. It is part of
[emuStudio](https://www.emustudio.net/).

- It has one drive (A), where a disk image `.trd` can be mounted. Sectors are written to the file immediately. If the file
  is read-only, the disk is write-protected.
- The ROM with TR-DOS turns on when the CPU executes an instruction at `3D00h` - `3DFFh` while 48K BASIC is selected, and
  off when it executes an instruction in RAM. Ports `1Fh`, `3Fh`, `5Fh`, `7Fh` and `FFh` answer only while it is on.
- In 48K BASIC, start TR-DOS by `RANDOMIZE USR 15616`.
- Disks cannot be formatted, because the image has only data of sectors. Create an empty image by the command line tool.

Connect it to `zxspectrum-bus`. It works with models that have 48K BASIC; Pentagon had this interface built in.

Settings:

- `rom_file`: ROM with TR-DOS (16384 bytes), by default `zx-spectrum/trdos.rom`. It is not part of emuStudio.
- `image`: disk image mounted at start. The window saves it when you mount another one.

Relative paths start in `media/` of the emuStudio installation.

## Command line tool

`bin/zxspectrum-beta128` creates and changes disk images. The image must not be mounted at the same time.

    zxspectrum-beta128 -i disk.trd create --label GAMES
    zxspectrum-beta128 -i disk.trd info
    zxspectrum-beta128 -i disk.trd list
    zxspectrum-beta128 -i disk.trd copy-in 'program.$C'
    zxspectrum-beta128 -i disk.trd copy-in program.bin --name program --load-address 0x8000
    zxspectrum-beta128 -i disk.trd copy-out program 'program.$C' --type C
    zxspectrum-beta128 -i disk.trd remove program

Files are copied in the Hobeta format. A file in another format is copied as CODE, if its name and address are given.
