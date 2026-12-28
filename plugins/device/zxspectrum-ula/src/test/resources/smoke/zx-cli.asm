; Waits for 100 frame interrupts (2 s at 3.5 MHz), checks that no key is held and stops.
; If the interrupts do not come, the program never stops.
        org 0
        di
        ld sp, 0FF00h
        jp main

        org 38h
        push hl
        ld hl, (frames)
        inc hl
        ld (frames), hl
        pop hl
        ei
        reti

main:
        im 1
        ld a, 2
        out (0FEh), a
        ei
wait:
        halt
        ld hl, (frames)
        ld a, l
        cp 100
        jr c, wait
        di
        xor a           ; select all half-rows
        in a, (0FEh)
        or 40h          ; bit 6 is the tape input
        cp 0FFh
fail:
        jr nz, fail
        halt            ; interrupts are disabled: stops the CPU

frames: dw 0
