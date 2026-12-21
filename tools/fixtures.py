"""Готовит данные интеграционного теста из результатов JVM-теста FieldTest."""
import json
from pathlib import Path
import sys

target = Path(__file__).resolve().parents[1] / "watch/build/fixtures"
target.mkdir(parents=True, exist_ok=True)
xml = ["<resources>"]
for case in ("mountain", "urban"):
    packets = (Path(sys.argv[1]) / (case + ".txt")).read_text().splitlines()
    assert len(packets) == 32
    for i in range(4):
        name = f"{case.title()}{i}"
        (target / f"{name}.json").write_text(json.dumps(packets[8*i:8*(i+1)]))
        xml.append(f'<jsonData id="{name}" filename="{name}.json"/>')
packets = (Path(sys.argv[1]) / "tiles.txt").read_text().splitlines()
assert 32 < len(packets) <= 384
refs = []
for start in range(0,len(packets),8):
    name = f"Tiles{start}"
    (target / f"{name}.json").write_text(json.dumps(packets[start:start+8]))
    xml.append(f'<jsonData id="{name}" filename="{name}.json"/>')
    refs.append("Rez.JsonData." + name)
atlas = (Path(sys.argv[1]) / "atlas4.txt").read_text().splitlines()
atlas_refs = []
for start in range(0,len(atlas),8):
    name = f"Atlas{start}"
    (target / f"{name}.json").write_text(json.dumps(atlas[start:start+8]))
    xml.append(f'<jsonData id="{name}" filename="{name}.json"/>')
    atlas_refs.append("Rez.JsonData." + name)
for name, filename in [("DeltaCommands","delta7.txt"),("DeltaIndex","inventory7.txt")]:
    (target / f"{name}.json").write_text(json.dumps((Path(sys.argv[1]) / filename).read_text().splitlines()))
    xml.append(f'<jsonData id="{name}" filename="{name}.json"/>')
(target / "test.xml").write_text("\n".join(xml + ["</resources>"]))
(target.parent / "TileIds.mc").write_text("function tileIds(){return [" + ",".join(refs) + "];}\nfunction atlasIds(){return [" + ",".join(atlas_refs) + "];}\n")
