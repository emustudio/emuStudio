; SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
; SPDX-License-Identifier: GPL-3.0-or-later
org 100h
controlWord dw 0a55ah
roundUp     dw 0bffh
unmaskZero  dw 037bh
shortReal   dw 0000h, 4020h ; 2.5
result      dw 0a55ah
statusWord  dw 0
nmiCount    db 0

start:
    cli
    xor ax, ax
    mov ds, ax
    mov ss, ax
    mov sp, 8000h
    out 61h, al             ; Select the low SW1 nibble.
    in al, 62h              ; Equipment switch 2 indicates the 8087.
    mov bl, al
    db 0dbh, 0e3h           ; FNINIT
    wait
    esc 15, [controlWord]   ; FNSTCW
    wait
    test bl, 2
    jnz present
    cmp word ptr [controlWord], 0a55ah
    je absent
    jmp failed
absent:
    mov al, 'A'
    jmp show

present:
    cmp word ptr [controlWord], 03ffh
    je add_values
    jmp failed
add_values:
    esc 8, [shortReal]      ; FLD m32real
    wait
    db 0d9h, 0e8h           ; FLD1
    wait
    db 0deh, 0c1h           ; FADDP ST(1), ST
    wait
    esc 59, [result]        ; FISTP m16int, nearest-even gives 4.
    wait
    cmp word ptr [result], 4
    je round_up
    jmp failed
round_up:
    esc 13, [roundUp]       ; FLDCW
    wait
    esc 8, [shortReal]
    wait
    esc 59, [result]        ; Round +2.5 toward +infinity.
    wait
    cmp word ptr [result], 3
    je masked_exception
    jmp failed

masked_exception:
    db 0d9h, 0e8h           ; FLD1
    wait
    db 0d9h, 0eeh           ; FLDZ
    wait
    db 0d8h, 0f9h           ; FDIVR ST, ST(1)
    wait
    esc 47, [statusWord]    ; FNSTSW
    mov ax, statusWord
    and ax, 8084h
    cmp ax, 4
    je unmasked_exception
    jmp failed

unmasked_exception:
    db 0dbh, 0e3h           ; Clear the stack and flags.
    wait
    esc 13, [unmaskZero]
    wait
    mov word ptr [8], offset nmi_handler
    mov word ptr [10], 0
    mov al, 80h
    out 0a0h, al            ; Enable NMI with IF still clear.
    db 0d9h, 0e8h
    wait
    db 0d9h, 0eeh
    wait
    db 0d8h, 0f9h
    wait                    ; NMI must interrupt this WAIT.
    cmp byte ptr [nmiCount], 1
    jne failed
    mov ax, statusWord
    and ax, 8084h
    cmp ax, 8084h
    jne failed
    mov al, 'P'
    jmp show

failed:
    mov al, 'F'
show:
    mov bl, al
    mov dx, 3d8h
    mov al, 9
    out dx, al
    mov ax, 0b800h
    mov es, ax
    mov al, bl
    mov ah, 1fh
    mov es:[0], ax
    hlt

nmi_handler:
    esc 47, [statusWord]    ; No WAIT while the exception is pending.
    db 0dbh, 0e2h           ; FNCLEX
    inc byte ptr [nmiCount]
    iret
end start
