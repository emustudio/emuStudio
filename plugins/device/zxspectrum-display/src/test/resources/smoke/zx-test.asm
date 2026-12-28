; Test of the ZX Spectrum 48K display, with zx-test.scr loaded at 4000h.
; - Keys of the Spectrum turn green while they are held. Several keys can be held at once.
; - The cell next to INT changes colour every 32 interrupts (IM 1, 50 per second at 3.5 MHz).
; - The border is magenta, and yellow while CAPS SHIFT is held.

released equ 4Fh        ; bright, paper blue, ink white
pressed  equ 60h        ; bright, paper green, ink black
heartbeat equ 5A1Ch     ; attribute of the cell next to INT

        org 0
        di
        ld sp, 0FF00h
        jp main

        org 38h
interrupt:
        push af
        push hl
        ld hl, (frames)
        inc hl
        ld (frames), hl
        ld a, l
        and 1Fh
        jr nz, interrupt_end
        ld hl, heartbeat
        ld a, (hl)
        xor 30h         ; paper red <-> green
        ld (hl), a
interrupt_end:
        pop hl
        pop af
        ei
        reti

main:
        im 1
        ei
loop:
        halt            ; wait for the next frame
        ld a, 0FEh      ; IN A,(n): A selects the half-row CAPS SHIFT - V
        in a, (0FEh)
        rra             ; CAPS SHIFT -> carry, 0 = pressed
        ld a, 3
        jr c, set_border
        ld a, 6
set_border:
        out (0FEh), a
        call show_keys
        jr loop

; Paints the cell of each key by the keyboard matrix
show_keys:
        ld ix, keys
        ld bc, 0FEFEh   ; IN r,(C): B selects half-row 0
next_row:
        in d, (c)
        ld e, 5
next_key:
        ld l, (ix+0)
        ld h, (ix+1)
        ld a, released
        rr d
        jr c, paint
        ld a, pressed
paint:
        ld (hl), a
        inc ix
        inc ix
        dec e
        jr nz, next_key
        rlc b           ; select the next half-row
        jr c, next_row
        ret

frames: dw 0

; Attribute addresses of the keys, by half-row (A8 - A15) and bit (0 - 4)
keys:
        dw 5AC2h, 5AC4h, 5AC6h, 5AC8h, 5ACAh    ; CAPS SHIFT, Z, X, C, V
        dw 5A82h, 5A84h, 5A86h, 5A88h, 5A8Ah    ; A, S, D, F, G
        dw 5A42h, 5A44h, 5A46h, 5A48h, 5A4Ah    ; Q, W, E, R, T
        dw 5A02h, 5A04h, 5A06h, 5A08h, 5A0Ah    ; 1, 2, 3, 4, 5
        dw 5A14h, 5A12h, 5A10h, 5A0Eh, 5A0Ch    ; 0, 9, 8, 7, 6
        dw 5A54h, 5A52h, 5A50h, 5A4Eh, 5A4Ch    ; P, O, I, U, Y
        dw 5A94h, 5A92h, 5A90h, 5A8Eh, 5A8Ch    ; ENTER, L, K, J, H
        dw 5AD4h, 5AD2h, 5AD0h, 5ACEh, 5ACCh    ; SPACE, SYMBOL SHIFT, M, N, B
