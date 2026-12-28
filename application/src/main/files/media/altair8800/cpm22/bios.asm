; SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
; SPDX-License-Identifier: GPL-3.0-or-later
;
; BIOS of CP/M 2.2 for MITS Altair 8800 (64K) with a serial console and four 88-DCDD drives.
;
; Disks have the format of the SIMH "cpm2.dsk" (format "cpm2-simh" in emuStudio): 254 tracks, 32 sectors of 137 bytes,
; 6 system tracks, blocks of 2 KB, 256 directory entries, skew factor 17.

ccp       equ 0DC00h        ; console command processor
bdos      equ ccp + 806h    ; entry of the BDOS
bios      equ ccp + 1600h

cdisk     equ 4             ; current user (high nibble) and drive (low nibble)
defdma    equ 80h           ; default DMA address
drives    equ 4
syssecs   equ 44            ; sectors of CCP and BDOS; they start at track 1

contrl    equ 10h           ; 88-2SIO: status and control
condat    equ 11h           ; 88-2SIO: data
dsksta    equ 8             ; 88-DCDD: status (in), drive select (out)
dskctl    equ 9             ; 88-DCDD: sector position (in), control (out)
dskdat    equ 0Ah           ; 88-DCDD: data

org bios

  jmp boot
wboote:
  jmp wboot
  jmp const
  jmp conin
  jmp conout
  jmp list
  jmp punch
  jmp reader
  jmp home
  jmp seldsk
  jmp settrk
  jmp setsec
  jmp setdma
  jmp read
  jmp write
  jmp listst
  jmp sectran

; --- start of the system ---------------------------------------------------------------------------------------------

boot:                       ; cold start; the boot sector has loaded the CCP, BDOS and BIOS
  di
  lxi sp, defdma
  mvi a, 3                  ; master reset of the serial port
  out contrl
  mvi a, 15h                ; 8 bits, 1 stop bit, no interrupts
  out contrl
  xra a
  sta cdisk
  sta 3                     ; IOBYTE
  mvi a, 0FFh               ; head positions are not known yet
  lxi h, tracks
  mvi b, drives
boot1:
  mov m, a
  inx h
  dcr b
  jnz boot1
  lxi h, signon
  call print
  jmp gocpm

wboot:                      ; warm start: programs can overwrite the CCP and BDOS, so load them again from drive A
  di
  lxi sp, defdma
  xra a
  sta drive
  inr a
  sta track
  lxi h, ccp
  shld dma
  lxi b, syssecs * 256      ; B = sectors left, C = sector
wboot1:
  mov a, c
  sta sector
  push b
  call read
  pop b
  ora a
  jnz wboot3
  lhld dma
  lxi d, 80h
  dad d
  shld dma
  inr c                     ; even sectors go first, then odd sectors
  inr c
  mov a, c
  cpi 32
  jc wboot2
  mvi c, 1
  jz wboot2
  mvi c, 0
  lxi h, track
  inr m
wboot2:
  dcr b
  jnz wboot1
  jmp gocpm
wboot3:
  lxi h, nosys
  call print
  call conin
  jmp wboot

gocpm:
  mvi a, 0C3h               ; JMP
  sta 0
  lxi h, wboote
  shld 1
  sta 5
  lxi h, bdos
  shld 6
  lxi b, defdma
  call setdma
  lda cdisk
  mov c, a
  ei
  jmp ccp

print:                      ; HL = text terminated by 0
  mov a, m
  ora a
  rz
  mov c, a
  call conout
  inx h
  jmp print

; --- character devices -----------------------------------------------------------------------------------------------

const:                      ; A = 0FFh if a character is ready, otherwise 0
  in contrl
  ani 1
  rz
  mvi a, 0FFh
  ret

conin:                      ; A = character
  in contrl
  rrc
  jnc conin
  in condat
  ani 7Fh
  ret

conout:                     ; C = character
  in contrl
  ani 2
  jz conout
  mov a, c
  out condat
  ret

reader:                     ; no reader: end of file
  mvi a, 1Ah
  ret

listst:                     ; no printer: always ready, prints nothing
  mvi a, 0FFh
list:
punch:
  ret

; --- disks -----------------------------------------------------------------------------------------------------------

home:
  mvi c, 0
settrk:                     ; C = track
  mov a, c
  sta track
  ret

setsec:                     ; C = sector
  mov a, c
  sta sector
  ret

setdma:                     ; BC = address
  mov h, b
  mov l, c
  shld dma
  ret

sectran:                    ; C = logical sector; HL = (C * 17) mod 32
  mov a, c
  rrc
  mov a, c
  jnc sectr1
  xri 16
sectr1:
  mov l, a
  mvi h, 0
  ret

seldsk:                     ; C = drive; HL = disk parameter header, or 0 if the drive has no disk
  lxi h, 0
  mov a, c
  cpi drives
  jnc badsel
  out dsksta
  in dsksta
  ani 2
  jnz badsel
  mov a, c
  sta drive
  mov l, c
  dad h                     ; 16 bytes per header
  dad h
  dad h
  dad h
  lxi d, dph
  dad d
  ret
badsel:                     ; without this, CP/M would select the missing disk again after the warm start
  lda cdisk
  ani 0Fh
  cmp c
  rnz
  xra a
  sta cdisk
  ret

read:                       ; A = 0 if the sector was read
  call seek
  rnz
  mvi e, 3                  ; header of the sector
read1:
  in dsksta
  ral
  jc read1
  in dskdat
  dcr e
  jnz read1
  mvi e, 80h
read2:
  in dsksta
  ora a
  jm read2
  in dskdat
  mov m, a
  inx h
  dcr e
  jnz read2
  xra a
  ret

write:                      ; A = 0 if the sector was written
  call seek
  rnz
  mvi a, 80h                ; start of writing
  out dskctl
  lda track                 ; header: track with the sync bit, sector, 0
  ori 80h
  call putbyte
  lda sector
  call putbyte
  xra a
  call putbyte
  lxi d, 80h                ; D = checksum, E = bytes left
write1:
  mov a, m
  inx h
  call putbyte
  add d
  mov d, a
  dcr e
  jnz write1
  mvi a, 0FFh               ; stop byte, checksum
  call putbyte
  mov a, d
  call putbyte
  mvi e, 5                  ; the rest of the sector, and one byte more to finish writing
write2:
  xra a
  call putbyte
  dcr e
  jnz write2
  ret                       ; A = 0

putbyte:                    ; A = byte; keeps all registers except flags and B
  mov b, a
putby1:
  in dsksta
  rrc
  jc putby1
  mov a, b
  out dskdat
  ret

; Selects the drive, moves the head to the track and waits for the sector.
; Returns HL = DMA address and Z = 1; or Z = 0 and A = 1 if the drive has no disk.
seek:
  lda drive
  out dsksta
  in dsksta
  ani 2
  jnz seekerr
  mvi a, 4                  ; load the head
  out dskctl
  lda drive
  mov e, a
  mvi d, 0
  lxi h, tracks
  dad d                     ; HL = current track of the drive
  mov a, m
  inr a
  jnz seek2

seek1:                      ; the position is unknown: go to track 0
  in dsksta
  ani 40h
  jz seek0
  mvi a, 2
  call step
  jmp seek1
seek0:
  mov m, a

seek2:
  lda track
  cmp m
  jz seek4
  mvi a, 1                  ; step in
  jnc seek3
  inr a                     ; step out
  dcr m
  dcr m
seek3:
  inr m
  call step
  jmp seek2

seek4:
  lda sector
  mov b, a
seek5:
  in dskctl
  rar
  jc seek5
  ani 1Fh
  cmp b
  jnz seek5
  lhld dma
  ret                       ; Z = 1
seekerr:
  mvi a, 1
  ora a
  ret

step:                       ; A = direction
  mov b, a
step1:
  in dsksta
  ani 2
  jnz step1
  mov a, b
  out dskctl
  ret

; --- data ------------------------------------------------------------------------------------------------------------

signon: db 13, 10, '64K CP/M 2.2 for emuStudio', 13, 10, 0
nosys:  db 13, 10, 'Insert a system disk to drive A and press a key', 13, 10, 0

dph:                        ; skew table (unused, see sectran), 3 words for the BDOS, buffer, DPB, checksums, allocation
  dw 0, 0, 0, 0, dirbuf, dpb, csv, alv
  dw 0, 0, 0, 0, dirbuf, dpb, csv + 64, alv + 62
  dw 0, 0, 0, 0, dirbuf, dpb, csv + 128, alv + 124
  dw 0, 0, 0, 0, dirbuf, dpb, csv + 192, alv + 186

dpb:
  dw 32                     ; SPT: sectors per track
  db 4, 15, 0               ; BSH, BLM, EXM: blocks of 2 KB
  dw 495                    ; DSM: blocks - 1
  dw 255                    ; DRM: directory entries - 1
  db 0F0h, 0                ; AL0, AL1: 4 blocks of the directory
  dw 64                     ; CKS
  dw 6                      ; OFF: system tracks

drive:  db 0
track:  db 0
sector: db 0
dma:    dw defdma
tracks: db 0FFh, 0FFh, 0FFh, 0FFh

; Areas without initial values; they are not on the disk
dirbuf equ $
csv    equ dirbuf + 128     ; 64 bytes per drive
alv    equ csv + 256        ; 62 bytes per drive
