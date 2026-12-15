"""Regenerate the three small test textures used by RenderSelfTest.

Not loaded by the game. Run with Python 3 + Pillow from the repository root:

    python examples/render-selftest/tools/make_assets.py

Outputs:
  assets/textures/fx/render_lab_rune.png      projected decal (RGBA)
  assets/textures/fx/render_lab_sprites.png   2x2 sequence atlas, frames left-to-right then top-to-bottom (RGBA)
  assets/textures/fx/render_lab_vat.png       8 frames x 8 columns, columns 0..5 match Mesh.quad (RGB)
"""
from __future__ import annotations

import math
from pathlib import Path

from PIL import Image, ImageDraw

OUT = Path(__file__).resolve().parents[1] / "assets" / "textures" / "fx"
WHITE = (255, 255, 255, 255)


def make_rune() -> Image.Image:
    """64x64 RGBA rune, drawn at 4x and downsampled."""
    scale, size = 4, 64
    image = Image.new("RGBA", (size * scale, size * scale), (0, 0, 0, 0))
    d = ImageDraw.Draw(image)
    c = size * scale // 2
    for radius, width in ((54, 2), (47, 1)):
        r = radius * scale
        d.ellipse((c - r, c - r, c + r, c + r), outline=WHITE, width=width * scale)
    diamond = [(c, c - 44 * scale), (c + 44 * scale, c), (c, c + 44 * scale), (c - 44 * scale, c), (c, c - 44 * scale)]
    d.line(diamond, fill=(170, 240, 255, 255), width=2 * scale, joint="curve")
    d.line((c - 30 * scale, c, c + 30 * scale, c), fill=WHITE, width=2 * scale)
    d.line((c, c - 30 * scale, c, c + 30 * scale), fill=WHITE, width=2 * scale)
    d.ellipse((c - 9 * scale, c - 9 * scale, c + 9 * scale, c + 9 * scale), outline=WHITE, width=2 * scale)
    d.ellipse((c - 3 * scale, c - 3 * scale, c + 3 * scale, c + 3 * scale), fill=WHITE)
    return image.resize((size, size), Image.Resampling.LANCZOS)


def make_sprite(frame: int) -> Image.Image:
    """One 32x32 white-on-transparent frame; the script supplies the tint."""
    scale, size = 4, 32
    image = Image.new("RGBA", (size * scale, size * scale), (0, 0, 0, 0))
    d = ImageDraw.Draw(image)
    c = size * scale // 2
    if frame == 0:
        d.ellipse((c - 12 * scale, c - 12 * scale, c + 12 * scale, c + 12 * scale), outline=WHITE, width=2 * scale)
        d.ellipse((c - 3 * scale, c - 3 * scale, c + 3 * scale, c + 3 * scale), fill=WHITE)
    elif frame == 1:
        points = []
        for i in range(10):
            radius = (13 if i % 2 == 0 else 6) * scale
            angle = -math.pi / 2 + i * math.pi / 5
            points.append((c + math.cos(angle) * radius, c + math.sin(angle) * radius))
        d.polygon(points, fill=WHITE)
    elif frame == 2:
        points = [(c, c - 13 * scale), (c + 13 * scale, c), (c, c + 13 * scale), (c - 13 * scale, c), (c, c - 13 * scale)]
        d.line(points, fill=WHITE, width=2 * scale, joint="curve")
    else:
        d.rectangle((c - 12 * scale, c - 12 * scale, c + 12 * scale, c + 12 * scale), outline=WHITE, width=2 * scale)
        d.line((c - 7 * scale, c, c + 7 * scale, c), fill=WHITE, width=2 * scale)
        d.line((c, c - 7 * scale, c, c + 7 * scale), fill=WHITE, width=2 * scale)
    return image.resize((size, size), Image.Resampling.LANCZOS)


def make_vat() -> Image.Image:
    """RGB8 displacement map: one frame per row, one mesh vertex per column."""
    # Mesh.quad expands to 6 vertices; the script passes extent = 0.3, so this
    # Y wave moves about +-0.15 blocks. Columns 6..7 are unused padding.
    vat = Image.new("RGB", (8, 8), (128, 128, 128))
    pixels = vat.load()
    for row in range(8):
        for col in range(8):
            if col < 6:
                y = 0.5 * math.sin(2 * math.pi * (row / 8.0 + col * 0.17))
                pixels[col, row] = (128, round(128 + 127 * y), 128)
    return vat


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    make_rune().save(OUT / "render_lab_rune.png")

    atlas = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    for i in range(4):
        atlas.paste(make_sprite(i), ((i % 2) * 32, (i // 2) * 32))
    atlas.save(OUT / "render_lab_sprites.png")

    make_vat().save(OUT / "render_lab_vat.png")
    print("wrote", OUT)


if __name__ == "__main__":
    main()
