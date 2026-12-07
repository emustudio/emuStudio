# Welcome to emuStudio

[emuStudio](https://www.emustudio.net/) is a desktop application used for computers emulation and writing programs
for virtual computers. It extensible; it encourages developers to write their own computer emulators.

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

* [ZX Spectrum 48K + AY](https://www.emustudio.net/documentation/user/zxspectrum48k/) (requires a ROM)

* [Space Invaders](https://www.emustudio.net/documentation/user/spaceinvaders/) (requires arcade ROMs)

# Examples and media

- `examples/` groups programming examples by virtual computer. Open the source in
  the editor for that virtual computer, then follow the instructions in the same folder.
- `media/` groups files to load by virtual computer. The Altair 8800 SIMH boot loader
  is in `media/altair8800/boot/`. Put your Space Invaders sound samples in
  `media/space-invaders/sounds/`.
- `config/88-dcdd/cpm-formats.toml` lists CP/M disk formats. From the installation
  directory, run `bin/88-dcdd --list-formats` on Linux or
  `bin\88-dcdd.bat --list-formats` on Windows to see the available formats.

# License

This project is released under GNU GPL v3 license.

# Supported host platform

The distributed launchers support Linux and Windows. macOS operation has not been verified for this development version.

# Installation

Please follow the instructions on [project's web page](https://www.emustudio.net/download/).
Install Java 11 or later, then run the launcher from the unpacked distribution directory:

- Linux: `./emuStudio`
- Windows: `emuStudio.bat`

