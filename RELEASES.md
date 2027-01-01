# Version 0.52 (unreleased)

## Before you upgrade

- Plugins for older versions do not work. Plugins now need emuLib 13 and describe themselves in
  `META-INF/emustudio/plugin.yaml`.
- Many plugin settings have new names, and lists are TOML arrays. Start from the bundled computer configurations instead
  of copying old ones.
- Relative paths of ROMs, disk images, tape images and sound samples in plugin settings start in `media/` of the
  installation.
- Examples are in `examples/<computer>`; boot loaders, disk images and tapes are in `media/<computer>`.
- Compiling no longer loads the program into memory. Click "Load to" in the compiler output. Automation still loads it.

## New virtual computers

- IBM PC/XT (5160)
- Space Invaders
- ZX Spectrum 16K, 48K (Issue 2, Issue 3, NTSC, and one with an AY sound chip), +, 128K, +2, +2A, +2B and +3
- Pentagon 128K, Timex TC2048 and Didaktik Gama '89

emuStudio does not include ROMs of [Space Invaders](application/src/main/files/media/space-invaders/README.md),
[Pentagon 128K](application/src/main/files/media/pentagon-128k/README.md) and the fixed disk adapter of
[IBM PC/XT](application/src/main/files/media/ibm-pc-xt/README.md); the links list the files and where to copy them.

## Bundled media

- CP/M 2.2 boot disk for Altair 8800, in drive A of both configurations
- ROMs of ZX Spectrum models, with the permission of Amstrad
- OpenSE BASIC, a free ROM; Timex TC2048 and Didaktik Gama '89 use it instead of their original ROMs
- GLaBIOS, a free BIOS of IBM PC/XT
- tests of CPU and hardware: z80test, ZEXDOC and ZEXALL, ZX Diagnostics
- Brainfuck examples `sierpinski.b`, `life.b` and `tictactoe.b` by Daniel B. Cristofani

## Application

- new look (FlatLaf) with a light and a dark theme, see View -> Theme; SVG icons, sharp on HiDPI screens
- Settings dialog for all plugins of the virtual computer, grouped by their type, with search; explanations are in gray
  below the settings
- Settings: numbers accept all formats, e.g. `0xFF`, `FFh`, `0b101`, `77o`; addresses and ports are shown in hexadecimal
- Settings: windows of all plugins can be always on top (also the pin in the window turns it on), and can be shown when
  the virtual computer opens
- file dialogs start in the directory used last time
- long names of files are shortened in the middle, the tooltip shows the full path
- a program without an entry point starts at address 0
- loading a compiled program can be repeated and does not reset the virtual computer
- loading a program to the memory pauses the running virtual computer
- Compile saves all changed files, so that included files are up to date
- projects: a folder with `project.emu` names the main file; Compile compiles it from any tab. See the Project menu;
  the last project opens again at startup
- peripheral devices of the same kind are named by their role, e.g. "Abstract tape (Input tape)"
- a missing or invalid file in plugin settings, e.g. a ROM or a disk image, does not prevent the virtual computer from
  opening; emuStudio shows an error. Automation still fails
- emuStudio starts from any directory; `--config-dir` and `--plugins-dir`, or `EMUSTUDIO_CONFIG_DIR` and
  `EMUSTUDIO_PLUGINS_DIR`, select other directories with configurations and plugins
- the About dialog shows the open computer, Java and the system, and can copy them for a bug report; it has links to the
  documentation, the issue tracker and the license
- installers for Windows and macOS, a Flatpak and a portable archive for Linux; all include Java
- bundled fonts Liberation Sans and Liberation Mono on Linux, so emuStudio looks the same in all distributions
- fix: wrong size of windows and position of menus in tiling window managers on Linux (e.g. Sway)
- fix: names of registers in the CPU panel were cut off on HiDPI screens

### Terminal and automation

- `--no-gui` runs emuStudio in a terminal with a text user interface; it has a source editor, breakpoints, symbols,
  settings and windows of all plugins; graphical displays are drawn by colored ASCII characters (`F11` for full screen)
- in a terminal, `Shift+Tab` moves from a screen, such as ADM-3A or VT100, to the buttons of its window
- `automation --no-gui` connects standard input and output to the virtual computer
- `automation --format FORMAT` selects the output file of the compiler, e.g. `bin`
- `automation --set TARGET.KEY=VALUE` changes a plugin setting for one run
- automation returns exit code 0 on success, 1 if the compilation or emulation failed, and 2 for a wrong command line

### Source editor

- a tab for each open file, and a split view of two files or two places of one file
- multiple carets and column selection
- find and replace inside the editor window
- toggle comment, go to line, soft wrap, and custom colors of tokens
- Ctrl+click on an included file opens it
- click on a compiler message to go to its position, also in included files
- bundled font JetBrains Mono

### Schema editor

- drag a border of a plugin to resize it; the size is saved
- drag plugins from a searchable list; a moved plugin pushes the others aside
- edit settings and connections next to the schema; if no plugin is selected, edit the description of the computer and
  the address of its documentation
- a badge marks plugins with missing or ambiguous connections
- zoom the schema, also in the dialog for opening a virtual computer (Ctrl+mouse wheel)
- the saved image of a schema shows whole names of plugins
- the dialogs for opening and viewing a virtual computer show settings of its plugins
- the dialog for opening a virtual computer shows its description and a button for its user documentation; they are
  optional keys `description` and `documentationUrl` at the top of the computer configuration
- the dialog for opening a virtual computer shows the description of each plugin, a button for its user documentation, and
  why a plugin cannot be read

### Debugger

- recording of executed instructions with changes of registers, reads and writes of memory, device transfers and
  interrupts
- watches, which are expressions over registers, memory and labels; changed values are bold. Each watch can have its own
  format, and watches can be reordered
- watches can read bigger numbers from memory: `mem16` and `mem32` in little endian, `mem16be` and `mem32be` in big endian
- arrows show where the CPU jumped; click on an arrow which leads out of the page to show its other end
- adjacent identical instructions (e.g. a long run of `nop`) can be folded to one row
- double click on an instruction shows its source code
- annotations (comments) can be searched, edited and saved to a file; an annotation can cover more addresses and color
  their rows
- watches, breakpoints and annotations of the user are saved for each virtual computer, in the directory
  `config/debugger`; automation does not use them. The Emulation menu can turn it off

## Compilers

- as-8080, as-z80: the extension of the output file selects its format: Intel HEX, BIN, TAP, TZX, or PRL/RSX for CP/M Plus
- as-8080, as-z80: `save` writes a part of the program to a BIN or TAP file
- as-8080, as-z80: `disp` and `ent` assemble code for another address than where it is loaded
- as-8080, as-z80: `dup`/`edup` (or `rept`/`endr`) repeat statements, `align` pads to a boundary, and `assert` checks an
  expression
- as-8080, as-z80: `incbin` includes a part of a file, and `ds` can fill the space with given bytes
- as-8080, as-z80: `name = value`, `==`, `!=`, dots in names and before directives, and more statements on a line
  separated by `:`
- as-8080, as-z80: option `-I` adds a directory with included files
- as-8080, as-z80, as-8086: included files are searched also in the project folder and in the standard library
  `stdlib/`, which has terminal routines for Altair 8800 (`include "8080/altair/putstr.inc"`)
- as-8080, as-z80: division by zero is an error
- as-8086: new compiler, assembler of Intel 8086, 8088 and 8087
- as-8080, as-z80: fix forward references, `if` blocks and sizes of data items
- as-z80: accept `(ix-n)`, and refuse relative jumps out of range
- as-z80: refuse displacements outside -128 to 127, negative bit numbers, IX mixed with IY in one instruction, and
  `out (c), n` other than 0
- as-z80: fix displacements with more operators, e.g. `(ix-2-1)`, and strings as 16-bit operands
- as-8080, as-z80: `if` blocks can have an `else` part; `else` is now a reserved word
- as-8080: syntax errors show what was expected
- ramc-ram, raspc-rasp: errors, such as undefined labels, show their position in the source

## CPUs

- the CPU frequency is the setting `frequency_khz`, and can be changed during emulation
- 8086-cpu: new CPU, Intel 8086 and 8088
- 8080-cpu: support the Altair 8800 front panel
- z80-cpu: devices can add wait states and follow the bus in each cycle, and can cancel an interrupt before the CPU
  accepts it
- z80-cpu: fix undocumented flags, MEMPTR, register R and timing of several instructions
- z80-cpu: an interrupt right after `LD A,I` or `LD A,R` clears flag P/V, as in NMOS Z80
- z80-cpu: a halted CPU reads the opcode after `HALT`, not `HALT` itself
- z80-cpu: fix disassembling of `ld r, (ix+d)`
- ssem-cpu: the file with the result of automation is the setting `output_file`, previously `snapshotFileName`
- 8080-cpu: the INT lamp of the Altair 8800 front panel lights when the CPU accepts an interrupt
- ram-cpu, rasp-cpu: numbers on tapes are numbers in watches, e.g. `r(1) > 10`
- ram-cpu: arithmetic with a text stops the CPU instead of being ignored

## Altair 8800 devices

- 88-hdsk: new device, SIMH hard disk or MITS 88-HDSK controller (needs 88-pio)
- 88-floppy: replaces 88-dcdd and 88-mds. It is MITS 88-DCDD, or the minidisk controller 88-MDS if `controller_type` is
  `MDS`. Computers with the old plugins open with 88-floppy, but disk images must be mounted again
- 88-pio: new device, MITS parallel boards 88-PIO and 88-4PIO
- 88-ptr-ptp: new device, paper tape reader and punch
- altair8800-frontpanel: new device, front panel with lamps and switches; it works only with 8080-cpu
- 88-floppy, 88-hdsk: upload, download and delete files of CP/M disk images, and create new images
- 88-hdsk: the window of MITS controller groups disks by drive: a removable cartridge and a fixed disk
- 88-hdsk: disks are write-protected by check boxes in the list; geometry and files of the selected disk are beside it
- 88-hdsk: a read-only image file can be mounted; it is write-protected
- 88-floppy: drives can be write-protected, and a compiled program can be saved to a CP/M disk image
- 88-floppy, 88-hdsk: more CP/M files can be uploaded, downloaded and deleted at once. Files of user N are saved to
  `user-N`, and existing files are never overwritten
- 88-pio, 88-sio, 88-floppy: settings explain ports and check them while you type; choosing a board of 88-pio fills in its
  usual ports
- 88-floppy, 88-hdsk: Settings show a row for each drive; clearing or replacing an image does not move other drives
- 88-floppy: the window has two tabs, for drives with their files and for the controller
- 88-floppy: drives are write-protected by check boxes in the list; settings and files of the selected drive are beside it
- 88-floppy: bit 5 of the status register is 0 when interrupts are enabled
- 88-floppy: both status registers are `FFh` when no drive is selected; MITS Programming System II loads now
- 88-floppy: the CP/M format of a drive is selected from a list of known formats
- 88-floppy: CP/M disk formats are in `config/88-floppy/cpm-formats.yaml`; fix sector skew of the DeRamp formats
- 88-floppy: format `cpm2-simh` is for 254-track disks; the format for 77-track disks is now `cpm2-simh-77`
- adm3A-terminal: "No artwork" shows only the text, without the picture of the terminal
- 88-sio: can decode the control register of 88-2SIO, which CP/M needs for interrupts
- 88-sio: the window has two tabs, for the status and for options, and names the connected device
- simh-pseudo: attach, detach and reset PTP and PTR devices; set the CPU frequency; fix clock addresses
- simh-pseudo: clocks of CP/M 3 and ZSDOS use the local time, and invalid dates do not stop the emulation
- simh-pseudo: selecting a memory bank which does not exist is ignored; banks above 127 can be selected
- simh-pseudo: timer interrupts keep real time if the CPU frequency is unlimited

## ZX Spectrum devices

- zxspectrum-display was removed, replaced by zxspectrum-bus and zxspectrum-ula
- zxspectrum-bus: new device, connects the CPU, memory and devices; it emulates 14 models with memory and port
  contention, the snow effect, and early or late timing of the ULA
- zxspectrum-ula: new device, picture, sound, keyboard and joysticks; a picture of the ZX Spectrum keyboard below the
  display has working keys, with sticky shifts, and shows keys pressed on your keyboard
- zxspectrum-beta128: new device, Beta 128 disk interface with TR-DOS; the command `bin/zxspectrum-beta128` works with
  files in `.trd` disk images
- zxspectrum-plus3-disk: new device, disk drive of ZX Spectrum +3; `.dsk` disk images are read-only
- kempston-joystick: new device, controlled by the keyboard, or by a gamepad on Linux; its window shows the movements.
  You set the keys by pressing them. A gamepad works only while the joystick is on and its window has the keyboard
- audio-ay3_8910-chip: new device, sound chip AY-3-8910/8912; choosing a machine fills in its ports
- audiotape-player: new device, plays `.tap` and `.tzx` tape images, by hand or as a list of prepared steps; it
  remembers the last 10 directories, and rows of its log can be copied

## IBM PC/XT devices

- ibm-xt-board: new device, motherboard with the BIOS, keyboard and 8255A; it connects the CPU, memory and adapters.
  Its settings apply after a reset
- pc-pic, pc-pit, pc-dma: new devices, interrupt controller 8259A, timer 8253 and DMA controller 8237A
- pc-video: new device, CGA or MDA display adapter; "No artwork" shows a plain window without the IBM monitor.
  A picture of the IBM keyboard has working keys, and shows keys pressed on your keyboard. CGA programs can make
  their own modes, like 160x100 in 16 colors, by changing registers of the 6845 controller. "CGA flicker and
  snow" gives the CGA its original timing: the screen flickers when text scrolls, and programs can cause snow
- pc-floppy: new device, floppy disk controller with four drives
- pc-disk: new device, fixed disk adapter with two drives; it needs its own ROM
- pc-floppy, pc-disk: the window has two tabs, for drives with their images and for registers of the controller
- pc-serial, pc-parallel: new devices, serial ports COM1 and COM2, and three printer ports
- pc-serial: the window shows speed, frame, pending interrupt and registers of the UART
- pc-parallel: the window shows the printed text, which can be saved or printed
- pc-speaker: new device, PC speaker
- i8087-coprocessor: new device, Intel 8087

## Memories

- byte-mem: memory of any size up to 16 MB, see the setting `size`
- byte-mem: find integers and floats in little or big endian, with the number of matches
- byte-mem: ROM ranges changed in the window can be saved to the settings
- byte-mem: labels and annotations color their cells; the label of the selected cell is shown below the memory, and
  annotations in the tooltip
- ram-mem, rasp-mem, ssem-mem: a compiled program can be loaded at start, see the setting `image`; RASP and SSEM can load
  also input data, see `input_file` and `input_address`
- byte-mem: load CODE files of ZX Spectrum tapes (TAP and TZX) to the addresses in their headers

## Other devices

- spaceinvaders-display: new device, monitor, controls, shift register and sounds of the arcade cabinet; it can record
  the picture and sound to a video. Sound can be switched off in the toolbar
- vt100-terminal: VT100 control sequences, including colors, text effects, tab stops and a scrolling region
- vt100-terminal: characters can be input by their ASCII codes
- vt100-terminal: the Enter key can send CR instead of LF, see the setting `enter_key`; DOS on IBM PC/XT needs it
- abstract-tape: read a tape from a file and save it when the emulation stops
- abstract-tape: windows of tapes dock next to each other and move together; the clip in the header docks or undocks a tape

# Version 0.50

- Added bundled ZX Spectrum 48K + AY and Space Invaders configurations. Supply ROMs as described in the
  [Spectrum guide](https://www.emustudio.net/documentation/user/zxspectrum/) and
  [Space Invaders guide](https://www.emustudio.net/documentation/user/spaceinvaders/).
- Updated the source editor with split views, multiple carets, column selection, and inline Find and Replace.
  [Source editing](https://www.emustudio.net/documentation/user/application/source-editing)
- Reworked debugger inspection, including compiler source navigation, watches, breakpoints, memory annotations,
  observed instruction flow, and instruction
  recordings. [Debugger inspection](https://www.emustudio.net/documentation/user/application/debugger-analysis)
- Added configuration and plugin roots, explicit automation run results, and file-based input and output for
  headless automation on bundled computers.
  [Configuration](https://www.emustudio.net/documentation/user/application/configuration-file),
  [Automation](https://www.emustudio.net/documentation/user/application/automation)
- Added a Light and Dark theme selector and improved the virtual computer picker.
- Migrated bundled plugins to the current emuLib API. Plugin manifests declare other plugin dependencies, compilers
  supply include links and exact source reads, and CPU plugins use shared lifecycle hooks.
  [Plugin development guide](https://www.emustudio.net/documentation/developer/plugin_basics/)

[Issues included in 0.50](https://github.com/emustudio/emuStudio/milestone/6?closed=1)

# Version 0.41

All issues for the milestone are listed [here](https://github.com/emustudio/emuStudio/milestone/4?closed=1).

## Whole project

- rewrite command line arguments (replaced library args4j by picocli)

## main-module

- new command line
- improved automation
- fixed many bugs

## all compilers

- completely rewritten using ANTLR v4
- improved examples

## as-8080, as-z80

- support forward references and improve expression evaluation
- added `END` pseudo-instruction support

## 8080-cpu

- support loading/saving frequency from/to a config file
- if port is not active, returns 0xFF on reading
- rewritten disassembler
- optimized performance

## z80-cpu

- completely rewritten, optimized performance
- implemented unofficial instructions
- all instructions tested fully using z80test, zexall
- support loading/saving frequency from/to a config file
- by default 4kHz frequency

## adm3A-terminal

- new font - custom made, true-type based on the original ADM-3A font matrix
- new gui window, new settings window

## 88-sio

- support mapping characters to other characters
- support TTY/ANSI modes
- support interrupts
- rewritten gui

## 88-dcdd

- renamed from 88-disk
- experimental ability to read & save files from CP/M disk images, supporting various formats
- support interrupts
- rewritten gui
- fix bugs (#186, #183)

## byte-mem

- renamed from standard-mem
- ASCII mode support
- mouse-wheel rolls pages too

## simh-pseudo

- renamed from simhPseudo-z80
- implemented almost all commands except attaching/detaching/resetting PTP/PTR devices

## ssem-cpu

- improved emulation speed on Windows

## ssem-mem

- improved GUI
- dump/load binary file support

## ssem-display

- fixed bugs (#180)

## vt100-terminal

- new terminal device, used instead of brainduck-terminal
- implemented some ASCII control codes

## brainduck-terminal

- was removed, replaced by vt100-terminal

## brainduck-mem

- was removed, replaced by byte-mem

## ramc-compiler

- drop floating-point support
- strings must be now in quotes

## ram-mem

- drop computing complexity feature
- load/dump content from/to a file

## rasp-cpu

- rewritten status panel

## rasp-mem

- load/dump content from/to a file

# Version 0.40

All issues for the milestone are listed [here](https://github.com/emustudio/emuStudio/milestone/3?closed=1).

## Whole project:

- updated to Java 11
- changed build system - moved from Maven to Gradle
- reorganized directory structure, introduced startup scripts
- reimplemented generating of names of configuration files (to not clash with filesystem rules)
- changed configuration file format to [TOML](https://github.com/toml-lang/toml)
- many GUI fixes (e.g. `ESC` closes all dialogs, source code tab displays file name, dialog modality issues, added icon
  to windows)
- all dialogs accepting memory addresses can use various number radixes
- rewritten project website

## main-module:

- removed configuration editor popup in the schema editor
- reimplemented source code editor using [RSyntaxTextArea](https://github.com/bobbylight/RSyntaxTextArea)
- reimplemented emulation automation (`--input` is not required anymore, introduced more command line options)
- introduced configuration file for the main module
- be able to configure Look and Feel in the configuration
- make debug table responsive
- allow to change font size in the editor
- fix: arrows in schema panel are wrongly displayed, but they work in schema editor
- fix: when computer is not possible to open due some error, no error dialog shows up
- fix: editing a just opened file does not detect changes when opening another file (and doesn't ask for saving)
- fix: find/replace - replace all does not work
- fix: plugin settings are not saved
- fix: timed emulation cannot be paused
- fix: Windows: instruction table has not a monospace font but some serif (also 88-sio status)
- fix: Windows: toolbar buttons are not highlighted when mouse is over (works on standard memory)
- fix: Windows: ESC won't clear marked occurences after text search in editor
- fix: Windows: in "View computer" dialog copyright doesn't show correct "č" character - encoding problem.
- fix: In about dialog, the logo panel has different background than the logo itself
- fix: Saving schema in schema editor removes all plugin settings
- fix: Opening schema in editor them immediately save it - the name disappears in the list of computers
- fix: When running emulation, page control panel won't disappear
- fix: Open computer dialog: ENTER should open computer
- fix: Save schema image does not work correctly
- fix: When compilation fails, and then source errors are fixed, compiler still reports failure
- fix: If invalid config file is put to config/, emuStudio wont start
- fix: after saving newly created computer in schema editor, it is not shown in the list

## RASP:

- rewritten raspc-rasp grammar and compiler
- raspc-rasp: implemented `<input>` directive

## SSEM:

- fix: SSEM noodle-timer doesn't work

## adm3A-terminal:

- fix: load cursor from software
- fix: keyboard does not read input
- fix: "here is" does not work (in GUI) - throws some hidden exception
- fix: "always on top" doesn't work

## 88-disk:

- implement reading files from CP/M filesystems
- fix: settings show weird unparseable ports in text fields (e.g. `Optional[8]`, etc.)

## 88-sio:

- fix: On computer reset, 88-SIO buffer is not cleared; on automatic emulation (non-interactive), reset should not clear
  the buffer
- fix: Removed port is not saved

## abstract-tape:

- renamed from abstractTape-ram
- fix: vertical resize of abstract tape won't extend the symbols list
- fix: In schema editor, abstractTape-ram is shown as "abstractTape" only
- fix: Input tape (copy.ram) does not show all inputs properly (row 04 is missing)

## standard-mem:

- fix: selected value is white and has white background (invisible)
- fix: Could not open memory image from "all files (.)" filter
- fix: with banking: no memory content is shown in the table (e.g. loaded image)
- fix: in case of banked memory, during load image first ask about memory location, then bank index
- fix: Find sequence dialog does not search by pressing ENTER

## 8080-cpu:

- fix: CPU is in Stopped state initially. After clicking on "run" it won't and hang whole emuStudio

# Version 0.39

All issues for the milestone are listed [here](https://github.com/emustudio/emuStudio/milestone/2?closed=1).

## New computers:

- RASP (raspc-rasp, rasp-cpu, rasp-mem) - thanks to Michal Šipoš
- SSEM (as-ssem, ssem-cpu, ssem-mem, ssem-display)
- re-implemented BrainDuck

## Whole project:

- introduced logging using logback+slf4j
- introduced Maven 3 for dependency and project management
- new user documentation was created
- new developer's guide was created
- new website was created
- emulation automation was fixed for all machines (MITS Altair, RAM, RASP, BrainDuck, SSEM)
- lots of refactorings
- introduction of Travis CI

## main-module:

- rewritten debugger and disassembler
- introduced pagination in debugger
- introduced saving computer schema to image
- better place location of splitter for editor / compiler output
- fixed GUI problems
- "previous instruction" just decrements program counter
- fixed syntax highlighting
- fixed: on breakpoint, instruction list was not pointing at current (next) instruction
- fixed: on 'pages backwards' button when the input window is cancelled, NullPointerException appeared in log
- fixed: when file was not saved before compilation, on most compilers NullPointerException appeared in log
- fixed: in source code editor, when open file is cancelled, compiler output window was cleared
- find/replace dialog is now possible to be cancelled with ESC key
- schema editor: enable breaking connection lines with movable pins
- fixed undo/redo capability
- fixed: deadlock in source code editor

## as-8080:

- fixed `db 'if'`
- added command line
- fixed compiling `ani` instruction
- better error recovery implementation
- fixed: relative path to include files did not work

## as-z80:

- fixed `db 'if'` does not work
- added command line
- better error recovery implementation
- fixed: relative path to include files did not work

## 8080-cpu:

- introduced real-time program dumping
- refactorted + thoroughly tested
- fixed: PC change did not update the status panel GUI
- fixed decoder and disassembler (bug in edigen)
- fixed: `inc` and `dcr` instructions

## z80-cpu:

- introduced real-time program dumping
- refactorted + thoroughly tested
- fixed: PC change did not update the status panel GUI
- fixed: z80 JR xx,label incorrectly calculated offset
- refactored GUI

## 88-disk:

- introduced Java NIO to improve performance

## 88-sio:

- fixed: status port manipulation
- add ability to bind to multiple CPU ports
- fixed: NPE in MITS 88-SIO

## standard-mem:

- add possibility to load image at runtime with a button
- add possibility to find a sequence

## adm3A-terminal:

- fixed cursor blinking
- fixed: terminal did not accept CTRL+C
- fixed: terminal could load custom font

## ramc-ram

- added command line
- better error recovery implementation

## ram-cpu:

- IP change does not update the status panel GUI
- Introduce 'label' column in debug table

## ram-mem

- problem with loading programs

## abstractTape-ram

- canceling the edit of the symbol in the abstract tape does not work
- display a number of registers it's pointing at

## brainc-brainduck

- added command line
- reimplemented to real brainfuck language

## brainduck-cpu:

- fixed: when BrainDuck CPU was reset, it did not clear memory
- introduced profiler for improving performance

## brainduck-terminal:

- reimplemented

# Version 0.38b

All issues for the milestone are listed [here](https://github.com/emustudio/emuStudio/milestone/1?closed=1).

- Add possibility to modify settings of plug-ins in abstract schema
  editor by double-clicking on an element or with using pop-up menu
  with right-click on an element.

- Fixed several bugs in abstract schema drawing

- Added pop-up menu when user right clicks on an element in abstract schema
- Add ability to resize elements in abstract schema
- Add useGrid, gridGap and width/height of all elements into schema and configuration file

- Fixed debug table column title: mnemo to opcode
- Created listener for possibility to call updates on debug table by any plugins.

- Fixed bug: when deleted last computer in computers dialog, exception was thrown
- Changed Vector to ArrayList in HighlightThread

- Fixed bug in text editor: file saving

- Fixed bug in 'view of computer' - devices were shown weirdly

- Fixed synchronization problems in automatized emulation execution
- Added new parameter "--nogui" that won't show GUI in the automatization

- Fixed automatization, now "auto" setting is set to "true" if the emulation is automatized.
  Plugins may read this setting to determine this.

- Fixed possible NullPointerExceptions throws when disassembler is not implemented inside a CPU

- Re-implement pagination in the debug table

- Next try to overcome thread deadlock bug connected with syntax highlighting :(

- Make all rows in debug table visible
