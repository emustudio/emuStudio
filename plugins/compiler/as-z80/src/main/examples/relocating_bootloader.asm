; Run from 0100h on the Altair 8800 Z80 virtual computer.
; The bootloader copies the immediately following payload to F000h.

org 0100h
lorg 0100h
boot:
    di
    ld hl, payload_load
    ld de, payload
    ld bc, payload_end - payload
    ldir
    jp payload

payload_load:
org 0F000h
payload:
    ld a, (message)
    out (11h), a
    halt
message:
    db 'R'
payload_end:
