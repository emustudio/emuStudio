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

    # Install IRQ1 and IRQ6 handlers before enabling the PIC.
    mov word ptr [9*4], OFFSET keyboard
    mov word ptr [9*4+2], cs
    mov word ptr [14*4], OFFSET diskette
    mov word ptr [14*4+2], cs
    mov al, 0x13
    out 0x20, al
    mov al, 8
    out 0x21, al
    mov al, 1
    out 0x21, al
    mov al, 0xbd
    out 0x21, al

    # SW1-1 is off for normal boot. With it on, the IBM BIOS repeats POST.
    mov al, 0x40
    out 0x61, al
    in al, 0x62
    test al, 1
    jz failure

    # Initialize the selected display according to the motherboard switches.
    mov al, 0x48
    out 0x61, al
    in al, 0x62
    and al, 3
    cmp al, 3
    mov dx, 0x3d8
    mov bx, 0xb800
    jne color
    mov dx, 0x3b8
    mov bx, 0xb000
color:
    mov al, 9
    out dx, al
    mov es, bx
    xor di, di
    mov si, OFFSET post
    push cs
    pop ds
    mov ah, 7
show_post:
    lodsb
    test al, al
    jz load
    stosw
    jmp show_post

load:
    xor ax, ax
    mov ds, ax
    mov byte ptr [0x500], al
    # 512 bytes from floppy DMA channel 2 to 0000:7C00.
    mov al, 6
    out 0x0a, al
    out 0x0c, al
    xor al, al
    out 4, al
    mov al, 0x7c
    out 4, al
    mov al, 0xff
    out 5, al
    mov al, 1
    out 5, al
    xor al, al
    out 0x81, al
    mov al, 0x46
    out 0x0b, al
    mov al, 2
    out 0x0a, al

    # Release the controller from reset, acknowledge its interrupt, then issue READ DATA.
    mov dx, 0x3f2
    mov al, 0x1c
    out dx, al
    sti
    call wait_irq
    mov dx, 0x3f5
    mov al, 8
    out dx, al
    in al, dx
    in al, dx
    xor ax, ax
    mov byte ptr [0x500], al
    push cs
    pop ds
    mov si, OFFSET read_sector
    mov cx, 9
command:
    lodsb
    out dx, al
    loop command
    xor ax, ax
    mov ds, ax
    call wait_irq
    mov cx, 7
result:
    in al, dx
    loop result
    cmp word ptr [0x7dfe], 0xaa55
    jne failure
    ljmp 0, 0x7c00
failure:
    cli
    hlt

wait_irq:
    cmp byte ptr [0x500], 0
    je wait_irq
    ret
diskette:
    push ax
    push ds
    xor ax, ax
    mov ds, ax
    mov byte ptr [0x500], 1
    mov al, 0x20
    out 0x20, al
    pop ds
    pop ax
    iret
keyboard:
    push ax
    push ds
    xor ax, ax
    mov ds, ax
    in al, 0x60
    cmp al, 0x1c
    jne acknowledge
    mov byte ptr [0x501], 1
acknowledge:
    in al, 0x61
    or al, 0x80
    out 0x61, al
    and al, 0x7f
    out 0x61, al
    mov al, 0x20
    out 0x20, al
    pop ds
    pop ax
    iret
post:
    .asciz "XT POST"
read_sector:
    .byte 0x46, 0, 0, 0, 1, 2, 9, 0x2a, 0xff
    .org 0x1ff0, 0xff
    ljmp 0xfe00, 0
    .org 0x2000, 0xff
