"""Build the optional Townsfolk furniture sample pack. No copied textures required.

Run python3 tools/preview_furniture.py from any directory. Units are sixteenths
of a block. North (-Z) faces the customer, the reader and the pupil. The chair
and pew have backs to the north, so their occupants look south (+Z).
"""

import json
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

OUTPUT = Path(__file__).resolve().parents[1] / "build/libs/townsfolk-furniture-preview.zip"
MATERIALS = {
    "frame": "stripped_dark_oak_log",
    "wood": "spruce_planks",
    "oak": "stripped_oak_log",
    "shadow": "dark_oak_planks",
    "leather": "stripped_mangrove_log",
    "cloth": "cyan_wool",
    "teal": "warped_planks",
    "paper": "sandstone_top",
    "brass": "gold_block",
    "ochre": "yellow_terracotta",
    "ink": "blackstone",
}


class Model:
    def __init__(self):
        self.parts = []

    def box(self, material, x, y, z, X, Y, Z):
        lo, hi = (x, y, z), (X, Y, Z)
        if not all(0 <= a < b <= 16 for a, b in zip(lo, hi)):
            raise ValueError(f"Outside the block: {material} {lo} {hi}")
        for _, other_lo, other_hi in self.parts:
            if all(a < d and b > c for a, b, c, d in zip(lo, hi, other_lo, other_hi)):
                raise ValueError(f"Overlapping parts: {lo} {hi} and {other_lo} {other_hi}")
        self.parts.append((material, lo, hi))

    def covered(self, lo, hi, axis, positive):
        # Omit faces sealed against another cuboid while keeping the open shelves visible.
        for _, a, b in self.parts:
            if (a[axis] == hi[axis] if positive else b[axis] == lo[axis]) and all(
                    a[i] <= lo[i] and hi[i] <= b[i] for i in range(3) if i != axis):
                return True
        return False

    def model(self):
        elements = []
        textures = {"particle": "minecraft:block/spruce_planks"}
        for material, lo, hi in self.parts:
            textures[material] = "minecraft:block/" + MATERIALS[material]
            (x, y, z), (X, Y, Z) = lo, hi
            # Project on a common 16px grid. The grain continues across separate pieces.
            uv = {
                "west": [z, 16 - Y, Z, 16 - y],
                "east": [16 - Z, 16 - Y, 16 - z, 16 - y],
                "down": [x, 16 - Z, X, 16 - z],
                "up": [x, z, X, Z],
                "north": [16 - X, 16 - Y, 16 - x, 16 - y],
                "south": [x, 16 - Y, X, 16 - y],
            }
            faces = {
                side: {"texture": "#" + material, "uv": area}
                for i, (side, area) in enumerate(uv.items())
                if not self.covered(lo, hi, i // 2, i % 2)
            }
            if faces:
                elements.append({"from": lo, "to": hi, "faces": faces})
        return {"parent": "minecraft:block/block", "textures": textures, "elements": elements}


def ledger(box, x, y, z):
    """Open leather ledger with two cream pages, ruled lines and a narrow bookmark."""
    box("leather", x, y, z, x + 7, y + .25, z + 5)
    for dx in (.25, 3.75):
        box("paper", x + dx, y + .25, z + .25, x + dx + 3, y + .625, z + 4.75)
        for dz, length in ((1.25, 1.5), (2.25, 2)):
            box("wood", x + dx + .5, y + .625, z + dz, x + dx + .5 + length, y + .75, z + dz + .25)
    box("ochre", x + 3.25, y + .25, z - .5, x + 3.75, y + .5, z + 4.5)


def market_stall():
    # The original counter collides up to Y=14. The display, till and coins all fit below it.
    m = Model()
    b = m.box
    b("frame", 1, 0, 1, 15, 1.5, 15)
    b("wood", 2, 1.5, 5, 14, 11.5, 15)
    for x in (.5, 14):
        b("frame", x, 1.5, .5, x + 1.5, 11.5, 2)
        b("frame", x, 1.5, 14, x + 1.5, 11.5, 15.5)
        b("wood", x + .25, 1.5, 2, x + 1.25, 11.5, 14)
        b("oak", x, 1.5, 2, x + .25, 2.5, 14)
        b("oak", x + 1.25, 1.5, 2, x + 1.5, 2.5, 14)
        b("brass", x + .25, 9.5, .25, x + 1.25, 10.5, .5)
    # A recessed single drawer with a brass pull, flanked by the dark uprights.
    b("shadow", 2, 1.5, 1, 14, 5, 5)
    b("oak", 2.75, 2, .5, 13.25, 4.5, 1)
    b("frame", 6.5, 2.5, .25, 9.5, 4, .5)
    b("brass", 7, 3, 0, 9, 3.75, .25)
    b("teal", 2, 5, .5, 14, 5.5, 5)
    # Open display. Two bottles with contrasting necks and a stack of bound books.
    b("teal", 2.75, 5.5, 1.5, 5, 8.5, 4)
    b("paper", 3, 6.25, 1.25, 4.75, 7.5, 1.5)
    b("teal", 3.25, 8.5, 2, 4.5, 9.75, 3.5)
    b("brass", 3, 9.75, 1.75, 4.75, 10.25, 3.75)
    b("ochre", 5.5, 5.5, 2, 7.5, 7.5, 4)
    b("oak", 6, 7.5, 2.5, 7, 8.25, 3.5)
    for x, y, cover in ((8.25, 5.5, "leather"), (8.75, 7, "teal")):
        b(cover, x, y, 1, x + 4.5, y + 1.5, 4)
        b("paper", x + .25, y + .25, .75, x + 4, y + 1.25, 1)
        b("ochre", x + 3, y + .25, .5, x + 3.5, y + 1.25, .75)
    b("frame", 0, 11.5, .5, 16, 12, 16)
    b("oak", 0, 12, .5, 16, 13, 16)
    for start, end in ((0, 2), (7, 16)):
        b("frame", start, 11.5, 0, end, 12, .5)
        b("oak", start, 12, 0, end, 13, .5)
    # Runner wraps over the front edge. The rest of the counter stays clear.
    b("cloth", 2, 13, 0, 7, 13.25, 16)
    b("cloth", 2, 10.75, 0, 7, 13, .5)
    b("ochre", 2, 10.5, 0, 7, 10.75, .5)
    b("brass", 3, 13.25, 4, 4.5, 13.5, 5.5)
    b("brass", 4.75, 13.25, 6, 6.25, 13.75, 7.5)
    ledger(b, 8, 13, 8)
    return m


def chair():
    m = Model()
    b = m.box
    for x in (2, 12):
        for z in (2, 12):
            b("frame", x, 0, z, x + 2, 6, z + 2)
        b("wood", x + .5, 2, 4, x + 1.5, 3, 12)
        b("frame", x, 8, 1, x + 2, 14, 3)
        b("brass", x + .5, 14.5, 3, x + 1.5, 15.5, 3.25)
    b("frame", 1, 6, 1, 15, 7, 15)
    b("oak", 1, 7, 1, 15, 8, 3)
    b("oak", 1, 7, 3, 2, 8, 15)
    b("oak", 14, 7, 3, 15, 8, 15)
    b("cloth", 2, 7, 3, 14, 8, 15)
    b("wood", 4, 10, 1.5, 12, 14, 2.5)
    b("teal", 5, 10.5, 2.5, 11, 13.5, 3)
    b("brass", 7.5, 11.5, 3, 8.5, 12.5, 3.25)
    b("frame", 1.5, 14, 1, 14.5, 16, 3)
    return m


def pew():
    # Continuous planks join across block boundaries when the pew is extended.
    m = Model()
    b = m.box
    for x in (1, 13):
        b("frame", x, 0, 1, x + 2, 1, 15)
        b("wood", x, 1, 3, x + 2, 6, 13)
        b("frame", x, 8, 0, x + 2, 13, 2)
        b("brass", x + .5, 10, 2, x + 1.5, 11, 2.25)
    b("frame", 3, 2, 6, 13, 3, 8)
    b("frame", 0, 6, 1, 16, 6.75, 15)
    b("oak", 0, 6.75, 0, 16, 8, 7.75)
    b("oak", 0, 6.75, 8, 16, 8, 15.5)
    b("wood", 3, 9, .25, 13, 13, 1.75)
    b("teal", 3, 12, 1.75, 13, 13, 2)
    b("frame", 0, 13, 0, 16, 14.5, 2)
    b("oak", 0, 14.5, 0, 16, 15, 2)
    return m


def mission_board():
    m = Model()
    b = m.box
    for x in (1.5, 12.5):
        b("frame", x, 0, 7, x + 2, 14.5, 9)
        b("brass", x + .5, 12, 6.75, x + 1.5, 13, 7)
    b("wood", 3.5, 5, 7.5, 12.5, 14.5, 8.5)
    b("frame", 1, 14.5, 6, 15, 15.5, 10)
    b("teal", 1.5, 15.5, 6.5, 14.5, 16, 9.5)
    b("oak", 1.5, 4, 6.25, 14.5, 5, 7)
    b("frame", 3.5, 4, 7, 12.5, 5, 9)
    # Pin a long notice, a shorter note and a sealed slip at different depths.
    for x, y, w, height, pin in ((4, 6, 3.5, 7, "leather"), (8, 9, 4, 5, "teal"), (8.5, 5.5, 3, 3, "brass")):
        b("paper", x, y, 7, x + w, y + height, 7.5)
        b(pin, x + 1, y + height - 1, 6.5, x + 2, y + height, 7)
        for n in range(1 if height == 3 else 3):
            b("wood", x + .5, y + height - 2 - n, 6.75, x + w - .5 - (n % 2), y + height - 1.5 - n, 7)
    return m


def school_desk():
    m = Model()
    b = m.box
    for x in (1.5, 12.5):
        for z in (1.5, 12.5):
            b("frame", x, 0, z, x + 2, 12, z + 2)
        b("wood", x, 8, 3.5, x + 2, 12, 12.5)
        b("brass", x + .5, 10, 1.25, x + 1.5, 11, 1.5)
    b("wood", 3.5, 3, 12.5, 12.5, 12, 14.5)
    b("shadow", 3.5, 7, 1.5, 12.5, 8, 12.5)
    for y, material, x in ((8, "teal", 7), (9, "leather", 6.5)):
        b(material, x, y, 2.5, x + 5, y + 1, 8)
        b("paper", x + .25, y + .25, 2.25, x + 4.75, y + .75, 2.5)
    b("frame", 0, 12, 0, 16, 12.5, 16)
    b("oak", 0, 12.5, 0, 16, 13.5, 16)
    b("frame", .5, 13.5, 14, 15.5, 15, 15.5)
    ledger(b, 4.5, 13.5, 3)
    b("teal", 2, 13.5, 10, 4, 14.5, 12)
    b("ink", 2.5, 14.5, 10.5, 3.5, 15, 11.5)
    b("ochre", 6, 13.5, 11, 11, 13.875, 11.5)
    b("ink", 11, 13.5, 11, 11.5, 13.875, 11.5)
    return m


def build():
    files = {"pack.mcmeta": {"pack": {"pack_format": 34, "description": "Townsfolk • Мебель и прилавки | Furniture preview"}}}
    for maker in (market_stall, chair, pew, mission_board, school_desk):
        name = maker.__name__
        model = maker().model()
        files[f"assets/townsfolk/models/block/{name}.json"] = model
        print(name, len(model["elements"]), "cuboids")
        if name in ("chair", "pew"):
            files[f"assets/townsfolk/models/item/{name}.json"] = {
                "parent": "townsfolk:block/" + name,
                "display": {"gui": {"rotation": [30, 45, 0], "translation": [0, 0, 0], "scale": [.625] * 3}},
            }
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(OUTPUT, "w") as archive:
        for path, obj in files.items():
            archive.writestr(ZipInfo(path), json.dumps(obj, ensure_ascii=False, indent=2).encode(), ZIP_DEFLATED)
    OUTPUT.with_suffix(".txt").write_text(
        "Townsfolk • Примерка мебели для Minecraft 1.21.1\n\n"
        "Положите ZIP в resourcepacks и включите его в меню наборов ресурсов выше других наборов мебели. "
        "Пак меняет вид пяти блоков Townsfolk. Отключите его, чтобы вернуть привычные модели.\n\n"
        "У блоков с facing=north встаньте с северной стороны (−Z), чтобы увидеть витрину, "
        "объявления и тетрадь на парте. Стул и скамью лучше смотреть с юга (+Z), со стороны сиденья. "
        "При повороте блока ориентиры поворачиваются вместе с ним.\n",
        encoding="utf-8",
    )
    print(OUTPUT)


if __name__ == "__main__":
    build()
