# ZX Spectrum 48K keyboard artwork

`keyboard.mp` defines the case, the 40 keys with all their legends, and the states of the keys.
It exports the artwork and the click regions from the same key definitions.

With MetaPost and the TeX Live Latin Modern fonts installed, run
`mpost keyboard.mp` in this directory to preview the SVG artwork.

To refresh the bundled artwork from the repository root, run:

```bash
source_dir="$PWD/resources/backgrounds/zxspectrum_48k_keyboard"
plugin_art="$PWD/plugins/device/zxspectrum-ula/src/main/resources/net/emustudio/plugins/device/zxspectrum/ula/gui/keyboard"
build_dir=$(mktemp -d)
(
  cd "$build_dir" &&
  mpost -halt-on-error -s 'outputformat="png"' "$source_dir/keyboard.mp" &&
  cp keyboard.png keyboard-hover.png keyboard-pressed.png keyboard-keys.tsv "$plugin_art/"
)
```

The plugin loads the 2× PNG exports and key map from its built-in resources. The first column of the key map is the
number of the key in the matrix: half-row * 5 + bit.
