# audiotape-player

This project is emulator of a cassette player for ZX Spectrum computers. It is part of
[emuStudio](https://www.emustudio.net/).

- It plays TAP and TZX tape images to the EAR input. The tape moves only when the CPU runs.
- TZX blocks *CSW recording*, *Generalized data* and *Select* are not supported; they are skipped.
- It cannot record.

Connect it to `zxspectrum-bus`.

To load a program, choose a tape in the list and press *Load*. Then write `LOAD ""` in the ZX Spectrum and press *Play*.
The table shows what is on the tape and where the tape is. A reset of the computer takes the tape out.

Tab *Automation* has steps which are performed one after another. Step *Play tape* waits until the tape ends. Delays are in
seconds of the emulated computer with a 3.5 MHz CPU.

Settings:

- `input_file`: tape image (`.tap` or `.tzx`) which is played from the start of the emulation in automation
- `automation_events`: steps which are performed from the start of the emulation in automation, used instead of
  `input_file`. The window edits the same steps, and performs them when the user wants. Steps are:
  - `LOAD_TAPE:<file>`
  - `DELAY:<seconds>`
  - `PLAY`
  - `STOP`
  - `RESET` and `UNLOAD`: stop the tape and take it out
- `tape_directory`: directory whose tape images are shown in the window, by default `media/` of the emuStudio installation.
  Relative paths of the tape images and this directory start there
