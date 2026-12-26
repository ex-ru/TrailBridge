"""Сверяет общие профили, манифест и комплект установочных файлов без SDK Garmin."""
from xml.etree import ElementTree
from package import root, devices, install

products = ElementTree.parse(root / "watch/manifest.xml").findall(".//{*}product")
ids = [product.attrib["id"] for product in products]
if sorted(ids) != sorted(devices):
    raise SystemExit("Идентификаторы в manifest.xml и devices.json различаются")
if not devices or not set(devices.values()) <= {360, 390, 416, 454}:
    raise SystemExit("Нужен новый профиль экрана и тесты интерфейса")
for model, size in devices.items():
    file = "TrailBridge.prg" if model == "venu3" else f"TrailBridge-{model}.prg"
    if install.count("dist/" + file) != 1 or file not in (root / "README.md").read_text(encoding="utf-8"):
        raise SystemExit(f"Проверьте упаковку и ссылку для {model}")
    print(model, size, file)
