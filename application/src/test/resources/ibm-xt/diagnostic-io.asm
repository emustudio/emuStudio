; SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
; SPDX-License-Identifier: GPL-3.0-or-later
org 100h

start:
    cli
    mov ax, 0b000h
    mov es, ax
    mov dx, 03b8h
    mov al, 09h
    out dx, al

    ; IBM XT POST tests the upper five IIR bits to detect UARTs.
    mov dx, 03fah
    in al, dx
    test al, 0f8h
    jnz failed
    mov dx, 02fah
    in al, dx
    test al, 0f8h
    jnz failed

    ; A disabled printer port does not drive the data latch.
    mov dx, 03bch
    mov al, 0aah
    out dx, al
    in al, dx
    cmp al, 0ffh
    je printers_disabled

    call check_serial
    cmp al, 'F'
    je done
    call check_printers
    jmp done
printers_disabled:
    call check_absent_printers
    jmp done
failed:
    mov al, 'F'
done:
    mov ah, 1fh
    mov es:[0], ax
    hlt

check_absent_printers:
    mov dx, 03bch
    in al, dx
    cmp al, 0ffh
    jne absent_failed
    mov dx, 0378h
    in al, dx
    cmp al, 0ffh
    jne absent_failed
    mov dx, 0278h
    in al, dx
    cmp al, 0ffh
    jne absent_failed
    mov al, 'A'
    ret
absent_failed:
    mov al, 'F'
    ret

check_serial:
    mov dx, 03f8h
    call setup_uart
    call receive
    cmp al, 0e1h
    jne serial_failed

    ; COM1 writes one raw byte to its file before isolating the peer with internal loopback.
    mov al, 0ffh
    out dx, al
    call wait_tx
    mov bx, dx
    add dx, 4
    mov al, 18h
    out dx, al
    mov dx, bx
    mov al, 80h
    out dx, al
    call receive
    cmp al, 80h
    jne serial_failed

    ; COM2 uses the local loopback peer while the UART's MCR loopback is clear.
    mov dx, 02f8h
    call setup_uart
    mov al, 0c2h
    out dx, al
    call receive
    cmp al, 0c2h
    jne serial_failed
    mov bx, dx
    add dx, 4
    mov al, 18h
    out dx, al
    mov dx, bx
    mov al, 43h
    out dx, al
    call receive
    cmp al, 43h
    jne serial_failed

    ; Enable both empty-transmitter interrupts and read the IRQ3 and IRQ4 PIC request bits.
    mov dx, 03f9h
    mov al, 2
    out dx, al
    mov dx, 02f9h
    out dx, al
    in al, 20h
    and al, 18h
    cmp al, 18h
    jne serial_failed
    mov al, 'S'
    ret
serial_failed:
    mov al, 'F'
    ret

setup_uart:
    push dx
    add dx, 3
    mov al, 83h
    out dx, al
    sub dx, 3
    mov al, 1
    out dx, al
    inc dx
    xor al, al
    out dx, al
    add dx, 2
    mov al, 3
    out dx, al
    pop dx
    ret

receive:
    push dx
    add dx, 5
receive_wait:
    in al, dx
    test al, 1
    jz receive_wait
    pop dx
    in al, dx
    ret

wait_tx:
    push dx
    add dx, 5
tx_wait:
    in al, dx
    test al, 40h
    jz tx_wait
    pop dx
    ret

check_printers:
    mov dx, 03bch
    mov ah, 00h
    call print_byte
    jne printer_failed
    mov dx, 0378h
    mov ah, 0ffh
    call print_byte
    jne printer_failed
    mov dx, 0278h
    mov ah, 81h
    call print_byte
    jne printer_failed
    mov al, 'P'
    ret
printer_failed:
    mov al, 'F'
    ret

print_byte:
    ; IBM XT POST writes then reads the data latch without strobing.
    mov al, 0aah
    out dx, al
    in al, dx
    cmp al, 0aah
    jne print_return
    mov al, ah
    out dx, al
    inc dx
    in al, dx
    and al, 0d8h
    cmp al, 0d8h
    jne print_return
    inc dx
    mov al, 0dh
    out dx, al
    mov al, 0ch
    out dx, al
    in al, dx
    and al, 1fh
    cmp al, 0ch
print_return:
    ret

end start
