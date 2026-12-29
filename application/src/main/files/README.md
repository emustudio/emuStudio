# Welcome to emuStudio

[emuStudio](https://www.emustudio.net/) is a desktop application used for computers emulation and writing programs
for emulated computers. It extensible; it encourages developers to write their own computer emulators.

The main goal of emuStudio is to support learning about older but important computers, or abstract machines, while
having fun. Nowadays, the ability to write programs for old computers is probably not quite interesting for the market,
but I guess emulation has always been more about fun, trying to keep alive something which was outstanding
in its peak, and preserve memories.

emuStudio is very appropriate for using at schools, e.g. when students are doing first steps in assembler, or when they
are taught about computers history. For example, emuStudio is used
at [Technical University of Košice](http://www.fei.tuke.sk/en)
since 2007.

## Available emulators

* [MITS Altair 8800](https://www.emustudio.net/documentation/user/altair8800/) (8080 and Z80 configurations)

* [Manchester SSEM](https://www.emustudio.net/documentation/user/ssem/)

* [Random Access Machine (RAM)](https://www.emustudio.net/documentation/user/ram/)

* [Random Access Stored Program (RASP)](https://www.emustudio.net/documentation/user/rasp/)

* [BrainDuck (brainfuck interpreter)](https://www.emustudio.net/documentation/user/brainduck/)

* [ZX Spectrum and compatible computers](https://www.emustudio.net/documentation/user/zxspectrum/) (Pentagon 128K
  requires ROMs)

* IBM PC/XT (5160) (hard disks require a ROM of the disk adapter)

* [Space Invaders](https://www.emustudio.net/documentation/user/spaceinvaders/) (requires ROMs; for sound, copy samples
  `0.wav` - `9.wav` to `media/space-invaders/sounds`)

# Examples and media

- `examples/` groups programming examples by virtual computer. Open the source in the editor for that virtual computer,
  compile it and run the emulation. If the folder has a `README`, follow it. The examples in `altair8800/8080` and
  `altair8800/z80` are for the Altair 8800 with the 8080 and the Z80 CPU.
- `media/` groups ROMs, disk images and tapes by virtual computer. The `README` files in its directories describe them, and
  tell where to copy your own ROMs.
- `config/88-floppy/cpm-formats.yaml` lists CP/M disk formats. Run `bin/88-floppy --list-formats` on Linux or
  `bin\88-floppy.bat --list-formats` on Windows to see the available formats.

# License

This project is released under GNU GPL v3 license.

# Supported host platform

Currently supported are Linux and Windows. Mac is NOT supported, but it might work to some extent.

# Installation

Please follow the instructions on [project's web page](https://www.emustudio.net/download/).
To run emuStudio, use the script in the installation directory:

- On Linux: `./emuStudio`
- On Windows: `emuStudio.bat`

The script can be started from any directory. Relative paths of ROMs, disk images, tape images and sound samples in plugin
settings start in `media/` of the installation; absolute paths are used as they are. Text input files and output files (e.g.
recorded audio) start in the current directory. Options `--config-dir DIR` and `--plugins-dir DIR`, or environment variables `EMUSTUDIO_CONFIG_DIR` and
`EMUSTUDIO_PLUGINS_DIR`, select other directories with `config/` and with plugins.

Don't run the JAR file directly. The script sets the environment that windows and menus need on Linux.

