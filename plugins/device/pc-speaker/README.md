# pc-speaker

Speaker of the IBM PC/XT. It is part of [emuStudio](https://www.emustudio.net/).

The motherboard drives the speaker by channel 2 of the interval timer and by bits 0 and 1 of port 61h. The sound is
played only if emuStudio runs with GUI.

## Settings

| Name     | Description                                                                |
|----------|----------------------------------------------------------------------------|
| `volume` | Volume in percent (0 - 100, default 100). It can be changed in the window. |

See the [documentation].

[documentation]: https://www.emustudio.net/documentation/user/ibmpcxt/pc-speaker
