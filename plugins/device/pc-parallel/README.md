# pc-parallel

Parallel ports with printers for the IBM PC/XT. It is part of [emuStudio](https://www.emustudio.net/).

- Up to three printers, at ports 3BCh, 378h and 278h. They share IRQ 7.
- Printed bytes are kept in memory, up to 16 MiB per printer; then the printer reports it is out of paper. They can be also
  appended to a file.
- The window saves the bytes, prints them as DOS text, or sends them unchanged to a printer of the host computer.

Connect it to `ibm-xt-board` and `pc-pic`.

## Settings

| Name                                                   | Description                                                 |
|--------------------------------------------------------|-------------------------------------------------------------|
| `enabled_3bc`, `enabled_378`, `enabled_278`             | If the port is installed (default true)                     |
| `output_file_3bc`, `output_file_378`, `output_file_278` | File to which printed bytes are appended. None by default.  |

See the [documentation].

[documentation]: https://www.emustudio.net/documentation/user/ibmpcxt/pc-parallel
