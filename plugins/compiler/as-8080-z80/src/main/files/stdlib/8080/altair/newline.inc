; newline: Prints a new line (10, 13).
; Changes: A
; Terminal of the Altair 8800: 88-SIO board at ports 10h (status) and 11h (data).
; Needs: putchar.inc

newline:
mvi a,10
call putchar
mvi a,13
call putchar
ret
