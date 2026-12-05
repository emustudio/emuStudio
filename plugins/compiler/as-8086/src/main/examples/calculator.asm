; SPDX-FileCopyrightText: 2026 Peter Jakubčo
; SPDX-License-Identifier: GPL-3.0-or-later
; Evaluate one expression with operands from 0 to 255.
; Compile and run on IBM PC/XT with CGA. Focus the monitor to type.
; Type an expression such as 12 * 34, then press Enter. Backspace edits it.
; Esc quits.
; Division gives the integer quotient.

.8086
org 100h

CGA_MODE     EQU 3D8h
CGA_MEMORY   EQU 0B800h
ROW_BYTES    EQU 160
SCREEN_CELLS EQU 2000
KEY_DATA     EQU 60h
KEY_CONTROL  EQU 61h
PPI_MODE     EQU 63h
TEXT_ATTR    EQU 07h
STACK_TOP    EQU 7C00h

start:
    cli
    xor ax, ax
    mov ss, ax
    mov sp, STACK_TOP
    mov ds, ax
    cld

    mov al, 99h              ; 8255 port A input, port B output
    out PPI_MODE, al
    mov al, 40h              ; enable the XT keyboard clock
    out KEY_CONTROL, al

    mov dx, CGA_MODE
    mov al, 09h              ; enable 80-column text
    out dx, al
    mov ax, CGA_MEMORY
    mov es, ax
    xor di, di
    mov ax, 0720h
    mov cx, SCREEN_CELLS
    rep stosw
    xor di, di
    mov si, OFFSET prompt
    call print_text
    mov di, ROW_BYTES
    mov si, OFFSET expression
    call read_line
    jnc evaluate
    hlt

evaluate:
    mov si, OFFSET expression
    call parse_number
    jc bad_expression
    mov left_operand, ax
    call skip_spaces
    mov al, [si]
    test al, al
    jz bad_expression
    mov operation, al
    inc si
    call parse_number
    jc bad_expression
    mov bx, ax
    call skip_spaces
    cmp byte ptr [si], 0
    jne bad_expression

    mov ax, left_operand
    cmp operation, '+'
    je add_operands
    cmp operation, '-'
    je subtract_operands
    cmp operation, '*'
    je multiply_operands
    cmp operation, '/'
    jne bad_expression
    test bx, bx
    jz divide_by_zero
    xor dx, dx
    div bx
    jmp short show_result
add_operands:
    add ax, bx
    jmp short show_result
subtract_operands:
    cmp ax, bx
    jae subtract_magnitude
    mov negative_result, 1
    xchg ax, bx
subtract_magnitude:
    sub ax, bx
    jmp short show_result
multiply_operands:
    mul bx

show_result:
    push ax
    mov di, 2 * ROW_BYTES
    mov si, OFFSET result_text
    call print_text
    cmp negative_result, 0
    je write_result
    mov al, '-'
    call print_char
write_result:
    pop ax
    call print_unsigned
    hlt
bad_expression:
    mov si, OFFSET invalid_text
    jmp short show_error
divide_by_zero:
    mov si, OFFSET zero_text
show_error:
    mov di, 2 * ROW_BYTES
    call print_text
    hlt

; Parse one unsigned decimal operand at DS:SI and leave SI at the next token.
parse_number:
    call skip_spaces
    mov al, [si]
    cmp al, '0'
    jb invalid_number
    cmp al, '9'
    ja invalid_number
    xor cx, cx
parse_digit:
    sub al, '0'
    xor ah, ah
    mov bp, ax
    mov ax, cx
    mov bx, 10
    mul bx
    add ax, bp
    cmp ax, 255
    ja invalid_number
    mov cx, ax
    inc si
    mov al, [si]
    cmp al, '0'
    jb number_done
    cmp al, '9'
    jbe parse_digit
number_done:
    mov ax, cx
    clc
    ret
invalid_number:
    stc
    ret

skip_spaces:
    cmp byte ptr [si], ' '
    jne spaces_done
    inc si
    jmp short skip_spaces
spaces_done:
    ret

; Write the NUL-terminated string at DS:SI to ES:DI.
print_text:
    lodsb
    test al, al
    jz print_done
    call print_char
    jmp short print_text
print_done:
    ret

print_char:
    mov ah, TEXT_ATTR
    stosw
    ret

; Print unsigned AX in decimal. The stack reverses the order of the remainders.
print_unsigned:
    mov bx, 10
    xor cx, cx
extract_digit:
    xor dx, dx
    div bx
    push dx
    inc cx
    test ax, ax
    jnz extract_digit
write_digit:
    pop ax
    add al, '0'
    call print_char
    loop write_digit
    ret

; Read and echo a line at DS:SI. Return its length in CX and append a NUL.
; Escape cancels the line and sets carry.
read_line:
    xor cx, cx
read_next:
    call read_char
    cmp al, 27
    je read_cancel
    cmp al, 13
    je read_done
    cmp al, 8
    je read_backspace
    cmp cx, LINE_LIMIT
    jae read_next
    mov [si], al
    inc si
    inc cx
    call print_char
    jmp short read_next
read_backspace:
    jcxz read_next
    dec si
    dec cx
    sub di, 2
    mov word ptr es:[di], 0720h
    jmp short read_next
read_done:
    mov byte ptr [si], 0
    clc
    ret
read_cancel:
    stc
    ret

; Translate XT make codes using two ASCII tables. Track both Shift keys.
read_char:
    call poll_key
    mov ah, al
    and al, 7Fh
    cmp al, 2Ah
    je shift_left
    cmp al, 36h
    je shift_right
    test ah, 80h
    jnz read_char
    cmp al, 39h
    ja read_char
    xor ah, ah
    mov bx, ax
    cmp shift_keys, 0
    jne shifted_char
    mov al, keymap[bx]
    jmp short char_ready
shifted_char:
    mov al, keymap_shift[bx]
char_ready:
    test al, al
    jz read_char
    ret

shift_left:
    mov bl, 1
    jmp short update_shift
shift_right:
    mov bl, 2
update_shift:
    test ah, 80h
    jnz release_shift
    or shift_keys, bl
    jmp short read_char
release_shift:
    not bl
    and shift_keys, bl
    jmp short read_char

; Return the next XT scan code in AL, or zero when the latch is empty.
poll_key:
    in al, KEY_DATA
    test al, al
    jz poll_done
    mov ah, al
    in al, KEY_CONTROL
    or al, 80h
    out KEY_CONTROL, al
    and al, 7Fh
    out KEY_CONTROL, al
    mov al, ah
poll_done:
    ret

LINE_LIMIT      EQU 30
prompt          db 'Calculator: 0-255 operands, + - * /, then Enter.', 0
result_text     db 'Result: ', 0
invalid_text    db 'Use two numbers from 0 to 255 and one operator.', 0
zero_text       db 'Cannot divide by zero.', 0
left_operand    dw 0
operation       db 0
negative_result db 0
expression      db LINE_LIMIT + 1 DUP (?)
; XT set-1 scan codes 00h through 39h. Zero marks an unused key.
shift_keys   db 0
keymap       db 0, 27, '1234567890-=', 8, 0
             db 'qwertyuiop[]', 13, 0, 'as'
             db 'dfghjkl;', 39, 96, 0, 92, 'zxcv'
             db 'bnm,./', 0, '*', 0, ' '
keymap_shift db 0, 27, '!@#$%^&*()_+', 8, 0
             db 'QWERTYUIOP{}', 13, 0, 'AS'
             db 'DFGHJKL:', 34, '~', 0, '|', 'ZXCV'
             db 'BNM<>?', 0, '*', 0, ' '

end start
