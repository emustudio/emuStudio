; SPDX-FileCopyrightText: 2026 Peter Jakubčo
; SPDX-License-Identifier: GPL-3.0-or-later
; Snake for the IBM PC/XT with CGA.
; Compile and run, focus the monitor, then press Space to start.
; Steer with WASD or arrows, eat the stars, and avoid walls and your body.
; Esc quits. Reach a length of 32 to win.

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

CGA_STATUS     EQU 3DAh
FIELD_TOP      EQU 4 * ROW_BYTES
FIELD_COLUMNS  EQU 24
FIELD_ROWS     EQU 12
FIELD_BOTTOM   EQU FIELD_TOP + (FIELD_ROWS - 1) * ROW_BYTES
INNER_COLUMNS  EQU FIELD_COLUMNS - 2
INNER_CELLS    EQU INNER_COLUMNS * (FIELD_ROWS - 2)
START_ROW      EQU FIELD_TOP + 5 * ROW_BYTES
FRAMES_PER_MOVE EQU 8
BODY_CAPACITY  EQU 32
BODY_MASK      EQU 2 * BODY_CAPACITY - 1
WALL_CELL      EQU 0700h + '#'
BODY_CELL      EQU 0A00h + 'o'
HEAD_CELL      EQU 0E00h + '@'
FOOD_CELL      EQU 0C00h + '*'
BLANK_CELL     EQU 0700h + ' '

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
    mov si, OFFSET title_text
    call print_text
    call draw_walls
    call draw_length

    mov bx, body
    mov word ptr es:[bx], BODY_CELL
    mov bx, body[2]
    mov word ptr es:[bx], BODY_CELL
    mov bx, body[4]
    mov word ptr es:[bx], HEAD_CELL
    mov word ptr es:[START_ROW + 24], FOOD_CELL

wait_to_start:
    call poll_key
    cmp al, 1
    je quit_game
    cmp al, 39h
    jne wait_to_start

move_snake:
    call wait_for_move
    jc quit_game
    call advance_snake
    jc crash
    cmp snake_length, BODY_CAPACITY
    jb move_snake
    mov si, OFFSET win_text
    jmp short finish_game
crash:
    mov si, OFFSET crash_text
    jmp short finish_game
quit_game:
    mov si, OFFSET quit_text
finish_game:
    mov di, FIELD_BOTTOM + 2 * ROW_BYTES
    call print_text
    hlt

draw_walls:
    mov ax, WALL_CELL
    mov di, FIELD_TOP
    mov cx, FIELD_COLUMNS
    rep stosw
    mov di, FIELD_BOTTOM
    mov cx, FIELD_COLUMNS
    rep stosw

    mov bx, FIELD_TOP + ROW_BYTES
    mov cx, FIELD_ROWS - 2
draw_sides:
    mov es:[bx], ax
    mov es:[bx + (FIELD_COLUMNS - 1) * 2], ax
    add bx, ROW_BYTES
    loop draw_sides
    ret

; Poll controls throughout each frame. Move on every eighth vertical blank.
wait_for_move:
    mov dx, CGA_STATUS
    mov cx, FRAMES_PER_MOVE
wait_visible:
    call read_direction
    jc move_cancelled
    in al, dx
    test al, 8
    jnz wait_visible
wait_blank:
    call read_direction
    jc move_cancelled
    in al, dx
    test al, 8
    jz wait_blank
    loop wait_visible
    mov ax, next_direction
    mov direction, ax
    clc
move_cancelled:
    ret

read_direction:
    call poll_key
    cmp al, 1
    je direction_quit
    cmp al, 11h              ; W or Up
    je turn_up
    cmp al, 48h
    je turn_up
    cmp al, 1Fh              ; S or Down
    je turn_down
    cmp al, 50h
    je turn_down
    cmp al, 1Eh              ; A or Left
    je turn_left
    cmp al, 4Bh
    je turn_left
    cmp al, 20h              ; D or Right
    je turn_right
    cmp al, 4Dh
    je turn_right
direction_done:
    clc
    ret
direction_quit:
    stc
    ret

turn_up:
    mov ax, -ROW_BYTES
    jmp short queue_turn
turn_down:
    mov ax, ROW_BYTES
    jmp short queue_turn
turn_left:
    mov ax, -2
    jmp short queue_turn
turn_right:
    mov ax, 2
queue_turn:
    mov bx, ax
    neg bx
    cmp bx, direction        ; forbid reversing into the current body
    je direction_done
    mov next_direction, ax
    jmp short direction_done

; The body is a ring of screen offsets. Each move appends a head.
; Remove the tail first unless the next cell contains food.
advance_snake:
    mov si, head_slot
    mov bx, body[si]
    add bx, direction
    mov al, es:[bx]
    cmp al, '*'
    je grow_snake
    cmp al, ' '
    je remove_tail

    ; The current tail cell is available when it moves away.
    mov si, tail_slot
    cmp bx, body[si]
    jne hit_obstacle
remove_tail:
    mov si, tail_slot
    mov di, body[si]
    mov word ptr es:[di], BLANK_CELL
    add si, 2
    and si, BODY_MASK
    mov tail_slot, si
    call append_head
    clc
    ret
grow_snake:
    call append_head
    inc snake_length
    call draw_length
    cmp snake_length, BODY_CAPACITY
    jae grown
    call place_food
grown:
    clc
    ret
hit_obstacle:
    stc
    ret

append_head:
    mov si, head_slot
    mov di, body[si]
    mov word ptr es:[di], BODY_CELL
    add si, 2
    and si, BODY_MASK
    mov body[si], bx
    mov head_slot, si
    mov word ptr es:[bx], HEAD_CELL
    ret

; A stride of 37 visits every one of the 220 interior cells before repeating.
place_food:
    mov ax, food_index
    add ax, 37
    cmp ax, INNER_CELLS
    jb food_candidate
    sub ax, INNER_CELLS
food_candidate:
    mov food_index, ax
    xor dx, dx
    mov cx, INNER_COLUMNS
    div cx                   ; AX is row, DX is column
    mov bx, dx
    shl bx, 1
    mov dx, ROW_BYTES
    mul dx
    add bx, ax
    add bx, FIELD_TOP + ROW_BYTES + 2
    cmp byte ptr es:[bx], ' '
    jne place_food
    mov word ptr es:[bx], FOOD_CELL
    ret

draw_length:
    mov di, 2 * ROW_BYTES
    mov si, OFFSET length_text
    call print_text
    mov al, snake_length
    aam
    mov bl, al
    mov al, ah
    add al, '0'
    call print_char
    mov al, bl
    add al, '0'
    call print_char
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

title_text     db 'Snake: WASD or arrows | Space starts | Esc quits', 0
length_text    db 'Length: ', 0
win_text       db 'You win!', 0
crash_text     db 'Game over.', 0
quit_text      db 'Game ended.', 0
direction      dw 2
next_direction dw 2
head_slot      dw 4
tail_slot      dw 0
snake_length   db 3
food_index     dw 0
body           dw START_ROW + 14, START_ROW + 16, START_ROW + 18
               dw (BODY_CAPACITY - 3) DUP (?)

end start
