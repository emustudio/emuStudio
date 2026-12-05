; SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
; SPDX-License-Identifier: GPL-3.0-or-later
; Assemble with bin/as-8086. Fill gaps with FFh when loading the ROM.

.8086
org 0

start:
    cli
    xor ax, ax
    mov ss, ax
    mov sp, 7000h
    mov ds, ax
    mov es, ax
    cld

    ; Install IRQ1 and IRQ6 handlers before enabling the PIC.
    mov word ptr [9*4], OFFSET keyboard
    mov word ptr [9*4+2], cs
    mov word ptr [14*4], OFFSET diskette
    mov word ptr [14*4+2], cs
    mov al, 13h
    out 20h, al
    mov al, 8
    out 21h, al
    mov al, 1
    out 21h, al
    mov al, 0bdh
    out 21h, al

    ; SW1-1 is off for normal boot. With it on, the IBM BIOS repeats POST.
    mov al, 40h
    out 61h, al
    in al, 62h
    test al, 1
    jnz check_display
    jmp near failure

check_display:
    ; Initialize the selected display according to the motherboard switches.
    mov al, 48h
    out 61h, al
    in al, 62h
    and al, 3
    cmp al, 3
    mov dx, 3d8h
    mov bx, 0b800h
    jne color
    mov dx, 3b8h
    mov bx, 0b000h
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
    jmp short show_post

load:
    xor ax, ax
    mov ds, ax
    mov byte ptr [500h], al
    ; 512 bytes from floppy DMA channel 2 to 0000:7C00.
    mov al, 6
    out 0ah, al
    out 0ch, al
    xor al, al
    out 4, al
    mov al, 7ch
    out 4, al
    mov al, 0ffh
    out 5, al
    mov al, 1
    out 5, al
    xor al, al
    out 81h, al
    mov al, 46h
    out 0bh, al
    mov al, 2
    out 0ah, al

    ; Release the controller from reset, acknowledge its interrupt, then issue READ DATA.
    mov dx, 3f2h
    mov al, 1ch
    out dx, al
    sti
    call wait_irq
    mov dx, 3f5h
    mov al, 8
    out dx, al
    in al, dx
    in al, dx
    xor ax, ax
    mov byte ptr [500h], al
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
    cmp word ptr [7dfeh], 0aa55h
    jne failure
    jmp 0:7c00h
failure:
    cli
    hlt

wait_irq:
    cmp byte ptr [500h], 0
    je wait_irq
    ret
diskette:
    push ax
    push ds
    xor ax, ax
    mov ds, ax
    mov byte ptr [500h], 1
    mov al, 20h
    out 20h, al
    pop ds
    pop ax
    iret
keyboard:
    push ax
    push ds
    xor ax, ax
    mov ds, ax
    in al, 60h
    cmp al, 1ch
    jne acknowledge
    mov byte ptr [501h], 1
acknowledge:
    in al, 61h
    or al, 80h
    out 61h, al
    and al, 7fh
    out 61h, al
    mov al, 20h
    out 20h, al
    pop ds
    pop ax
    iret
post:
    db "XT POST", 0
read_sector:
    db 46h, 0, 0, 0, 1, 2, 9, 2ah, 0ffh
    org 1ff0h
    jmp 0fe00h:0

end start
