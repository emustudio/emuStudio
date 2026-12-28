# pc-video

Display adapter of the IBM PC/XT: CGA with a color display, or MDA with a monochrome display. It is part of
[emuStudio](https://www.emustudio.net/).

- CGA has text modes 40x25 and 80x25 and graphics modes 320x200 (4 colors) and 640x200 (2 colors).
- MDA has the text mode 80x25 with characters of 9x14 pixels.
- The picture is in an IBM 5153 (CGA) or IBM 5151 (MDA) monitor. Drag its contrast and brightness knobs up or down, or
  use the mouse wheel over them. Click the power knob of the IBM 5153 to turn it off and on.
- Click the picture, then type. The button below shows the keyboard of the IBM PC/XT, where Ctrl, Shift and Alt stay pressed until
  they are clicked again.

Connect it to `ibm-xt-board`, which provides the memory and keyboard and uses the adapter.

## Settings

| Name          | Description                                                                                |
|---------------|--------------------------------------------------------------------------------------------|
| `display`     | `CGA` (default) or `MDA`. The switches of the board follow it.                             |
| `output_file` | File to which automation saves the text of the screen when it ends. By default, it does not |

See the [documentation]. `src/main/resources` contains the character ROMs; see `ASSETS.md` there for their origin.

[documentation]: https://www.emustudio.net/documentation/user/ibmpcxt/pc-video
