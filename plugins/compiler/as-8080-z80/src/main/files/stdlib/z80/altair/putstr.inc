; putstr: Prints a string which ends with 0 on the terminal.
; Input: HL = address of the string. Changes: A, HL
; Terminal of the Altair 8800: 88-SIO board at ports 10h (status) and 11h (data).
; Needs: nothing

putstr:
    ld a, (hl)
    inc hl
    cp 0
    ret z
    out (11h), a
    jp putstr
