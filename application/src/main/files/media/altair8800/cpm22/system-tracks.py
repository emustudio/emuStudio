#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
# SPDX-License-Identifier: GPL-3.0-or-later
"""Writes the system tracks of cpm22.dsk. See README.md for the whole procedure."""
import sys

SECTOR, SPT = 137, 32
BOOT, CORE, BIOS = 0, 0x0E00, 0x0E00 + 0x1600  # where mdbl.bin loads the parts; see boot.asm
CORE_ADDRESS, BIOS_ADDRESS = 0xDC00, 0xF200


def load_hex(path, origin):
    data = bytearray()
    for line in open(path):
        record = bytes.fromhex(line.strip()[1:])
        if record[3] == 0:
            start = int.from_bytes(record[1:3], 'big') - origin
            data.extend(bytes(max(0, start + record[0] - len(data))))
            data[start:start + record[0]] = record[4:4 + record[0]]
    return data


def main(disk, boot, core, bios):
    system = bytearray(5 * SPT * 128)
    core = open(core, 'rb').read()[:BIOS - CORE]
    for offset, part in ((BOOT, load_hex(boot, 0)), (CORE, core), (BIOS, load_hex(bios, BIOS_ADDRESS))):
        system[offset:offset + len(part)] = part

    # Even sectors go first, then odd ones. The boot loader starts at sector 8 of track 0.
    order = [*range(0, SPT, 2), *range(1, SPT, 2)]
    positions = [(track, sector) for track in range(6) for sector in order][4:]
    with open(disk, 'r+b') as image:
        for index in range(len(system) // 128):
            track, sector = positions[index]
            record = system[index * 128:(index + 1) * 128]
            image.seek((track * SPT + sector) * SECTOR)
            image.write(bytes([track | 0x80, sector, 0]) + record + bytes([0xFF, sum(record) & 0xFF, 0, 0, 0, 0]))


if __name__ == '__main__':
    if len(sys.argv) != 5:
        sys.exit('Usage: system-tracks.py DISK BOOT.HEX CPM.SYS BIOS.HEX')
    main(*sys.argv[1:])
