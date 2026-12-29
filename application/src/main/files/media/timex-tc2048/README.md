# Timex TC2048

The computer starts with [OpenSE BASIC](../zx-spectrum/opense-basic/README.md), because the original ROM cannot be
distributed with emuStudio. To use your own copy of the original:

1. Copy it to this directory as `tc2048.rom`.
2. Set `roms = ["timex-tc2048/tc2048.rom"]` of `zxspectrum-bus` in `config/TimexTC2048.toml`.
