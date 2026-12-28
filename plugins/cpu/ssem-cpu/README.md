# ssem-cpu

This project is emulator of SSEM machine.
It is part of [emuStudio](https://www.emustudio.net/).

The official documentation can be found [here](https://www.emustudio.net/docdevel/emulator_tutorial/index/#CPU_HOWTO)

In automation, the CPU writes the accumulator, CI and all lines of the memory to a file after the program ends. The setting
`output_file` is its path, `ssem.out` by default; an existing file is overwritten. If
it is empty, no file is written.
