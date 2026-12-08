#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Peter Jakubčo
# SPDX-License-Identifier: GPL-3.0-or-later
"""Regenerate bundled 22px and 44px icons; --check verifies resources."""

import argparse
import json
from pathlib import Path
import subprocess
import tempfile


def render_icon(source, output, size, flip=False):
    command = [
        "magick",
        "-background",
        "none",
        "-density",
        "192",
        str(source),
    ]
    if flip:
        command.append("-flop")
    command += [
        "-resize",
        f"{size}x{size}!",
        "-strip",
        "PNG32:" + str(output),
    ]
    subprocess.run(command, check=True, capture_output=True)
    return output.read_bytes()


def check_packaged_images(root, manifest):
    expected = {entry["target"] for entry in manifest}
    expected.update(
        str(Path(target).with_name(Path(target).stem + "@2x.png"))
        for target in list(expected)
    )
    # These images are packaged at their native sizes instead of as 22px/44px icons.
    artwork_sizes = {
        "plugins/device/pc-video/src/main/resources/net/emustudio/plugins/device/pcvideo/ibm-5151-monitor.png": "1462x1014",
        "plugins/device/pc-video/src/main/resources/net/emustudio/plugins/device/pcvideo/ibm-5153-monitor.png": "1469x1015",
        "plugins/device/altair8800-frontpanel/src/main/resources/net/emustudio/plugins/device/altair8800/frontpanel/altair-8800-nameplate.png": "900x76",
        "plugins/device/altair8800-frontpanel/src/main/resources/net/emustudio/plugins/device/altair8800/frontpanel/altair-8800-nameplate@2x.png": "1800x152",
    }
    expected.update(artwork_sizes)
    backgrounds = {
        "application/src/main/resources/net/emustudio/application/gui/icons/logo.png",
        "plugins/device/adm3A-terminal/src/main/resources/net/emustudio/plugins/device/adm3a/gui/display.png",
        "plugins/device/pc-video/src/main/resources/net/emustudio/plugins/device/pcvideo/keyboard/keyboard.png",
        "plugins/device/pc-video/src/main/resources/net/emustudio/plugins/device/pcvideo/keyboard/keyboard-hover.png",
        "plugins/device/pc-video/src/main/resources/net/emustudio/plugins/device/pcvideo/keyboard/keyboard-pressed.png",
    }
    errors = []
    for module in [root / "application", *(root / "plugins").glob("*/*")]:
        for image in (module / "src/main/resources").rglob("*"):
            if image.suffix.lower() in {".png", ".gif", ".jpg", ".jpeg"}:
                relative = str(image.relative_to(root))
                if relative not in expected and relative not in backgrounds:
                    errors.append("Unmapped image: " + relative)
    for relative in sorted(expected):
        target = root / relative
        if not target.exists():
            if relative in artwork_sizes:
                errors.append("Missing image: " + relative)
            continue
        size = subprocess.check_output(
            ["magick", "identify", "-format", "%wx%h", str(target)], text=True
        )
        icon_size = "44x44" if target.stem.endswith("@2x") else "22x22"
        if size != artwork_sizes.get(relative, icon_size):
            errors.append(f"{relative}: {size}")
    return errors


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    sources = Path(__file__).resolve().parent
    root = sources.parent.parent
    manifest = [
        {
            "target": f"{directory}/{name}",
            "source": source.split()[0],
            "flip": source.endswith(" flop"),
        }
        for directory, icons in json.loads(
            (sources / "manifest.json").read_text()
        ).items()
        for name, source in icons.items()
    ]
    errors = []
    with tempfile.TemporaryDirectory() as directory:
        cache = {}
        # Render every catalog SVG, including artwork not currently packaged.
        for source in sorted(sources.rglob("*.svg")):
            for size in (22, 44):
                output = Path(directory) / "render.png"
                data = render_icon(source, output, size)
                cache[(str(source.relative_to(sources)), False, size)] = data
                target = source.with_suffix(".png")
                if size == 44:
                    target = target.with_name(target.stem + "@2x.png")
                if args.check:
                    if not target.exists() or target.read_bytes() != data:
                        errors.append(str(target.relative_to(root)))
                else:
                    target.write_bytes(data)
        for entry in manifest:
            if Path(entry["source"]).suffix != ".svg":
                parser.error("Icon source must be SVG: " + entry["source"])
            for size in (22, 44):
                key = (entry["source"], entry.get("flip", False), size)
                if key not in cache:
                    source = sources / entry["source"]
                    output = Path(directory) / f"{len(cache)}.png"
                    cache[key] = render_icon(source, output, size, flip=key[1])
                target = root / entry["target"]
                if size == 44:
                    target = target.with_name(target.stem + "@2x" + target.suffix)
                if args.check:
                    if not target.exists() or target.read_bytes() != cache[key]:
                        errors.append(str(target.relative_to(root)))
                else:
                    target.parent.mkdir(parents=True, exist_ok=True)
                    target.write_bytes(cache[key])

    errors.extend(check_packaged_images(root, manifest))
    if errors:
        parser.exit(1, "Icon resources need attention:\n" + "\n".join(errors) + "\n")
    print(
        f"{'Verified' if args.check else 'Generated'} {len(manifest)} icon pairs at 22x22 and 44x44"
    )


if __name__ == "__main__":
    main()
