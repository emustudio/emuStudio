; SPDX-FileCopyrightText: 2026 Peter Jakubčo
; SPDX-License-Identifier: GPL-3.0-or-later

bdos         equ 0005h
warm_boot    equ 0000h
print_string equ 9

org 0100h
    lxi d,beacon
    mvi c,print_string
    call bdos
    jmp warm_boot

beacon:
    db '      BEACON',13,10,13,10
    db '     .  *  .',13,10
    db '       /|\',13,10
    db '      / | \',13,10
    db '        |',13,10
    db '      __|__',13,10,13,10
    db '    SIGNAL READY',13,10,'$'
