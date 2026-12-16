"""Generate the optional custom sun and full-moon textures for the GoldenHour example.

The game draws both symbols additively, so alpha is used as the glow weight.
Run from anywhere; output goes to ../assets/sky/sun.png and moon.png.
"""

from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "assets" / "sky"


def ss(edge0, edge1, value):
    t = np.clip((value - edge0) / (edge1 - edge0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def sun_image(size=256):
    yy, xx = np.mgrid[0:size, 0:size]
    u = (xx + 0.5) / size * 2.0 - 1.0
    v = (yy + 0.5) / size * 2.0 - 1.0
    r = np.sqrt(u * u + v * v)
    angle = np.arctan2(v, u)

    fade = 1.0 - ss(0.82, 1.0, r)
    core = 1.0 - ss(0.29, 0.335, r)
    corona = np.exp(-np.clip(r - 0.27, 0.0, None) * 6.0) * fade

    def lobes(count, phase, power):
        return (0.5 + 0.5 * np.cos(angle * count + phase)) ** power

    rays = (
        0.50 * lobes(3, 0.8, 2.5)
        + 0.35 * lobes(8, 0.3, 9.0)
        + 0.20 * lobes(16, 1.4, 18.0)
    ) * np.exp(-np.clip(r - 0.25, 0.0, None) * 4.3) * fade

    # A little per-pixel variation keeps the center from looking flat.
    grain = 0.015 * np.sin(u * 41.0 + v * 27.0) * np.sin(v * 33.0 - u * 19.0)
    alpha = np.clip(core + 0.52 * corona + 0.30 * rays, 0.0, 1.0) * fade

    inner = np.array([1.00, 0.97, 0.86])
    middle = np.array([1.00, 0.82, 0.50])
    outer = np.array([1.00, 0.50, 0.20])
    rgb = inner + (middle - inner) * ss(0.20, 0.42, r)[..., None]
    rgb = rgb + (outer - rgb) * ss(0.42, 0.84, r)[..., None]
    rgb = np.clip(rgb + grain[..., None], 0.0, 1.0)

    rgba = np.dstack([rgb, alpha])
    return Image.fromarray((rgba * 255.0 + 0.5).astype(np.uint8), "RGBA")


def moon_image(cell=64, columns=4, rows=2):
    rng = np.random.default_rng(11)
    craters = []
    for _ in range(16):
        angle = rng.uniform(0.0, np.pi * 2.0)
        radius = np.sqrt(rng.uniform(0.0, 0.72)) * 0.78
        craters.append((
            np.cos(angle) * radius,
            np.sin(angle) * radius,
            rng.uniform(0.05, 0.17),
            rng.uniform(0.10, 0.28),
        ))

    yy, xx = np.mgrid[0:cell, 0:cell]
    u = (xx + 0.5) / cell * 2.0 - 1.0
    v = (yy + 0.5) / cell * 2.0 - 1.0
    r = np.sqrt(u * u + v * v)
    nx = u / 0.80
    ny = v / 0.80
    nz = np.sqrt(np.clip(1.0 - nx * nx - ny * ny, 0.0, 1.0))
    disc = 1.0 - ss(0.78, 0.82, r)

    # Soft maria made from a few low-frequency directions.
    maria = (
        np.sin(u * 8.0 + v * 5.0 + 0.7)
        + 0.7 * np.sin(u * 13.0 - v * 9.0 + 2.1)
        + 0.5 * np.cos(u * 19.0 + v * 17.0 + 0.2)
    ) / 2.2
    albedo = 0.90 + 0.11 * maria

    for cx, cy, radius, depth in craters:
        distance = np.sqrt((u - cx) ** 2 + (v - cy) ** 2)
        bowl = 1.0 - ss(radius * 0.35, radius, distance)
        albedo -= depth * bowl * (0.55 + 0.45 * nz)
        rim = np.exp(-((distance - radius) / 0.028) ** 2)
        albedo += depth * 0.55 * rim

    albedo = np.clip(albedo * (0.72 + 0.34 * nz), 0.0, 1.0)
    rgb = np.dstack([albedo * 0.88, albedo * 0.94, albedo * 1.0])
    rgb = np.clip(rgb + 0.035, 0.0, 1.0)
    alpha = disc * (0.82 + 0.18 * nz)
    cell_rgba = np.dstack([rgb, alpha]) * 255.0 + 0.5
    cell_image = cell_rgba.astype(np.uint8)

    full = np.zeros((rows * cell, columns * cell, 4), dtype=np.uint8)
    for row in range(rows):
        for column in range(columns):
            full[row * cell:(row + 1) * cell, column * cell:(column + 1) * cell] = cell_image
    return Image.fromarray(full, "RGBA")


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    sun_image().save(OUT / "sun.png")
    moon_image().save(OUT / "moon.png")
    print("wrote", OUT / "sun.png", OUT / "moon.png")


if __name__ == "__main__":
    main()
