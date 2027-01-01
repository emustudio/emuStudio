; putchar: Prints a character on the terminal.
; Input: A = the character
; Terminal of the Altair 8800: 88-SIO board at ports 10h (status) and 11h (data).
; Needs: nothing

putchar:
    out (11h), a
    ret
