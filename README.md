# <img src="resources/logo/website.svg" width="99" alt=""> emuStudio

[![emuStudio release version](https://img.shields.io/github/v/release/emustudio/emuStudio?label=emuStudio)](https://github.com/emustudio/emuStudio/releases/latest)
![emuStudio Build](https://github.com/emustudio/emuStudio/workflows/emuStudio%20Build/badge.svg)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](https://www.gnu.org/licenses/gpl-3.0)

[emuStudio](https://www.emustudio.net/) is a modular desktop application for emulating historic and teaching-oriented
computers and for writing, loading, and debugging programs for them ("compile, load, emulate" workflow). It is built
around a plugin model, so compilers, CPUs, memories, and devices can be combined into complete virtual computers.

emuStudio is used both as a learning tool, but also as a base for emulator development, providing well-documented and
rich SDK. Many virtual computers emulate a complete system with cycle accuracy and can run original games or software.

emuStudio is very appropriate for use at schools as teaching tool. For example, emuStudio is used at
the [Technical University of Košice](http://www.fei.tuke.sk/en) since 2007.

## What is included

- Desktop application with computer schema editor, source code editor and emulation debugger
- CLI entry point for launching configured virtual computers and running automation
- Official compiler, CPU, memory, and device plugins
- Bundled computer config files and example files shipped with the distribution

### Bundled virtual computers

- [MITS Altair 8800](https://www.emustudio.net/documentation/user/altair8800/) (8080 and Z80 configurations)
- [Manchester SSEM](https://www.emustudio.net/documentation/user/ssem/)
- [Random Access Machine (RAM)](https://www.emustudio.net/documentation/user/ram/)
- [Random Access Stored Program (RASP)](https://www.emustudio.net/documentation/user/rasp/)
- [BrainDuck](https://www.emustudio.net/documentation/user/brainduck/), a teaching virtual computer for Brainfuck
- [ZX Spectrum 48K + AY](https://www.emustudio.net/documentation/user/zxspectrum48k/)
- [Space Invaders](https://www.emustudio.net/documentation/user/spaceinvaders/)
- [IBM PC/XT (5160)](docs/ibm-pc-xt.md) (8088, CGA or MDA, PC DOS boot)

Bundled computer config files live in [`application/src/main/files/config`](application/src/main/files/config).

The IBM PC/XT (5160) includes an optional Intel 8087 device, disabled by default.
Select **Install Intel 8087** in the device settings and reopen the virtual computer.
You can also set `enabled = true` in the `i8087` section of `IBMPCXT5160.toml` or pass
`--set device:i8087.enabled=true` to automation. Open the device window to inspect
the stack, control and status words, and exceptions.

The 8087 uses guest clocks for BUSY and memory transfers. Instruction timings and
transcendental results are approximations of the original chip.

## Getting started

[Download emuStudio](https://www.emustudio.net/download/) or [build it from source](#building-and-contributing).
Release packages include Java:

- **Linux.** Unpack the portable archive from [GitHub Releases](https://github.com/emustudio/emuStudio/releases)
  and run `emuStudio/bin/emuStudio`.
- **Windows.** Run the `.exe` installer. It installs emuStudio for your user account, without administrator
  rights, and adds it to the Start menu.
- **macOS.** Open the `.pkg` for Apple Silicon or Intel. For an unnotarized build, follow
  [Apple's instructions for opening apps from unknown developers](https://support.apple.com/en-us/102445).

The installers copy the computer config files and `emuStudio.toml` to `%APPDATA%\emuStudio` on Windows or
`~/Library/Application Support/emuStudio` on macOS. They copy the examples and media to `Documents/emuStudio`.
Updates add new files and keep the files you changed. The portable archive uses its own folders.

Older release archives require Java 11 or newer. Unpack them and run `./emuStudio` on Linux or
`emuStudio.bat` on Windows. Useful CLI entry points:

```bash
./emuStudio --help
./emuStudio --computers-list
./emuStudio automation --help
```

## Building and contributing

With an installed JDK 11, run:

```bash
./gradlew build
```

Gradle uses the Java 11 toolchain for compilation and tests. The Swing tests use Cacio.

CI builds with published dependencies. The normal build uses the emuLib, Edigen,
and CPU test helper versions declared in Gradle.
When changing a sibling project, substitute the local sources you need. Including emuLib source requires
JDK 17 or later to run Gradle. Keep JDK 11 available for compilation and tests. For example, with Gradle running on JDK
21:

```bash
./gradlew build -PemuLibPath=../emuLib -PcpuTestSuitePath=../cpu-testsuite \
  -PedigenPluginPath=../edigen-gradle-plugin -PedigenPath=../edigen
```

Create a development installation and archives:

```bash
./gradlew :application:installDist :application:distZip :application:distTar
```

On Windows, use `gradlew.bat`. Launch from `application/build/install/emuStudio/` or unpack an archive from
`application/build/distributions/`.

Build a portable application image on the target operating system with JDK 21 available to Gradle.
On Linux, build and launch it with:

```bash
./gradlew :application:packageLinux
application/build/native/linux/emuStudio/bin/emuStudio
```

On Windows, run:

```powershell
.\gradlew.bat :application:packageWindows
.\application\build\native\windows\emuStudio\emuStudio.exe
```

Double-click `emuStudio.exe` to open the GUI alongside a console window. Run the same executable from
a terminal with arguments such as `--help` or `automation --no-gui`. Keep the image directory together
when moving or sharing it so the launcher can find the bundled Java runtime.

On macOS, build on an Apple Silicon or Intel Mac to match the target architecture:

```bash
./gradlew :application:packageMacOS
open application/build/native/macos/emuStudio.app
```

Open `emuStudio.app` in Finder for the GUI. For terminal commands, run
`application/build/native/macos/emuStudio.app/Contents/MacOS/emuStudio` with the usual arguments.

The `:application:testLinuxPackage`, `:application:testWindowsPackage`, and `:application:testMacOSPackage`
tasks check headless automation through the native launchers.

Build the release packages on their target platforms with `:application:archiveLinuxImage`,
`:application:packageWindowsInstaller` (WiX 3 required), or `:application:packageMacOSInstaller`.
Find the resulting archive, EXE, or PKG in `application/build/installers/`. The installer scripts in
`packaging/windows` and `packaging/macos` copy the user files.

Build and install a development Flatpak from the checkout. Gradle downloads dependencies during this build.
After each install or update, the Flatpak launcher copies the user files to
`~/.var/app/net.emustudio.emuStudio/config/emustudio` and `Documents/emuStudio`:

```bash
flatpak-builder --user --install-deps-from=flathub --force-clean --install \
  build-flatpak packaging/flatpak/net.emustudio.emuStudio.yml
flatpak run net.emustudio.emuStudio
```

### Related projects

There are several related projects used by emuStudio that contributors should be familiar with:

- [emuLib](https://github.com/emustudio/emuLib), shared runtime library (defines plugins API, common data structures,
  and utilities)
- [Edigen](https://github.com/emustudio/edigen), instruction decoder and disassembler generator (used for CPU plugins)
- [Edigen Gradle plugin](https://github.com/emustudio/edigen-gradle-plugin)
- [CPU testing suite](https://github.com/emustudio/cpu-testsuite), framework for writing and running CPU instruction
  tests
- [emuStudio website](https://github.com/emustudio/emustudio.github.io), source for the project website and
  user/developer documentation

## Documentation

- User documentation: <https://www.emustudio.net/documentation/user/introduction/>
- Contributing guide: [`CONTRIBUTING.md`](CONTRIBUTING.md)
- Developer documentation: <https://emustudio.github.io/documentation/developer/getting_started/contributing>
- Release notes: [`RELEASES.md`](RELEASES.md)

## Acknowledgements

emuStudio builds on documentation, research, and emulator work from projects and communities such as:

- [simh](http://simh.trailing-edge.com/)
- [MAME](https://www.mamedev.org/)
- [David Sharp's SSEM site](https://www.davidsharp.com/baby/)
- [Esolang's Brainfuck site](https://esolangs.org/wiki/Brainfuck)
- [DeRamp Altair](https://deramp.com/altair.html)
- [Altair Clone](https://altairclone.com/)
- [Study of techniques for emulation programming](http://www.xsim.com/papers/Bario.2001.emubook.pdf)
- [Intel 8080 instruction table](https://tobiasvl.github.io/optable/intel-8080/classic)
- [ZX-Poly emulator](https://github.com/raydac/zxpoly)
- [Patrik Rak's z80 test suite](https://github.com/raxoft/z80test)
- [ZXSpectrum Next tests](https://github.com/MrKWatkins/ZXSpectrumNextTests/tree/develop)

...and many more! Thanks to all the emulator developers, documenters, and researchers who have shared their work and
made projects like emuStudio possible.
