; getchar: Reads a character from the terminal and echoes it.
; Returns: A = the character
; Terminal of the Altair 8800: 88-SIO board at ports 10h (status) and 11h (data).
; Needs: nothing

getchar:
    in 10h
    ani 1 ; test status byte if char is ready
    jz getchar
    in 11h 	; read char
    out 11h	; echo char
    ret
