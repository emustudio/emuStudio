; getchar: Reads a character from the terminal and echoes it.
; Returns: A = the character
; Terminal of the Altair 8800: 88-SIO board at ports 10h (status) and 11h (data).
; Needs: nothing

getchar:
    in a, (10H)
    and 1 ; test status byte if char is ready
    jp z, getchar
    in a, (11H) 	; read char
    out (11H), a	; echo char
    ret
