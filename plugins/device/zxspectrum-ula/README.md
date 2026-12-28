# zxspectrum-ula

This project is emulator of the ULA chip of ZX Spectrum computers: picture, speaker, keyboard and tape input. It is part
of [emuStudio](https://www.emustudio.net/).

Connect it only to `zxspectrum-bus`, where the model is set.

- The picture is drawn as CPU cycles pass, so programs can change colours while it is drawn. The border can change
  every 8 pixels, on Pentagon every 2 pixels. It supports the second screen of 128 kB models and video modes of Timex.
- `OUT` to port `FEh` sets the border colour (bits 0-2), MIC (bit 3) and the speaker (bit 4). `IN` reads the keyboard:
  each zero bit in the high byte of the address selects one half-row of keys, and bits 0-4 of the result are the keys
  (0 = pressed). Bit 6 is the tape input; if no tape is connected, older models read their last output there.
- It interrupts the CPU at the start of each frame.
- Keys: letters, digits, Enter and Space as on the Spectrum; Shift is CAPS SHIFT; Ctrl and Alt are SYMBOL SHIFT;
  Backspace is DELETE (CAPS SHIFT + 0); arrows are CAPS SHIFT + 5 - 8; punctuation types the symbol with SYMBOL SHIFT.
- The toolbar is under the picture. The buttons *Keyboard* and *Volume* open sliders.
- The slider *Keyboard* sets the opacity of a picture of the keyboard over the bottom of the screen; 0 % hides it. Its
  labels show what the keys mean alone, with CAPS SHIFT and with SYMBOL SHIFT. The picture is wide, so enlarge the window
  if `border_size` is less than 32. Recorded videos do not have it.
- If the model has joystick ports, arrows and Space can control a joystick instead. Choose it in the window.
- If `kempston-joystick` is connected to the bus, the button *Joystick* passes its keys to it instead of the
  keyboard.
- The picture and the sound can be recorded to a video (MP4).

Settings:

- `border_size`: width of the border in pixels (0, 16, 32 or 48).
- `keyboard_transparency`: how many percent of the screen are visible through the picture of the keyboard (0 - 100;
  100 by default, which hides it). The window saves it when you close it.
- `audio_file`: WAV file where the sound is written. If it is not set, the sound is played; without GUI there is none.
- `screen_file`: file where the screen (6912 bytes, `.scr`) is written when emuStudio exits.

## Test computer

[src/test/resources/smoke](src/test/resources/smoke) has a test computer with `byte-mem`, `z80-cpu`, `as-z80`,
`zxspectrum-bus` and this device, and a self-made screen image `zx-test.scr`. Copy the files to the emuStudio directory
and run:

    ./emuStudio -cf zx-test.toml -i zx-test.asm automation -p 0

The keys in the picture turn green while they are held, the border turns from magenta to yellow while CAPS SHIFT is
held, and the cell next to `INT` changes colour every 32 interrupts. `zx-cli.asm` waits for 100 interrupts, checks that
no key is held and stops; it tests the device without GUI:

    ./emuStudio -cf zx-test.toml -i zx-cli.asm automation --no-gui -p 0 -w 10000
