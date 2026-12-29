# CP/M 2.2 for Altair 8800

`cpm22.dsk` is a boot disk with CP/M 2.2 for a 64K computer. Both Altair 8800 computers have it in drive A.

1. Start one of the Altair 8800 computers.
2. Set the program counter to `0xFF00`, where the boot loader `mdbl.bin` is, and run the emulation.
3. Open the terminal and type commands at the prompt `A>`, e.g. `DIR` or `STAT`.

CP/M writes to the disk image. Make a copy if you want to keep the original.

| File                       | What it does                                                      |
|----------------------------|-------------------------------------------------------------------|
| `ASM.COM`, `LOAD.COM`      | 8080 assembler; `LOAD` makes a `.COM` file from its `.HEX` output |
| `DDT.COM`                  | debugger                                                          |
| `ED.COM`                   | line editor                                                       |
| `PIP.COM`                  | copies files                                                      |
| `STAT.COM`                 | shows free space, sizes and attributes of files                   |
| `SUBMIT.COM`, `XSUB.COM`   | run commands from a `.SUB` file                                   |
| `DUMP.COM`, `DUMP.ASM`     | prints a file in hexadecimal; the source is an example for `ASM`  |
| `ZEXDOC.COM`, `ZEXALL.COM` | [Z80 instruction exerciser](../zexall/README.md), only for Z80    |

The BIOS supports the 88-2SIO console and 88-DCDD drives A - D with 254-track disks. There is no printer, punch or
reader.

## Copying files

The disk has the format `cpm2-simh`. Run the tool in the emuStudio directory while the disk is not mounted:

    bin/88-floppy -F config/88-floppy/cpm-formats.yaml -f cpm2-simh -i media/altair8800/cpm22/cpm22.dsk cpm ls
    bin/88-floppy -F config/88-floppy/cpm-formats.yaml -f cpm2-simh -i media/altair8800/cpm22/cpm22.dsk cpm cp prog.com cpm://PROG.COM

The tool fills the end of the last record with zeros, but CP/M ends text files with `1Ah`. Before copying a text file, add
`1Ah` bytes up to a multiple of 128 bytes. Otherwise `SUBMIT` does nothing with it.

## Building the disk

1. Take `CPM.SYS` and all programs except `DDT.COM` from [cpm22-b.zip](http://www.cpm.z80.de/download/cpm22-b.zip), and
   `DDT.COM` and `DUMP.ASM` from [cpm2-plm.zip](http://www.cpm.z80.de/download/cpm2-plm.zip).
2. Compile the boot sector and the BIOS: `bin/as-8080 -o boot.hex boot.asm` and `bin/as-8080 -o bios.hex bios.asm`.
3. Create the disk with the command `cpm format`, and copy the programs as shown above.
4. Write the system tracks: `python3 system-tracks.py cpm22.dsk boot.hex CPM.SYS bios.hex`.

CP/M is distributed with the permission of DRDOS, Inc.; see [CPM-LICENSE.txt](CPM-LICENSE.txt). The BIOS and the boot
sector are part of emuStudio.
