"""Снимок каталога Mapsforge. Загружаются только HTML-индексы."""
from pathlib import Path
import re
from urllib.request import urlopen

base = "https://download.mapsforge.org/maps/v5/"
target = Path(__file__).resolve().parents[1] / "android/app/src/main/assets/maps.txt"
paths = []
areas = ["europe", "asia", "africa", "australia-oceania", "central-america",
         "north-america", "south-america", "russia"]
for area in areas:
    html = urlopen(base + area + "/", timeout=45).read().decode()
    names = re.findall(r'href="([a-zA-Z0-9._-]+[.]map)"', html)
    print(area, len(names))
    paths.extend(area + "/" + name for name in names)
    if area.count("/") < 2:
        for folder in re.findall(r'href="([a-z0-9-]+)/"', html):
            child = area + "/" + folder
            if child not in areas:
                areas.append(child)
assert "europe/cyprus.map" in paths and len(paths) > 100
target.parent.mkdir(parents=True, exist_ok=True)
target.write_text("\n".join(sorted(set(paths))) + "\n", encoding="utf-8")
