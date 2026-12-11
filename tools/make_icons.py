#!/usr/bin/env python3
"""Télécharge les pictogrammes Material Symbols (Rounded) et les convertit en vector drawables.

    python tools/make_icons.py

Source : fonts.google.com/icons (licence Apache 2.0). Aucune dépendance.
"""

from __future__ import annotations

import re
import sys
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "app" / "src" / "main" / "res" / "drawable"
URL = "https://fonts.gstatic.com/s/i/short-term/release/materialsymbolsrounded/{name}/{variant}/24px.svg"

# nom de la ressource -> (symbole, variante)
ICONS = {
    "ic_mic": ("mic", "fill1"),
    "ic_mic_off": ("mic_off", "fill1"),
    "ic_keyboard": ("keyboard", "fill1"),
    "ic_swap_horiz": ("swap_horiz", "default"),
    "ic_volume_up": ("volume_up", "fill1"),
    "ic_stop": ("stop", "fill1"),
    "ic_star": ("star", "default"),
    "ic_star_filled": ("star", "fill1"),
    "ic_fullscreen": ("open_in_full", "default"),
    "ic_history": ("history", "default"),
    "ic_settings": ("settings", "fill1"),
    "ic_delete": ("delete", "fill1"),
    "ic_delete_sweep": ("delete_sweep", "fill1"),
    "ic_forum": ("forum", "fill1"),
    "ic_translate": ("translate", "default"),
    "ic_g_translate": ("g_translate", "fill1"),
    "ic_close": ("close", "default"),
    "ic_check": ("check", "default"),
    "ic_error": ("error", "fill1"),
    "ic_cloud_off": ("cloud_off", "fill1"),
    "ic_key": ("key", "fill1"),
    "ic_arrow_forward": ("arrow_forward", "default"),
    "ic_arrow_downward": ("arrow_downward", "default"),
    "ic_download": ("download", "default"),
    "ic_download_done": ("download_done", "default"),
    "ic_offline_pin": ("offline_pin", "fill1"),
    "ic_language": ("language", "default"),
    "ic_refresh": ("refresh", "default"),
    "ic_info": ("info", "fill1"),
    "ic_auto_awesome": ("auto_awesome", "fill1"),
    "ic_vibration": ("vibration", "default"),
    "ic_speed": ("speed", "fill1"),
    "ic_reply": ("reply", "fill1"),
    "ic_edit": ("edit", "fill1"),
    "ic_record_voice_over": ("record_voice_over", "fill1"),
    "ic_graphic_eq": ("graphic_eq", "default"),
    "ic_smartphone": ("smartphone", "fill1"),
    "ic_wifi_off": ("wifi_off", "default"),
    "ic_expand_more": ("keyboard_arrow_down", "default"),
    "ic_chevron_right": ("chevron_right", "default"),
    "ic_text_fields": ("text_fields", "default"),
    "ic_storage": ("database", "fill1"),
}

TEMPLATE = """<?xml version="1.0" encoding="utf-8"?>
<!-- Material Symbols Rounded "{symbol}" ({variant}), Apache 2.0, fonts.google.com/icons -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="960"
    android:viewportHeight="960">
    <group android:translateY="960">
{paths}
    </group>
</vector>
"""

PATH = """        <path
            android:fillColor="#FFFFFFFF"
            android:pathData="{d}" />"""


def main() -> int:
    OUT.mkdir(parents=True, exist_ok=True)
    only = set(sys.argv[1:])
    failed = []
    for resource, (symbol, variant) in ICONS.items():
        if only and resource not in only:
            continue
        target = OUT / f"{resource}.xml"
        if target.exists() and not only:
            continue
        request = urllib.request.Request(
            URL.format(name=symbol, variant=variant), headers={"User-Agent": "Mozilla/5.0"}
        )
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                svg = response.read().decode("utf-8")
        except Exception as error:  # noqa: BLE001 - on liste tout ce qui a échoué
            failed.append(f"{resource} ({symbol}/{variant}): {error}")
            continue
        if 'viewBox="0 -960 960 960"' not in svg:
            failed.append(f"{resource}: viewBox inattendue")
            continue
        paths = re.findall(r'<path[^>]*\sd="([^"]+)"', svg)
        if not paths:
            failed.append(f"{resource}: aucun tracé")
            continue
        target.write_text(
            TEMPLATE.format(symbol=symbol, variant=variant, paths="\n".join(PATH.format(d=d) for d in paths)),
            encoding="utf-8",
            newline="\n",
        )
        print("ok", resource)
    for line in failed:
        print("ECHEC", line)
    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
