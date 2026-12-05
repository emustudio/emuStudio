# SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
# SPDX-License-Identifier: GPL-3.0-or-later
.code16
.intel_syntax noprefix
.arch i8086
.text
    mov di, 160
    mov si, 0x7c00 + OFFSET message
    mov ah, 7
show:
    lodsb
    test al, al
    jz wait_key
    stosw
    jmp show
wait_key:
    cmp byte ptr [0x501], 0
    je wait_key
    mov ax, 0x0721
    stosw
    cli
    hlt
message:
    .asciz "FLOPPY BOOT"
    .org 510
    .word 0xaa55
