; getline: Reads a line from the terminal until ENTER, with backspace support. Stores the text followed by
; 10, 13 and 0.
; Input: DE = address for the text. Changes: A, C, DE
; Terminal of the Altair 8800: 88-SIO board at ports 10h (status) and 11h (data).
; Needs: nothing

getline:
    mvi c, 0 ; char count
getline_next_char:
    in 10h
    ani 1 ; test status byte if char is ready
    jz getline_next_char
    in 11h ; read char

    ; interpret some special keys
    cpi 13 ; CR
    jz getline_ret
    cpi 10 ; LF
    jz getline_ret
    cpi 8  ; backspace
    jnz getline_save_char

    mov a, c ; test if we are in the beginning
    cpi 0
    jz getline_next_char ; if yes, nothing is done (ignored BS)
    dcx d ; address--;
    dcr c ; charcount--;
    mvi a,8 ; send backspace to the screen
    out 11h
    mvi a, 32 ; clear char by ' '
    out 11h
    mvi a,8 ; backspace again
    out 11h
    jmp getline_next_char
getline_save_char:
    out 11h
    stax d
    inx d
    inr c
    jmp getline_next_char
getline_ret:
    mvi a, 10
    stax d
    inx d
    mvi a,13
    stax d
    inx d
    mvi a, 0
    stax d
    ret
