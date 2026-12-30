# <img src="resources/logo/website.svg" width="99" alt=""> emuStudio

[![emuStudio release
version](https://img.shields.io/github/v/release/emustudio/emuStudio?label=emuStudio)](https://github.com/emustudio/emuStudio/releases/latest)
![emuStudio Build](https://github.com/emustudio/emuStudio/workflows/emuStudio%20Build/badge.svg) [![License: GPL
v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](https://www.gnu.org/licenses/gpl-3.0)

[emuStudio](https://www.emustudio.net/) is a desktop application for emulating historic and abstract computers, and for
writing and debugging programs for them. You write a program in the built-in editor, compile it, load it into the
emulated computer, and follow it in the debugger.

Compilers, CPUs, memories and devices are plugins. You connect them into a virtual computer in a schema editor, or write
your own with the [plugin API](https://www.emustudio.net/documentation/developer/introduction/).

emuStudio suits courses of assembly language and computer history. The
[Technical University of Košice](http://www.fei.tuke.sk/en) has used it since 2007.

## What is included

- Source code editor, debugger, and schema editor of virtual computers
- Text user interface for terminals, and automation for scripts
- Compiler, CPU, memory and device plugins of the computers below
- Command-line compilers and disk image tools in `bin/`
- Example programs in `examples/`, and ROMs, a CP/M 2.2 disk and tapes in `media/`

### Virtual computers

- [MITS Altair 8800](https://www.emustudio.net/documentation/user/altair8800/) (8080 and Z80 configurations)
- [Manchester SSEM](https://www.emustudio.net/documentation/user/ssem/), "the Baby"
- [Random Access Machine (RAM)](https://www.emustudio.net/documentation/user/ram/)
- [Random Access Stored Program (RASP)](https://www.emustudio.net/documentation/user/rasp/)
- [BrainDuck](https://www.emustudio.net/documentation/user/brainduck/), a computer which runs Brainfuck programs
- [ZX Spectrum](https://www.emustudio.net/documentation/user/zxspectrum/) 16K, 48K, +, 128K, +2, +2A, +2B and +3, and
  the compatible Pentagon 128K, Timex TC2048 and Didaktik Gama '89
- IBM PC/XT (5160) with 8088, optional 8087, CGA or MDA display, floppy and fixed disks, serial and printer ports
- [Space Invaders](https://www.emustudio.net/documentation/user/spaceinvaders/) arcade game

ROMs of the ZX Spectrum models are included. Amstrad have kindly given their permission for the redistribution of their
copyrighted material but retain that copyright. IBM PC/XT starts with
[GLaBIOS](https://github.com/640-KB/GLaBIOS), a free BIOS. emuStudio does not include ROMs of
[Pentagon 128K](application/src/main/files/media/pentagon-128k/README.md),
[Space Invaders](application/src/main/files/media/space-invaders/README.md) and the fixed disk adapter of
[IBM PC/XT](application/src/main/files/media/ibm-pc-xt/README.md); the links list the files and where to copy them.

## Getting started

1. [Download emuStudio](https://www.emustudio.net/download/), or [build it from source](#building).
2. Install or unpack it:
   - Linux: unpack the portable archive and run `emuStudio/bin/emuStudio`.
   - Linux with [Flatpak](https://flatpak.org/setup/): run `flatpak install --user emuStudio-linux-x64.flatpak`, then
     `flatpak run net.emustudio.emuStudio`.
   - Windows: run the `.exe` installer. It does not need administrator rights.
   - macOS: open the `.pkg` for Apple Silicon or Intel. If macOS blocks it, follow
     [Apple's instructions](https://support.apple.com/en-us/102445).
   - Archives without Java (`emuStudio.zip`, `emuStudio.tar`): install Java 11 or newer, unpack the archive and run
     `./emuStudio`, or `emuStudio.bat` on Windows.
3. Choose a virtual computer, and open a program from `examples/`.

The Windows and macOS installers copy `emuStudio.toml` and `config/` to `%APPDATA%\emuStudio` or
`~/Library/Application Support/emuStudio`, and examples and media to `Documents/emuStudio`. Updates add new files and
keep the files you changed.

The [user documentation](https://www.emustudio.net/documentation/user/introduction/) describes the application and each
virtual computer.

### Run modes

| Command                         | Runs                                      |
|---------------------------------|-------------------------------------------|
| `emuStudio`                     | with windows                              |
| `emuStudio --no-gui`            | in a terminal, with a text user interface |
| `emuStudio automation`          | automatic emulation, with windows         |
| `emuStudio automation --no-gui` | automatic emulation in a terminal         |

Select the virtual computer by its name (`-cn`), computer config file (`-cf`) or index (`-ci`); `--computers-list`
prints the names and indexes. `--help` prints all options.

#### Text user interface

The text user interface needs a real terminal, and does not work on Windows yet. If you do not select a virtual
computer, it asks for one. Graphical displays are drawn by colored ASCII characters. Text on them is readable, but
some lines are missing if the window is too small. The schema editor, recording of videos and keyboards on the screen
need the graphical interface. The log goes to `logs/emuStudio.log` in the current directory.

| Key      | Action                          |
|----------|---------------------------------|
| `F3`     | compile                         |
| `F5`     | run                             |
| `F6`     | pause                           |
| `F7`     | step                            |
| `F10`    | quit                            |
| `F11`    | display over the whole terminal |
| `F12`    | switch between windows          |
| `Escape` | close a plugin window or dialog |

The bottom line shows the key of the focused control.

A screen which takes keys, such as ADM-3A or ZX Spectrum, gets all other keys, including `Escape`. `Shift+Tab` leaves
the screen for the buttons of its window; `Tab` and arrows move between them, and `Escape` closes the window.

The Program tab has an editor of the source code, without colors of tokens. `Tab` writes a tab there; `Escape` or
`Shift+Tab` leaves the editor.

| Key                          | Action in the Program tab         |
|------------------------------|-----------------------------------|
| `Ctrl+N`, `Ctrl+O`, `Ctrl+S` | new file, open, save              |
| `Ctrl+Z`, `Ctrl+Y`           | undo, redo                        |
| `Ctrl+X`, `Ctrl+C`, `Ctrl+V` | cut, copy, paste (not outside)    |
| `Ctrl+F`, `Ctrl+G`, `Ctrl+R` | find, find next, replace all      |
| `Shift+F3`                   | load the compiled program         |

#### Automation

Automation compiles the input file (`-i`), resets the virtual computer and runs the program. Put `-i` and the computer
selection before `automation`:

```bash
printf 'abc' | ./emuStudio -cn "MITS Altair8800" -i program.asm automation --no-gui > output.txt
```

The CPU starts at the entry point of the compiled program, or at the address given by `--program-location`. `--waitmax`
limits the time of the emulation in milliseconds. With `--no-gui`, standard input and output belong to the virtual
computer: every plugin reads the whole input, and the log goes to standard error.

`--format` selects the output file of the compiler by its extension, for example `bin`. `--set` changes a plugin setting
for this run only, and can be repeated:

```bash
./emuStudio -cn "MITS Altair8800 (Z80)" -i game.asm automation --format tzx --set 'compiler.tape_name="GAME"'
```

The setting belongs to `compiler`, `cpu`, `memory`, or `device:` followed by the index, name or ID of a device. The value
is a TOML literal, so quote texts.

| Exit code | Meaning                                                       |
|-----------|---------------------------------------------------------------|
| 0         | the program ended normally, or was stopped by the time limit  |
| 1         | the compilation or emulation failed                           |
| 2         | the command line is wrong                                     |

### Configuration and plugin directories

emuStudio looks for computer configurations and plugins in its installation directory. Choose other directories, for
example, to keep your configurations when you upgrade:

| Option              | Environment variable    | Directory contains                               |
|---------------------|-------------------------|--------------------------------------------------|
| `--config-dir DIR`  | `EMUSTUDIO_CONFIG_DIR`  | `emuStudio.toml` and `config/`                   |
| `--plugins-dir DIR` | `EMUSTUDIO_PLUGINS_DIR` | `compiler/`, `cpu/`, `memory/` and `device/`     |

The option takes precedence over the variable, and the variable over the copy made by an installer. A new configuration directory has no computer configurations; copy
`config/` from the installation to get the bundled ones.

Relative paths of ROMs, disk images, tape images and sound samples in plugin settings always start in `media/` of the
installation.

## Contributing

Anyone can contribute. Start with the
[developer documentation](https://www.emustudio.net/documentation/developer/introduction/), which describes the tools,
branches, architecture and conventions.

### Building

Install JDK 11 or newer and run (on Windows, use `gradlew.bat`):

```bash
./gradlew build
```

To try the application, create an installation in `application/build/install/emuStudio/`:

```bash
./gradlew :application:installDist
```

`./gradlew :application:distZip :application:distTar` creates release archives in `application/build/distributions/`.

#### Packages with Java

Packages for an operating system must be built on it. Gradle needs to find JDK 21; the Windows installer also needs
WiX 3.

| System  | Application image | Its test             | Package in `application/build/installers/` |
|---------|-------------------|----------------------|--------------------------------------------|
| Linux   | `packageLinux`    | `testLinuxPackage`   | `archiveLinuxImage`                        |
| Windows | `packageWindows`  | `testWindowsPackage` | `packageWindowsInstaller`                  |
| macOS   | `packageMacOS`    | `testMacOSPackage`   | `packageMacOSInstaller`                    |

For example, `./gradlew :application:archiveLinuxImage`. [application/packaging/](application/packaging) contains the
build of these packages and the scripts which copy the files for the user.

To build and run a development Flatpak:

```bash
flatpak-builder --user --install-deps-from=flathub --force-clean --install \
  build-flatpak application/packaging/flatpak/net.emustudio.emuStudio.yml
flatpak run net.emustudio.emuStudio
```

The Flatpak launcher copies the user files to `~/.var/app/net.emustudio.emuStudio/config/emustudio` and `Documents/emuStudio`.

### Building with local sibling projects

The build uses the emuLib, Edigen and CPU test suite versions declared in Gradle.
To try changes in a sibling project without publishing it, point the build at its local checkout:

```bash
./gradlew build -PemuLibPath=../emuLib -PcpuTestSuitePath=../cpu-testsuite \
  -PedigenPluginPath=../edigen-gradle-plugin -PedigenPath=../edigen
```

- `emuLibPath` replaces `net.emustudio:emulib`.
- `cpuTestSuitePath` replaces the CPU test suite used by the CPU plugin tests.
- `edigenPath` replaces `net.emustudio:edigen`, also inside the Edigen Gradle plugin.
- `edigenPluginPath` provides the Edigen Gradle plugin. It is used only by plugins that apply the plugin ID the
  checkout defines.

Use only the options you need. Including emuLib from source requires Gradle to run on JDK 17 or later.

### Sister projects

emuStudio uses these projects:

- [emuLib](https://github.com/emustudio/emuLib), library with the plugin API and shared utilities
- [Edigen](https://github.com/emustudio/edigen), generator of instruction decoders and disassemblers for CPU plugins
- [Edigen Gradle plugin](https://github.com/emustudio/edigen-gradle-plugin), runs Edigen in the build
- [CPU testing suite](https://github.com/emustudio/cpu-testsuite), framework for tests of CPU instructions
- [emuStudio website](https://github.com/emustudio/emustudio.github.io), source of the website and documentation

## Documentation

- User documentation: <https://www.emustudio.net/documentation/user/introduction/>
- Developer documentation: <https://www.emustudio.net/documentation/developer/introduction/>
- Architecture: [`docs/index.adoc`](docs/index.adoc); `./gradlew doc` generates HTML in `docs/output/`
- Contributing guide: [`CONTRIBUTING.md`](CONTRIBUTING.md)
- Terms used in emuStudio: [`GLOSSARY.md`](GLOSSARY.md)
- Release notes: [`RELEASES.md`](RELEASES.md)

## Acknowledgements

emuStudio could not exist without the people who share their emulators, documentation and research. Thank you!

**Altair 8800 and CP/M**

- [SIMH](http://simh.trailing-edge.com/), the main inspiration for the Altair 8800; its boot loader is bundled
- [DeRamp](https://deramp.com/altair.html) and [Altair Clone](https://altairclone.com/), Altair documentation and
  software
- [Peter Schorn's Altair page](https://schorn.ch/altair.html), CP/M disk images
- [VT100.net](https://vt100.net/), documentation of DEC terminals

**8080 and Z80 CPUs**

- [MAME](https://www.mamedev.org/), [redcode/Z80](https://github.com/redcode/Z80) and
  [ZX-Poly](https://github.com/raydac/zxpoly), correct behavior of many instructions
- [Decoding Z80 opcodes](http://www.z80.info/decoding.htm), the basis of the instruction decoders
- Instruction tables of [8080](https://tobiasvl.github.io/optable/intel-8080/classic) and
  [Z80](https://clrhome.org/table/)
- Undocumented behavior of Z80: [The Undocumented Z80 Documented](http://www.z80.info/zip/z80-documented.pdf),
  [Baltazar Studios](https://baltazarstudios.com/zilog-z80-undocumented-behavior/) and
  [Z80Decoder](https://github.com/hoglet67/Z80Decoder/wiki/Undocumented-Flags)
- CPU tests: [Patrik Rak's z80test](https://github.com/raxoft/z80test),
  [ZX Spectrum Next tests](https://github.com/MrKWatkins/ZXSpectrumNextTests) and
  [superzazu/z80](https://github.com/superzazu/z80)

**Other computers**

- [David Sharp's SSEM site](https://www.davidsharp.com/baby/), the main inspiration for the SSEM
- [Esolang wiki](https://esolangs.org/wiki/Brainfuck), the main inspiration for BrainDuck
- [World of Spectrum](https://worldofspectrum.org/faq/reference/48kreference.htm), ZX Spectrum technical reference

**Emulation in general**

- [Study of the techniques for emulation programming](http://www.xsim.com/papers/Bario.2001.emubook.pdf) by Victor Moya
  del Barrio
- [Emulation Development](https://discord.com/channels/465585922579103744/channel-browser) community on Discord
