# SPDX-FileCopyrightText: 2026 Peter Jakubčo
# SPDX-License-Identifier: GPL-3.0-or-later

from argparse import ArgumentParser
from pathlib import Path
from struct import pack


# Sinclair BASIC keyword tokens used by the program below.
INK = b"\xd9"
PAPER = b"\xda"
BORDER = b"\xe7"
PRINT = b"\xf5"
CLS = b"\xfb"


def number(value):
    # BASIC stores the decimal text followed by the cached integer value.
    return str(value).encode("ascii") + b"\x0e" + pack("<BBHB", 0, 0, value, 0)


def print_text(text):
    return PRINT + b'"' + text.encode("ascii") + b'"'


def basic_line(line_number, body):
    body += b"\r"
    return pack(">H", line_number) + pack("<H", len(body)) + body


def tape_block(flag, payload):
    block = bytes([flag]) + payload
    checksum = 0
    for byte in block:
        checksum ^= byte
    return pack("<H", len(block) + 1) + block + bytes([checksum])


def build_tape():
    lines = (
        (10, b":".join((BORDER + number(1), PAPER + number(1), INK + number(6), CLS))),
        (20, print_text("      BEACON")),
        (30, print_text("")),
        (40, print_text("     .  *  .")),
        (50, INK + number(5)),
        (60, print_text("     --+--")),
        (70, print_text("       |")),
        (80, print_text("       |")),
        (90, print_text("     __|__")),
        (100, print_text("")),
        (110, INK + number(7)),
        (120, print_text("    SIGNAL READY")),
    )
    program = b"".join(basic_line(line_number, body) for line_number, body in lines)
    # Type 0 is a BASIC program. The start line and variable offset follow its size.
    header = pack("<B10sHHH", 0, b"BEACON    ", len(program), lines[0][0], len(program))
    return tape_block(0, header) + tape_block(0xFF, program)


def main():
    parser = ArgumentParser(description="Build the Beacon example tape for the ZX Spectrum 48K.")
    parser.add_argument("output", type=Path, help="output TAP file")
    args = parser.parse_args()
    args.output.write_bytes(build_tape())


if __name__ == "__main__":
    main()
