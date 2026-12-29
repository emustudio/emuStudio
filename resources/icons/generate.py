#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Peter Jakubčo
# SPDX-License-Identifier: GPL-3.0-or-later
"""Copy icons from the catalog to modules; --check verifies them and finds leftovers."""

import argparse
import json
import subprocess
from pathlib import Path

SOURCES = Path(__file__).resolve().parent
ROOT = SOURCES.parent.parent
IMAGES = {".svg", ".png", ".gif", ".jpg", ".jpeg"}
# Pictures which are not icons
PICTURES = {
    "application/src/main/resources/net/emustudio/application/gui/icons/logo.png",
    "plugins/device/adm3A-terminal/src/main/resources/net/emustudio/plugins/device/adm3a/display.png",
    "plugins/device/altair8800-frontpanel/src/main/resources/net/emustudio/plugins/device/altair8800/frontpanel/gui/altair-8800-nameplate.png",
    "plugins/device/altair8800-frontpanel/src/main/resources/net/emustudio/plugins/device/altair8800/frontpanel/gui/altair-8800-nameplate@2x.png",
    "plugins/device/altair8800-frontpanel/src/main/resources/net/emustudio/plugins/device/altair8800/frontpanel/gui/lamp-off.png",
    "plugins/device/altair8800-frontpanel/src/main/resources/net/emustudio/plugins/device/altair8800/frontpanel/gui/lamp-off@2x.png",
    "plugins/device/altair8800-frontpanel/src/main/resources/net/emustudio/plugins/device/altair8800/frontpanel/gui/lamp-on.png",
    "plugins/device/altair8800-frontpanel/src/main/resources/net/emustudio/plugins/device/altair8800/frontpanel/gui/lamp-on@2x.png",
    "plugins/device/altair8800-frontpanel/src/main/resources/net/emustudio/plugins/device/altair8800/frontpanel/gui/switch-down.png",
    "plugins/device/altair8800-frontpanel/src/main/resources/net/emustudio/plugins/device/altair8800/frontpanel/gui/switch-down@2x.png",
    "plugins/device/altair8800-frontpanel/src/main/resources/net/emustudio/plugins/device/altair8800/frontpanel/gui/switch-up.png",
    "plugins/device/altair8800-frontpanel/src/main/resources/net/emustudio/plugins/device/altair8800/frontpanel/gui/switch-up@2x.png",
    "plugins/device/zxspectrum-ula/src/main/resources/net/emustudio/plugins/device/zxspectrum/ula/gui/keyboard/keyboard.png",
    "plugins/device/zxspectrum-ula/src/main/resources/net/emustudio/plugins/device/zxspectrum/ula/gui/keyboard/keyboard-hover.png",
    "plugins/device/zxspectrum-ula/src/main/resources/net/emustudio/plugins/device/zxspectrum/ula/gui/keyboard/keyboard-pressed.png",
}


def render(source, size):
    command = ["magick", "-background", "none", "-density", "192", str(source)]
    command += ["-resize", f"{size}x{size}!", "-strip", "PNG32:-"]
    return subprocess.run(command, check=True, capture_output=True).stdout


def packaged_icons(manifest):
    """Content of all packaged files by their path."""
    result = {}
    for directory, icons in manifest.items():
        for name, source in icons.items():
            target = Path(directory) / name
            if target.suffix == ".svg":
                result[str(target)] = (SOURCES / source).read_bytes()
            else:
                large = target.with_name(target.stem + "@2x.png")
                result[str(target)] = render(SOURCES / source, 22)
                result[str(large)] = render(SOURCES / source, 44)
    return result


def leftovers(manifest, expected):
    used = {source for icons in manifest.values() for source in icons.values()}
    for source in sorted(SOURCES.rglob("*")):
        if source.suffix in IMAGES and str(source.relative_to(SOURCES)) not in used:
            yield f"Unused icon: {source.relative_to(ROOT)}"
    for module in [ROOT / "application", *sorted((ROOT / "plugins").glob("*/*"))]:
        for image in sorted((module / "src/main/resources").rglob("*")):
            path = str(image.relative_to(ROOT))
            if image.suffix.lower() in IMAGES and path not in expected and path not in PICTURES:
                yield f"Unmapped image: {path}"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    manifest = json.loads((SOURCES / "manifest.json").read_text())
    expected = packaged_icons(manifest)
    errors = []
    for path, content in expected.items():
        target = ROOT / path
        if not args.check:
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(content)
        elif not target.exists() or target.read_bytes() != content:
            errors.append(f"Outdated icon: {path}")
    errors.extend(leftovers(manifest, expected))
    if errors:
        parser.exit(1, "Icons need attention:\n" + "\n".join(errors) + "\n")
    print(f"{'Verified' if args.check else 'Generated'} {len(expected)} files")


if __name__ == "__main__":
    main()
