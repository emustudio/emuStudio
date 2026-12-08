# IBM PC XT 5160 keyboard artwork

`keyboard.mp` defines the case, badge, US 83-key layout, and keycap states.
It exports the artwork and the click regions from the same key definitions.

With MetaPost and the TeX Live Latin Modern fonts installed, run
`mpost keyboard.mp` in this directory to preview the SVG artwork.

To refresh the bundled artwork from the repository root, run:

```bash
source_dir="$PWD/resources/backgrounds/ibm_pc5160_keyboard"
plugin_art="$PWD/plugins/device/pc-video/src/main/resources/net/emustudio/plugins/device/pcvideo/keyboard"
build_dir=$(mktemp -d)
(
  cd "$build_dir" &&
  mpost -halt-on-error -s 'outputformat="png"' "$source_dir/keyboard.mp" &&
  cp keyboard.png keyboard-hover.png keyboard-pressed.png keyboard-keys.tsv "$plugin_art/"
)
```

The plugin loads the 2× PNG exports and key map from its built-in resources.
