; SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
; SPDX-License-Identifier: GPL-3.0-or-later
; Assemble with bin/as-8086. Fill gaps with zero when loading the image.

.8086
org 0

    mov di, 160
    mov si, 7c00h + OFFSET message
    mov ah, 7
show:
    lodsb
    test al, al
    jz wait_key
    stosw
    jmp short show
wait_key:
    cmp byte ptr [501h], 0
    je wait_key
    mov ax, 0721h
    stosw
    cli
    hlt
message:
    db "FLOPPY BOOT", 0
    org 510
    dw 0aa55h

end
