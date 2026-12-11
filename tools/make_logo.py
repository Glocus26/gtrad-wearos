#!/usr/bin/env python3
"""Fabrique les icônes de l'app à partir de l'icône officielle de Google Traduction.

Source : tools/logo/google_translate_play_512.png, l'icône de la fiche Play Store de
com.google.android.apps.translate (nouveau logo en dégradé, novembre 2026), sur fond blanc.

    python tools/make_logo.py            # écrit les ressources dans app/src/main/res
    python tools/make_logo.py --preview DOSSIER   # écrit en plus des aperçus ronds

Dépendances : Pillow et numpy.
"""

from __future__ import annotations

import argparse
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "tools" / "logo" / "google_translate_play_512.png"
RES = ROOT / "app" / "src" / "main" / "res"

# Largeur du logo dans le calque adaptatif de 108 dp (zone visible : disque de 72 dp).
LOGO_WIDTH_DP = 47.0
DENSITIES = {"mdpi": 1.0, "hdpi": 1.5, "xhdpi": 2.0, "xxhdpi": 3.0, "xxxhdpi": 4.0}


def cut_out(source: Image.Image) -> Image.Image:
    """Le logo seul, sur fond transparent, recadré au plus juste."""
    rgb = np.asarray(source.convert("RGB")).astype(np.float64)
    # « Distance au blanc » : 0 sur le fond, ~0,3 sur la feuille bleu clair, ~0,8 sur la bleue.
    ink = (255.0 - rgb).max(axis=2) / 255.0

    # Le fond est le blanc relié aux bords ; le G, blanc lui aussi, reste donc opaque.
    # .copy() : l'image issue de numpy est en lecture seule, floodfill n'y écrirait rien.
    mask = Image.fromarray(np.where(ink < 0.03, 255, 0).astype(np.uint8)).copy()
    ImageDraw.floodfill(mask, (0, 0), 128)
    outside = np.asarray(mask) == 128
    inside = ~outside

    near_outside = np.asarray(
        Image.fromarray((outside * 255).astype(np.uint8)).filter(ImageFilter.MaxFilter(5))
    ) > 0
    band = inside & near_outside

    # Sur le liseré, le pixel est un mélange couleur/blanc : on retrouve la part de couleur en
    # comparant à l'encre la plus dense du voisinage, puis on retire le blanc.
    ink_img = Image.fromarray(np.clip(ink * 255, 0, 255).astype(np.uint8))
    reference = np.asarray(ink_img.filter(ImageFilter.MaxFilter(5))).astype(np.float64) / 255.0
    alpha = np.where(inside, 1.0, 0.0)
    edge_alpha = np.clip(ink / np.maximum(reference, 1e-3), 0.0, 1.0)
    alpha = np.where(band, edge_alpha, alpha)

    safe = np.maximum(alpha, 1e-3)[..., None]
    colour = np.where(band[..., None], 255.0 - (255.0 - rgb) / safe, rgb)
    colour = np.clip(colour, 0, 255)

    rgba = np.dstack([colour, alpha * 255.0]).round().astype(np.uint8)
    image = Image.fromarray(rgba)
    return image.crop(image.getbbox())


def monochrome(logo: Image.Image) -> Image.Image:
    """Silhouette pour les icônes thématisées : feuille pleine + G évidé, feuille claire estompée."""
    px = np.asarray(logo).astype(np.float64)
    r, g, b, a = px[..., 0], px[..., 1], px[..., 2], px[..., 3] / 255.0
    white = (r > 235) & (g > 235) & (b > 235)            # le G
    glyph = (b < 250) & (r < 110)                        # 文, bleu soutenu
    light = (g > 195) & ~white                           # feuille bleu clair
    level = np.where(white, 0.0, np.where(glyph, 1.0, np.where(light, 0.42, 1.0)))
    out = np.zeros_like(px)
    out[..., :3] = 255.0
    out[..., 3] = level * a * 255.0
    return Image.fromarray(out.round().astype(np.uint8))


def on_canvas(logo: Image.Image, canvas_px: int, logo_width_px: float) -> Image.Image:
    scale = logo_width_px / logo.width
    size = (max(1, round(logo.width * scale)), max(1, round(logo.height * scale)))
    resized = logo.resize(size, Image.LANCZOS)
    canvas = Image.new("RGBA", (canvas_px, canvas_px), (0, 0, 0, 0))
    canvas.alpha_composite(resized, ((canvas_px - size[0]) // 2, (canvas_px - size[1]) // 2))
    return canvas


def round_preview(foreground: Image.Image, background=(255, 255, 255, 255)) -> Image.Image:
    """L'icône telle que le lanceur de la montre l'affiche : disque de 72 dp sur 108."""
    size = foreground.width
    visible = round(size * 72 / 108)
    offset = (size - visible) // 2
    layer = Image.new("RGBA", (size, size), background)
    layer.alpha_composite(foreground)
    layer = layer.crop((offset, offset, offset + visible, offset + visible))
    big = 4
    mask = Image.new("L", (visible * big, visible * big), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, visible * big - 1, visible * big - 1), fill=255)
    layer.putalpha(mask.resize((visible, visible), Image.LANCZOS))
    return layer


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--preview", type=Path, default=None)
    parser.add_argument("--width-dp", type=float, default=LOGO_WIDTH_DP)
    args = parser.parse_args()

    logo = cut_out(Image.open(SOURCE))
    mono = monochrome(logo)

    for name, factor in DENSITIES.items():
        folder = RES / f"mipmap-{name}"
        folder.mkdir(parents=True, exist_ok=True)
        canvas = round(108 * factor)
        on_canvas(logo, canvas, args.width_dp * factor).save(folder / "ic_launcher_foreground.png", optimize=True)
        on_canvas(mono, canvas, args.width_dp * factor).save(folder / "ic_launcher_monochrome.png", optimize=True)

    nodpi = RES / "drawable-nodpi"
    nodpi.mkdir(parents=True, exist_ok=True)
    # Logo seul, pour l'intérieur de l'app (en-tête, écrans d'information).
    width = 256
    logo.resize((width, round(logo.height * width / logo.width)), Image.LANCZOS).save(
        nodpi / "logo_translate.png", optimize=True
    )

    if args.preview:
        args.preview.mkdir(parents=True, exist_ok=True)
        fg = on_canvas(logo, 432, args.width_dp * 4)
        round_preview(fg).save(args.preview / "launcher_round.png")
        black = Image.new("RGBA", (320, 320), (0, 0, 0, 255))
        black.alpha_composite(logo.resize((256, round(logo.height * 256 / logo.width)), Image.LANCZOS), (32, 60))
        black.save(args.preview / "logo_on_black.png")
        mono_fg = on_canvas(mono, 432, args.width_dp * 4)
        round_preview(mono_fg, background=(40, 60, 110, 255)).save(args.preview / "launcher_mono.png")
    print("logo", logo.size, "->", RES)


if __name__ == "__main__":
    main()
