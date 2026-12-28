; SPDX-FileCopyrightText: 2026 Peter Jakubčo
; SPDX-License-Identifier: GPL-3.0-or-later
; Count the most frequent character in one line of up to 60 characters.
; Compile and run on IBM PC/XT with CGA. Focus the monitor to type.
; Enter counts the line, Backspace edits it, and Esc quits.
; Counts distinguish uppercase and lowercase. Ties favor the first occurrence.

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
    mov si, OFFSET input_text
    call read_line
    jc finished

    mov di, 2 * ROW_BYTES
    jcxz empty_line
    mov dx, cx
    mov si, OFFSET input_text
count_next:
    lodsb
    xor ah, ah
    mov bx, ax
    inc counts[bx]
    loop count_next

    ; Scan in input order so the first character wins a tie.
    mov cx, dx
    mov si, OFFSET input_text
    xor dx, dx               ; DL is the best count, DH is its character
select_next:
    lodsb
    xor ah, ah
    mov bx, ax
    cmp counts[bx], dl
    jbe keep_best
    mov dl, counts[bx]
    mov dh, al
keep_best:
    loop select_next

    mov si, OFFSET result_text
    call print_text
    mov al, dh
    call print_char
    mov si, OFFSET count_text
    call print_text
    xor ax, ax
    mov al, dl
    call print_unsigned
    jmp short finished
empty_line:
    mov si, OFFSET empty_text
    call print_text
finished:
    hlt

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

LINE_LIMIT   EQU 60
prompt       db 'Type a line and press Enter to count its characters.', 0
result_text  db "Most frequent: '", 0
count_text   db "'  Count: ", 0
empty_text   db 'No characters to count.', 0
input_text   db LINE_LIMIT + 1 DUP (?)
counts       db 128 DUP (?)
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
