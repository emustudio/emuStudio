# spaceinvaders-display

This project is emulator of the Space Invaders cabinet (Taito, 1978) without its CPU and memory: monitor, controls,
shift register and sounds. It is part of [emuStudio](https://www.emustudio.net/).

Connect it to `8080-cpu` and `byte-mem`. The computer *Space Invaders* (`config/SpaceInvaders.toml`) has everything
connected. ROMs of the game and samples of its sounds are not distributed with emuStudio.

- The monitor shows memory from `2400h` to `3FFFh` as 224 x 256 pixels. It is turned by 90 degrees: 32 bytes make one
  column from the bottom to the top, and bit 0 is the lowest pixel.
- A frame takes 33536 cycles of the CPU (59.5 Hz at 1996.8 kHz). The CPU is interrupted with `RST 1` in the middle of
  the picture and with `RST 2` at its end. If the CPU has interrupts disabled at that moment, the interrupt is lost.
- Pressing a key controls the player whose turn it is.
- The picture and the sound can be recorded to a video (MP4).

| Key         | Control                          |
|-------------|----------------------------------|
| C           | insert a coin                    |
| 1, 2        | start with one or two players    |
| Left, Right | move                             |
| Space       | fire                             |
| T           | tilt                             |

| Port | IN                                                                                   | OUT                      |
|------|--------------------------------------------------------------------------------------|--------------------------|
| 1    | coin (bit 0), 2 players (1), 1 player (2), always 1 (3), fire (4), left (5), right (6) |                          |
| 2    | tilt (bit 2), fire (4), left (5), right (6) of player 2; switches of the cabinet are 0 | shift amount (bits 0-2)  |
| 3    | result of the shift register                                                         | sounds, amplifier (bit 5) |
| 4    |                                                                                      | data to the shift register |
| 5    |                                                                                      | sounds                   |

A sound is played when its bit changes to 1 while the amplifier is on. Files with samples can have any format which
Java can read:

| File    | Sound                | Port and bit | File    | Sound             | Port and bit |
|---------|----------------------|--------------|---------|-------------------|--------------|
| `0.wav` | UFO (repeated)       | 3, bit 0     | `5.wav` | fleet movement 2  | 5, bit 1     |
| `1.wav` | shot                 | 3, bit 1     | `6.wav` | fleet movement 3  | 5, bit 2     |
| `2.wav` | player is hit        | 3, bit 2     | `7.wav` | fleet movement 4  | 5, bit 3     |
| `3.wav` | invader is hit       | 3, bit 3     | `8.wav` | UFO is hit        | 5, bit 4     |
| `4.wav` | fleet movement 1     | 5, bit 0     | `9.wav` | bonus             | 3, bit 4     |

Settings:

- `color_overlay`: if `true` (default), the top of the picture is red and the bottom is green, as with the plastic
  overlay of the cabinet; otherwise the picture is white.
- `sound_samples_directory`: directory with the samples (`space-invaders/sounds` by default). A relative path starts in `media/`
  of the emuStudio installation.
- `input_file`: text file with controls held during the whole automation, one on a line: `COIN`, `START_1`, `START_2`,
  `FIRE`, `LEFT`, `RIGHT` or `TILT`.
- `audio_file`: WAV file where the sound is written. If it is not set, the sound is played; without GUI there is none.
- `screen_file`: PNG file where the picture is written when emuStudio exits.
