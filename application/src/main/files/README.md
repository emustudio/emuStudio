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

Run the packaged launcher with `automation --no-gui` from your working directory. Select a bundled computer with
`--computer-name` or load a TOML file with `--computer-file`. Use `--computers-list` to see the bundled names.

```sh
/path/to/emuStudio automation --no-gui --computer-name BrainDuck \
  --input-file echo.b \
  --set 'device:VT100-terminal.inputFileName="input.bin"' \
  --set 'device:VT100-terminal.outputFileName="echo.bin"'
```

`--input-file` compiles source with the selected computer's compiler. Omit it to boot from a memory image or
configured device media. Media boot requires the guest's bootstrap code in ROM or RAM. Use `--program-location`
to choose the CPU start address explicitly, for example `--program-location 0xC000`.

## Plugin settings

Repeat `--set TARGET.KEY=VALUE` for each override. Targets are `compiler`, `cpu`, `memory`, or
`device:SELECTOR`. A device selector is its unique TOML `name`, its TOML `id`, or its zero-based position among
`[[DEVICE]]` entries. For bundled RAM, device 0 is storage, device 1 is input, and device 2 is output.
For bundled RASP, devices 0 and 1 are input and output.

Values use TOML literals. Quote strings inside the assignment, use `true` or `false` for booleans, and use
numbers or arrays of strings where the plugin expects them. Quote the full assignment for your shell when
necessary. The last occurrence of a setting wins. The launcher applies overrides before constructing plugins
and keeps them in memory for the run. A key must be read by the selected plugin during startup or compilation.

File paths resolve against the process working directory. The package resolves bundled configurations and
plugin JARs from its installation directory by default. `--config-dir` and `--plugins-dir` can set those
base directories.

## Memory images

| Memory plugin | Settings and format |
| --- | --- |
| `byte-mem` | `imageNameN`, `imageAddressN`, `imageBankN`. Use consecutive indices starting at 0. For raw bytes, including `.rom`, set a byte address. Intel HEX and Spectrum TAP/TZX CODE blocks carry their own addresses. Bank defaults to 0. Addresses at or above `commonBoundary` use shared memory. |
| `ram-mem` | `imageName0` loads a compiler-generated `.bram` program at its stored addresses. |
| `rasp-mem` | `imageName0` loads a compiler-generated `.brasp` program and its entry point. For data alongside a program, use `dataFileName` and `dataAddress` with one signed integer per UTF-8 line. Decimal and `0x`-prefixed hexadecimal are supported. |
| `ssem-mem` | `imageName0` loads a compiler-generated `.bssem` program and its entry line. For data alongside a program, use `dataFileName` and `dataAddress` with raw four-byte words in SSEM memory order. The address is a byte offset aligned to four bytes. |

Memory images load during plugin initialization before the initial machine reset and optional compilation.
Compilation can replace image contents. RASP and SSEM data files overlay memory after compilation and the CPU
reset, before guest execution. `dataAddress` defaults to 0. The compiler's entry point takes precedence over
an image entry point when you compile source. `--program-location` takes precedence over both.

## Device files

| Plugin or output | Settings and format |
| --- | --- |
| VT100 and ADM-3A terminals | `inputFileName` and `outputFileName` carry raw bytes. If omitted, the terminal looks for `vt100-terminal.in` or `adm3A-terminal.in` and captures output in the matching `.out`. The default input file may be absent. |
| Altair 88-PTR/PTP | `readerFileName` and `punchFileName` attach raw paper-tape bytes. |
| Altair 88-DCDD | `imageN` mounts a writable raw floppy image in drive N. Set `sectorSizeN` and `sectorsPerTrackN` if needed. |
| Altair 88-HDSK | `imageN` attaches a raw disk image. The bundled MITS controller numbers its platters from 0 to 7, with removable and fixed platters alternating. Use `readOnlyN=true` to write-protect a platter. |
| RAM and RASP tapes | `inputFileName` reads one symbol per UTF-8 line. RAM accepts strings and numbers. RASP uses integers. Input replaces the tape contents after CPU reset. `outputFileName` logs changes as `position value` lines. Other headless tapes default to a file named from their tape title. |
| SSEM result | `cpu.snapshotFileName` writes registers and all memory words in text. Defaults to `ssem.out`. |
| Space Invaders | `controlsFileName` reads one held control per UTF-8 line. Names are `COIN`, `START_1`, `START_2`, `FIRE`, `LEFT`, `RIGHT`, and `TILT`. `screenFileName` saves the final 224 × 256 PNG. `audioFileName` captures PCM using supplied `0.wav` through `9.wav` samples in `soundSamplesDirectory`. |
| ZX Spectrum audio tape | `inputFileName` starts playback of a TAP or TZX file. Use the existing `automationEvents` string array for scheduled load and play events. |
| ZX Spectrum ULA | `screenFileName` writes the final 6,912-byte Spectrum `.scr` screen. `audioFileName` captures beeper PCM. |
| ZX Spectrum AY | `audioFileName` captures AY PCM. |

PCM captures use 48 kHz stereo signed 16-bit little-endian samples. The launcher opens output paths with
replacement semantics and flushes and closes files during shutdown. Create parent directories first and use
distinct input and output paths. Writable disk images change in place. A failed run can leave empty or partial
output files. Compilers write their compiled artifacts beside the source as usual.

## Exit status

| Status | Meaning |
| --- | --- |
| 0 | Guest stopped normally, reported a breakpoint stop, or reached the requested `--waitmax MILLIS` limit. The console records `NORMAL_STOP`, `BREAKPOINT`, or `TIMED_OUT`. With no limit, the launcher waits for the guest to stop. |
| 1 | Setup, compilation, guest execution, capture, or cleanup failed. Check the console diagnostics. |
| 2 | The command line parser rejected an option or its arguments. |
| 130 or 143 on Unix | SIGINT or SIGTERM cancelled a running session. The shutdown hook stops the CPU and closes outputs before exit. |

