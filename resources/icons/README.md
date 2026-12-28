# emuStudio icons

SVG sources of all icons of the application and plugins, grouped by function: `text`, `emulation`, `inspection`,
`pagination`, `virtual-computer`, `memory`, `application`, and `plugins/<name>`.

`manifest.json` maps packaged files to the sources. Every module packages its own copy, also of an icon which other
modules use, and passes the URL of `name.svg` to the widget. Edit an SVG or the manifest, then run (Python 3):

```sh
python3 resources/icons/generate.py          # copy icons to modules
python3 resources/icons/generate.py --check  # verify, find images which are not in the manifest
```

Only the icon of windows (`favicon`) is rendered to PNG (22×22 and 44×44 `@2x`), which needs ImageMagick.

## Drawing an icon

- size 20×20, outlines 1.5 wide with round ends, no text, no gradients
- `close` and `dock` are 16×16 (in the same 20×20 view box), for narrow headers of panels and tabs
- gray `#6E6E6E` for the shape, one other color for its meaning: blue `#389FD6`, green `#59A869` (run, add),
  red `#DB5860` (delete, stop), yellow `#EDA200`

The application replaces exactly these colors with the ones of the current theme, so there are no dark variants.

The icons and the generator are GPL-3.0-or-later.
