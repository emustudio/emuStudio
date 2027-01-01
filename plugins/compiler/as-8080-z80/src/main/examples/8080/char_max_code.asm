; Finds a char with maximum ASCII code

org 1000

dcx sp        ; stack initialization (0FFFFh)

lxi h,text1 
call putstr   ; print text1

mvi d,0       ; char with maximum ASCII code

char_loop:
call getchar
cpi 10        ; end of input?
jz char_end
cpi 13    
jz char_end

cmp d 
jc char_loop  ; A < D ? 
mov d, a
jmp char_loop
char_end:

lxi h,text2   ; print text2
call putstr

mov a,d
call putchar
call newline
hlt

include '8080/altair/getline.inc'
include '8080/altair/putstr.inc'
include '8080/altair/putchar.inc'
include '8080/altair/getchar.inc'
include '8080/altair/newline.inc'

text1: db 'Char with maximum ASCII code (getchar) ...',10,13,'Enter text: ',0
text2: db 10,13,'Char with maximum ASCII code: ',0

