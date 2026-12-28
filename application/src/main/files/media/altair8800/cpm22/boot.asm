; SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
; SPDX-License-Identifier: GPL-3.0-or-later
;
; Boot sector of CP/M 2.2 for MITS Altair 8800. The boot loader mdbl.bin loads the system tracks from address 0 and
; jumps here.

image     equ 0E00h         ; where the CCP, BDOS and BIOS are after loading (track 1, sector 0)
ccp       equ 0DC00h
bios      equ ccp + 1600h
length    equ 1900h

org 0

  di
  lxi h, image
  lxi d, ccp
  lxi b, length
copy:
  mov a, m
  stax d
  inx h
  inx d
  dcx b
  mov a, b
  ora c
  jnz copy
  jmp bios
