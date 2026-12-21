#!/usr/bin/env python3
"""Build a compact Cyprus overview from a Geofabrik OSM PBF."""
import argparse
import json
from pathlib import Path

import osmium
from shapely.geometry import LineString, box
from shapely.ops import linemerge

AREA = box(32.20, 34.40, 34.75, 35.80)
CLASSES = {
    "motorway": 2, "trunk": 2, "primary": 2,
    "secondary": 3,
}
OUT = Path(__file__).resolve().parents[1] / "watch" / "resources" / "cyprus.json"


class Extract(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.lines = {1: [], 2: [], 3: []}
        self.counts = {1: 0, 2: 0, 3: 0}

    def way(self, w):
        tags = w.tags
        highway = tags.get("highway")
        kind = 1 if tags.get("natural") == "coastline" else CLASSES.get(highway)
        if kind is None:
            return
        coords = [(n.lon, n.lat) for n in w.nodes if n.location.valid()]
        if len(coords) < 2:
            return
        geom = LineString(coords).intersection(AREA)
        if geom.is_empty:
            return
        geoms = [geom] if geom.geom_type == "LineString" else [
            g for g in getattr(geom, "geoms", ()) if g.geom_type == "LineString"
        ]
        for g in geoms:
            if len(g.coords) >= 2 and g.length > 0:
                self.lines[kind].append(g)
                self.counts[kind] += 1


def extract(source):
    h = Extract()
    h.apply_file(str(source), locations=True)
    merged = {}
    for kind, lines in h.lines.items():
        merged[kind] = linemerge(lines)
    return merged, h.counts


def build(merged, tolerance):
    result = []
    for kind in (1, 2, 3):
        geom = merged[kind]
        geoms = [geom] if geom.geom_type == "LineString" else list(getattr(geom, "geoms", ()))
        for g in geoms:
            if g.length < (0.003 if kind == 1 else 0.012):
                continue
            coords = list(g.simplify(tolerance, preserve_topology=False).coords)
            if len(coords) < 2:
                continue
            row = [kind]
            for lon, lat in coords:
                row.extend([round(lat * 100000), round(lon * 100000)])
            result.append((g.length * (4 if kind == 1 else 1.5 if kind == 2 else 1), row))
    return [row for length, row in sorted(result, reverse=True)[:240]]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("pbf", type=Path)
    parser.add_argument("--output", type=Path, default=OUT)
    args = parser.parse_args()
    if not args.pbf.is_file():
        parser.error(f"PBF не найден: {args.pbf}")
    chosen = None
    merged, counts = extract(args.pbf)
    for tol in (0.0005, 0.0008, 0.0011, 0.0015, 0.002, 0.003, 0.004, 0.005, 0.008, 0.012):
        rows = build(merged, tol)
        points = sum((len(r)-1)//2 for r in rows)
        if len(rows) <= 240 and points <= 1700:
            chosen = rows, counts, tol, points
            if points >= 1200:
                break
    if chosen is None:
        raise SystemExit("Не удалось уложить геометрию в лимит")
    rows, counts, tol, points = chosen
    args.output.parent.mkdir(parents=True, exist_ok=True)
    for i in range(4):
        args.output.with_name(f"cyprus{i}.json").write_text(json.dumps(rows[i::4],separators=(",",":"))+"\n",encoding="utf-8")
    print(f"bounds={AREA.bounds} features={counts} lines={len(rows)} points={points} tolerance_deg={tol}")
    print(f"source={args.pbf} output={args.output}")


if __name__ == "__main__":
    main()
