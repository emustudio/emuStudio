# SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Assemble with GNU as --32, ld -m elf_i386 -Ttext 0, and objcopy -O binary -j .text.
.code16
.intel_syntax noprefix
.arch i8086
.text
start:
    cli
    xor ax, ax
    mov ss, ax
    mov sp, 0x7000
    mov ds, ax
    mov es, ax
    cld
    mov dx, 0x3d8
    mov al, 9
    out dx, al

    # Read the first fixed-disk sector through Xebec and DMA channel 3.
    mov bl, 8
    mov bh, 0x47
    call sector_io
    cmp word ptr [0x7dfe], 0xaa55
    je boot

    # Seed blank media with a bootable sector, then let the host close the image.
    push cs
    pop ds
    mov si, OFFSET boot_sector
    mov di, 0x7c00
    mov cx, 256
    rep movsw
    xor ax, ax
    mov ds, ax
    mov bl, 0x0a
    mov bh, 0x4b
    call sector_io
    push cs
    pop ds
    mov si, OFFSET written_message
    mov ax, 0xb800
    mov es, ax
    xor di, di
    mov ah, 7
written:
    lodsb
    test al, al
    jz stop
    stosw
    jmp written
boot:
    ljmp 0, 0x7c00
stop:
    hlt

sector_io:
    # DMA buffer 0000:7C00 and a 512-byte transfer.
    mov al, 7
    out 0x0a, al
    out 0x0c, al
    xor al, al
    out 6, al
    mov al, 0x7c
    out 6, al
    mov al, 0xff
    out 7, al
    mov al, 1
    out 7, al
    xor al, al
    out 0x82, al
    mov al, bh
    out 0x0b, al
    mov al, 3
    out 0x0a, al

    # Select Xebec, enable DMA, then write the six-byte command block.
    mov dx, 0x323
    mov al, 1
    out dx, al
    dec dx
    out dx, al
    mov dx, 0x320
    mov al, bl
    out dx, al
    xor al, al
    out dx, al
    out dx, al
    out dx, al
    inc al
    out dx, al
    dec al
    out dx, al
    inc dx
wait_result:
    in al, dx
    and al, 0x0f
    cmp al, 0x0f
    jne wait_result
    dec dx
    in al, dx
    test al, 2
    jnz stop
    ret

written_message:
    .asciz "FIXED DISK WRITTEN"

boot_sector:
    mov ax, 0xb800
    mov es, ax
    xor di, di
    mov si, 0x7c00 + boot_message - boot_sector
    mov ah, 7
show_boot:
    lodsb
    test al, al
    jz stop_boot
    stosw
    jmp show_boot
stop_boot:
    hlt
boot_message:
    .asciz "FIXED DISK BOOT"
    .org boot_sector + 510
    .word 0xaa55

    .org 0x1ff0, 0xff
    ljmp 0xfe00, 0
    .org 0x2000, 0xff
