# Z80 instruction exerciser

ZEXDOC and ZEXALL by Frank D. Cringle run Z80 instructions with many operands and compare a checksum of the results with a
real Z80. ZEXDOC checks only the documented flags, ZEXALL checks all of them. They need a Z80 and CP/M.

Both programs are on the [CP/M disk](../cpm22/README.md). Boot the Altair 8800 with the Z80 CPU and type `ZEXDOC` or
`ZEXALL`. Each group of instructions should end with `OK`.

The programs are unmodified and have the GNU GPL license, version 2 or later; see `LICENSE`. Sources are `zexdoc.z80` and
`zexall.z80`.
