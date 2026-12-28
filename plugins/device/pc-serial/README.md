# pc-serial

Serial port with UART 8250 for the IBM PC/XT. It is part of [emuStudio](https://www.emustudio.net/).

- COM1 uses ports 3F8h - 3FFh and IRQ 4, COM2 uses ports 2F8h - 2FFh and IRQ 3. A computer can have both.
- The port works with a connected terminal (for example `vt100-terminal`), with files, or returns what it transmits.
- The speed follows the divisor which a program sets.

Connect it to `ibm-xt-board`, `pc-pic` and optionally to a terminal.

## Settings

| Name          | Description                                                                                            |
|---------------|--------------------------------------------------------------------------------------------------------|
| `port`        | `COM1` (default) or `COM2`                                                                             |
| `mode`        | `TERMINAL` (default), `FILES` or `LOOPBACK`                                                            |
| `input_file`  | Bytes to receive in the mode `FILES`. Reset starts from the beginning.                                 |
| `output_file` | File for transmitted bytes in the mode `FILES`. It is overwritten when the computer starts.            |

See the [documentation].

[documentation]: https://www.emustudio.net/documentation/user/ibmpcxt/pc-serial
