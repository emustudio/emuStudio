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

* [ZX Spectrum 48K + AY](https://www.emustudio.net/documentation/user/zxspectrum48k/) (requires a ROM)

* [Space Invaders](https://www.emustudio.net/documentation/user/spaceinvaders/) (requires arcade ROMs)

# License

This project is released under GNU GPL v3 license.

# Supported host platform

The distributed launchers support Linux and Windows. macOS operation has not been verified for this development version.

# Installation

Please follow the instructions on [project's web page](https://www.emustudio.net/download/).
Install Java 11 or later, then run the launcher from the unpacked distribution directory:

- Linux: `./emuStudio`
- Windows: `emuStudio.bat`

# Headless automation

Select a computer with `--computer-name` or `--computer-file`. Provide source with `--input-file` or omit it
to run code already loaded by the computer configuration.

```sh
./emuStudio automation --no-gui --computer-name BrainDuck \
  --input-file echo.b \
  --set 'device:VT100-terminal.inputFileName="input.bin"' \
  --set 'device:VT100-terminal.outputFileName="echo.bin"'
```

Repeat `--set TARGET.KEY=VALUE` for each setting. Targets are `compiler`, `cpu`, `memory`, or
`device:SELECTOR`. Use a unique device name, its TOML ID, or its zero-based position among
`[[DEVICE]]` entries. Values use TOML syntax. The last override for a key wins and applies only to that run.
Relative file paths resolve from the working directory.

| Plugin | File settings |
|---|---|
| Byte memory | `imageNameN`, `imageAddressN`, and optional `imageBankN`. Images load before reset and compilation. |
| VT100 and ADM-3A | `inputFileName` and `outputFileName`. |
| Altair 88-PTR/PTP | `readerFileName` and `punchFileName` for raw tape bytes. |
| Abstract tape | `inputFileName` reads one symbol per UTF-8 line after reset. `outputFileName` records `position value` lines. RAM uses devices 1 and 2 for input and output. RASP uses 0 and 1. |
| SSEM CPU | `snapshotFileName` selects the text snapshot path. |

Capture files replace existing files at their paths. Writable disk images change in place. Exit `0`
includes normal stops and `--waitmax` time limits. Check `logs/automation.log` for the run result.

