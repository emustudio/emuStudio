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
    mov dx, 3d8h
    mov al, 9
    out dx, al

    ; Read the first fixed-disk sector through Xebec and DMA channel 3.
    mov bl, 8
    mov bh, 47h
    call sector_io
    cmp word ptr [7dfeh], 0aa55h
    je boot

    ; Seed blank media with a bootable sector, then let the host close the image.
    push cs
    pop ds
    mov si, OFFSET boot_sector
    mov di, 7c00h
    mov cx, 256
    rep movsw
    xor ax, ax
    mov ds, ax
    mov bl, 0ah
    mov bh, 4bh
    call sector_io
    push cs
    pop ds
    mov si, OFFSET written_message
    mov ax, 0b800h
    mov es, ax
    xor di, di
    mov ah, 7
written:
    lodsb
    test al, al
    jz stop
    stosw
    jmp short written
boot:
    jmp 0:7c00h
stop:
    hlt

sector_io:
    ; DMA buffer 0000:7C00 and a 512-byte transfer.
    mov al, 7
    out 0ah, al
    out 0ch, al
    xor al, al
    out 6, al
    mov al, 7ch
    out 6, al
    mov al, 0ffh
    out 7, al
    mov al, 1
    out 7, al
    xor al, al
    out 82h, al
    mov al, bh
    out 0bh, al
    mov al, 3
    out 0ah, al

    ; Select Xebec, enable DMA, then write the six-byte command block.
    mov dx, 323h
    mov al, 1
    out dx, al
    dec dx
    out dx, al
    mov dx, 320h
    mov al, bl
    out dx, al
    mov al, byte ptr cs:[drive_select]
    out dx, al
    xor al, al
    out dx, al
    out dx, al
    inc al
    out dx, al
    dec al
    out dx, al
    inc dx
wait_result:
    in al, dx
    and al, 0fh
    cmp al, 0fh
    jne wait_result
    dec dx
    in al, dx
    test al, 2
    jnz stop
    ret

written_message:
    db "FIXED DISK WRITTEN", 0

boot_sector:
    mov ax, 0b800h
    mov es, ax
    xor di, di
    mov si, 7c00h + boot_message - boot_sector
    mov ah, 7
show_boot:
    lodsb
    test al, al
    jz stop_boot
    stosw
    jmp short show_boot
stop_boot:
    hlt
boot_message:
    db "FIXED DISK BOOT", 0
    db (boot_sector + 510 - $) dup (0)
    dw 0aa55h

    ; The packaged test sets the drive bit in the device control block.
    org 1fefh
drive_select:
    db 0
    org 1ff0h
    jmp 0fe00h:0

end start
