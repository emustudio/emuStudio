# <img src="resources/logo/website.svg" width="99" alt=""> Welcome to emuStudio

![emuStudio Build](https://github.com/emustudio/emuStudio/workflows/emuStudio%20Build/badge.svg)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](https://www.gnu.org/licenses/gpl-3.0)

[emuStudio](https://www.emustudio.net/) is a desktop application used for computer emulation and writing programs
for emulated computers. It extensible; it encourages developers to write their own computer emulators.

The main goal of emuStudio is to support the "compile-load-emulate" workflow, aiming at students or anyone to help to
learn about older but important computers or even abstract machines.

emuStudio is very appropriate for use at schools, e.g. when students are doing first steps in assembler, or when they
are taught about computer history. For example, emuStudio is used at
the [Technical University of Košice](http://www.fei.tuke.sk/en)
since 2007.

## Available emulators

* [MITS Altair8800](https://www.emustudio.net/documentation/user/altair8800/)

* [Manchester SSEM](https://www.emustudio.net/documentation/user/ssem/)

* [Random Access Machine (RAM)](https://www.emustudio.net/documentation/user/ram/)

* [Random Access Stored Program (RASP)](https://www.emustudio.net/documentation/user/rasp/)

* [BrainDuck (brainfuck interpreter)](https://www.emustudio.net/documentation/user/brainduck/)

## BIG THANKS

emuStudio was written based on existing emulators, sites and existing documentation of real hardware. For example:

Projects:
- [simh](http://simh.trailing-edge.com/) project, which was the main inspiration for Altair8800 computer
- [MAME](https://www.mamedev.org/) project, which helped with resolving a lot of bugs in a correct implementation of
  some 8080 and Z80 CPU instructions
- [RedCode Z80](https://github.com/redcode/Z80) project, for helping with correctly implementing some Z80 instructions
- [superzazu's Z80](https://github.com/superzazu/z80), includes test ROMs

Sites:
- [David Sharp's SSEM site](https://www.davidsharp.com/baby/), main inspiration for SSEM implementation
- [Esolang's BrainFuck site](https://esolangs.org/wiki/Brainfuck), main inspiration for Brainfuck implementation
- [DeRamp Altair](https://deramp.com/altair.html), more inspiration for Altair8800
- [Altair Clone](https://altairclone.com/), more inspiration for Altair8800
- [Study of techniques for emulation programming](http://www.xsim.com/papers/Bario.2001.emubook.pdf), emulation techniques classic
- [8080 instruction table](https://tobiasvl.github.io/optable/intel-8080/classic)
- [CLR home Z80 instructions table](https://clrhome.org/table/) 
- [Z80 Undocumented documented](http://www.z80.info/zip/z80-documented.pdf), undocumented behavior of Z80 CPU
- [Z80 undocumented](https://baltazarstudios.com/zilog-z80-undocumented-behavior/), another undocumented behavior of Z80 CPU

Discord:
- [Discord Emulation Development](https://discord.com/channels/465585922579103744/channel-browser)

## Getting started

At first, either compile or [download](https://www.emustudio.net/download/) emuStudio.
The prerequisite is to have installed **Java, at least version 11**
(download [here](https://www.oracle.com/java/technologies/javase-downloads.html)).

Then, unzip the tar/zip file (`emuStudio-xxx.zip`) and run it using command:

- On Linux / Mac

```
> ./emuStudio
```

- On Windows:

```
> emuStudio.bat
```

NOTE: Currently supported are Linux and Windows. Mac is NOT supported, but it might work to some extent.

### Run modes

| Command                         | Runs                                                                  |
|---------------------------------|-----------------------------------------------------------------------|
| `emuStudio`                     | with windows                                                          |
| `emuStudio --no-gui`            | in a terminal, with a text user interface                             |
| `emuStudio automation`          | automatic emulation, with windows                                     |
| `emuStudio automation --no-gui` | automatic emulation in a terminal                                     |

The text user interface needs a real terminal, so far not on Windows. Without `-cn`, `-cf` or `-ci` it asks for the
computer first. `F3` compiles, `F5` runs, `F6` pauses, `F7` steps, `F10` quits, `F12` switches between windows and
`Escape` closes plugin windows and dialogs; the focused control shows its key at the bottom. The log goes to
`logs/emuStudio.log`. Plugins that need pixels (graphical displays) can't show their windows there.

Automation compiles the input file (`-i FILE`), resets the computer and runs it. Choose the computer with `-cn`, `-cf`
or `-ci` before `automation`. The CPU starts at the address given by `-p`/`--program-location`, or else at the entry
point of the compiled program. Standard input and output belong to the emulated computer: every plugin reads the whole
input, and the log goes to standard error. For example:

```
> printf 'abc' | ./emuStudio -cn "MITS Altair8800" -i program.asm automation --no-gui > output.txt
```

The exit code is 0 if the program ended normally or was stopped after the time limit, 1 if the compilation or emulation
failed, and 2 if the command line is wrong.

For more information, please read [user documentation](https://www.emustudio.net/documentation/user/introduction/).

## Contributing

Anyone can contribute. Before start, please read
[developer documentation](https://www.emustudio.net/documentation/developer/introduction/),
which includes information like:

- Which tools to use and how to set up the environment
- How to compile emuStudio and prepare local releases
- Which git branch to use
- Code architecture, naming conventions, best practices

### Building with local sibling projects

The normal build (`./gradlew build`) uses the emuLib, Edigen and CPU test suite versions declared in Gradle.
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

### Plugins

Each plugin JAR describes itself in `META-INF/emustudio/plugin.yaml`. emuStudio reads this file to list the plugin
and to load its main class. A JAR with a missing or invalid descriptor is listed as broken, with the reason.

Settings declared in the descriptor get a page in the Settings dialog (Emulation → Settings, or double-click a plugin
in the computer editor). The values are stored in the `settings` table of the plugin in the computer configuration;
lists are TOML arrays. Settings which the plugin does not declare are logged as warnings and left in the file.

A plugin finds the contexts of other plugins through its connections. A connection may have a context ID at each end,
stored in `from_port` and `to_port`; a missing key means `default`. IDs tell apart connections to the same kind of
context, for example the input and output tapes of the RAM machine. To set them in the computer editor, double-click a
connection. A plugin whose required contexts are missing or connected more than once gets a warning badge; hover over
it to see what is wrong. The computer can still be saved.

The plugins return to the build one computer at a time as they move to the new emuLib
([#734](https://github.com/emustudio/emuStudio/issues/734)). The SSEM computer is back; the others are left out until
they move. The application tests use the plugins of a small
Altair 8800: `as-8080`, `8080-cpu`, `byte-mem` and `88-sio`.

The root `build.gradle` configures every plugin included in `settings.gradle` as `:plugins:<type>:<name>`. The
application bundles it as `<type>/<name>.jar`. emuLib, SLF4J, jcip-annotations and the ANTLR runtime are provided by
emuStudio, so they are only `compileOnly`. The project version and year replace `@project.version@` and
`@today.year@` in `plugin.yaml`. The `build.gradle` of a plugin adds only what is special, for example ANTLR or the
Edigen Gradle plugin.

### Related projects

There exist some additional projects, which are used by emuStudio, useful for contributors:

- [emuLib](https://github.com/emustudio/emuLib) - a shared runtime library
- [Edigen](https://github.com/emustudio/edigen) - instruction decoder and disassembler generator
- [Edigen Gradle plugin](https://github.com/emustudio/edigen-gradle-plugin) - Edigen Gradle plugin
- [CPU testing suite](https://github.com/emustudio/cpu-testsuite) - a JUnit-based test suite for comfortable testing of CPU
  plugins
- [emuStudio website](https://github.com/emustudio/emustudio.github.io) - emuStudio website
