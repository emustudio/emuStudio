# vt100-terminal

This project is emulator of a VT100 terminal. It shows the printed characters in a text screen, and understands a subset
of VT100 control sequences. Keys typed into the screen are the input.
The input can be read from a file (setting `input_file`), and the output copied to a file (setting `output_file`).
The value `-` means the standard input or output in automation.
It is part of [emuStudio](https://www.emustudio.net/).

The official documentation can be
found [here](https://www.emustudio.net/docuser/brainduck/index/#terminal-code-brainduck-terminal-code)
