# kempston-joystick

This project is emulator of the Kempston joystick interface for ZX Spectrum computers. It is part of
[emuStudio](https://www.emustudio.net/).

- Programs read the joystick in port `1Fh`: bit 0 is right, 1 left, 2 down, 3 up and 4 fire (1 = pressed).
- To control it by keys, click on *Joystick keys* in the window of `zxspectrum-ula`. The keys then do not type.
- The window shows movements of the stick and the fire button, by keys and by the gamepad. The keys control the joystick
  also when this window is focused.
- On Linux, the first gamepad (`/dev/input/js*`) controls it, too: its first stick and its first button. The user must have
  the right to read the file.
- If `zxspectrum-beta128` is connected, the joystick does not answer while TR-DOS runs, because both use the same port.

Connect it to `zxspectrum-bus`. Timex and Pentagon have a built-in Kempston port; the plugin adds the gamepad and other
keys to it.

Settings:

- `up_key`, `down_key`, `left_key`, `right_key`, `fire_key`: keys of the joystick; by default arrows and Space.
