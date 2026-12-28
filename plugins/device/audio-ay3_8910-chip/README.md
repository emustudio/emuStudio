# audio-ay3_8910-chip

This project is emulator of the programmable sound generator AY-3-8910 in ZX Spectrum computers. It is part of
[emuStudio](https://www.emustudio.net/).

- It has three tone channels, noise and envelope. The clock of the chip is half of the CPU frequency.
- The window shows the waveform and sets the volume.
- The speaker of ZX Spectrum is emulated by `zxspectrum-ula`.

Connect it to `zxspectrum-bus`. ZX Spectrum 128K and later models have the chip built in; in ZX Spectrum 48K it works as
Didaktik Melodik.

Settings:

- `port_wiring`: ports of the chip:
  - `automatic` (default): by the model of the bus
  - `spectrum`: ZX Spectrum 128K, +2, Pentagon and Didaktik Melodik; select and read `FFFDh`, write `BFFDh`, mask `C002h`
  - `amstrad`: ZX Spectrum +2A, +2B and +3; as `spectrum`, but `BFFDh` can be read, too
  - `timex`: select `F5h`, read and write `F6h`
  - `custom`: ports from the settings below
- `select_port`, `data_port`, `read_ports`, `port_mask`: custom ports as hexadecimal numbers, for example `FFFD`. A port is
  used if it has the same bits as the address where the mask has ones. Missing settings are as in `spectrum`.
- `audio_file`: WAV file where the sound is written instead of the speakers
- `io_port_a_input`: value which programs read from the I/O port A (registers 14 and 15 then work as ports with nothing
  connected). If it is not set, programs read the last written value.
