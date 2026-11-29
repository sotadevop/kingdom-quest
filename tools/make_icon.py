"""Draws the mod icon (a stone castle with a red banner on a green hill) as pixel art.

Writes src/main/resources/assets/kingdomquest/icon.png: drawn at 32x32, scaled up 4x without
smoothing so the pixels stay sharp in Mod Menu and launchers (same style as StoryQuest's icon).

Usage: python3 tools/make_icon.py   (needs Pillow)
"""

from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "src" / "main" / "resources" / "assets" / "kingdomquest" / "icon.png"
SIZE = 32
SCALE = 4

OUTLINE = (34, 30, 28, 255)
STONE = (142, 140, 136, 255)
STONE_LIGHT = (176, 174, 168, 255)
STONE_DARK = (104, 102, 99, 255)
MORTAR = (118, 116, 112, 255)
ROOF = (62, 70, 98, 255)
ROOF_LIGHT = (86, 96, 132, 255)
WOOD = (104, 70, 40, 255)
WOOD_DARK = (74, 48, 26, 255)
GATE = (40, 28, 18, 255)
WINDOW = (255, 206, 92, 255)
RED = (196, 44, 40, 255)
RED_DARK = (146, 28, 28, 255)
GOLD = (236, 190, 72, 255)
POLE = (92, 64, 38, 255)
GRASS = (98, 160, 58, 255)
GRASS_LIGHT = (126, 186, 76, 255)
GRASS_DARK = (70, 122, 40, 255)


def block(d, x0, y0, x1, y1):
    """A stone block with a light top-left and a dark bottom-right edge, outlined."""
    d.rectangle([x0, y0, x1, y1], fill=OUTLINE)
    d.rectangle([x0 + 1, y0 + 1, x1 - 1, y1 - 1], fill=STONE)
    d.line([x0 + 1, y0 + 1, x1 - 1, y0 + 1], fill=STONE_LIGHT)
    d.line([x0 + 1, y0 + 1, x0 + 1, y1 - 1], fill=STONE_LIGHT)
    d.line([x0 + 1, y1 - 1, x1 - 1, y1 - 1], fill=STONE_DARK)
    d.line([x1 - 1, y0 + 1, x1 - 1, y1 - 1], fill=STONE_DARK)


def courses(d, x0, y0, x1, y1, offset=0):
    """Brick courses: a mortar line every 3 rows, joints staggered."""
    for y in range(y0 + 3, y1, 3):
        d.line([x0, y, x1, y], fill=MORTAR)
        row = (y - y0) // 3 + offset
        for x in range(x0 + (2 if row % 2 else 0), x1, 4):
            d.point((x, y - 1), fill=MORTAR)


def battlements(d, x0, x1, y):
    """Merlons on top of a wall, every other pixel pair."""
    for x in range(x0, x1 + 1, 3):
        d.rectangle([x, y - 2, min(x + 1, x1), y], fill=OUTLINE)
        d.point((x, y - 1), fill=STONE_LIGHT)
        if x + 1 <= x1:
            d.point((x + 1, y - 1), fill=STONE)


def main():
    img = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    # the hill
    d.ellipse([-6, 24, 37, 44], fill=OUTLINE)
    d.ellipse([-5, 25, 36, 44], fill=GRASS)
    d.ellipse([2, 25, 20, 30], fill=GRASS_LIGHT)
    for x in (3, 9, 22, 27):
        d.point((x, 29), fill=GRASS_DARK)

    # the wall between the towers, with the gate
    block(d, 6, 16, 25, 27)
    courses(d, 8, 17, 23, 26)
    battlements(d, 7, 24, 16)
    d.rectangle([13, 20, 18, 27], fill=OUTLINE)
    d.rectangle([14, 21, 17, 27], fill=GATE)
    d.line([14, 21, 17, 21], fill=WOOD_DARK)
    for x in (14, 16):
        d.line([x, 22, x, 27], fill=WOOD)

    # the two towers with pointed roofs
    for x0 in (2, 23):
        block(d, x0, 12, x0 + 6, 27)
        courses(d, x0 + 1, 13, x0 + 5, 26, offset=x0)
        d.point((x0 + 3, 17), fill=OUTLINE)
        d.point((x0 + 3, 18), fill=WINDOW)
        d.polygon([(x0 - 1, 12), (x0 + 3, 5), (x0 + 7, 12)], fill=OUTLINE)
        d.polygon([(x0, 11), (x0 + 3, 6), (x0 + 6, 11)], fill=ROOF)
        d.line([x0 + 1, 11, x0 + 3, 7], fill=ROOF_LIGHT)

    # the keep in the middle, taller
    block(d, 11, 7, 20, 20)
    courses(d, 12, 8, 19, 19, offset=1)
    battlements(d, 11, 20, 7)
    d.rectangle([14, 11, 17, 14], fill=OUTLINE)
    d.rectangle([15, 12, 16, 14], fill=WINDOW)

    # the banner on the keep
    d.line([15, 0, 15, 5], fill=POLE)
    d.rectangle([16, 0, 21, 4], fill=RED)
    d.line([16, 4, 21, 4], fill=RED_DARK)
    d.point((21, 4), fill=(0, 0, 0, 0))
    d.point((18, 2), fill=GOLD)
    d.point((19, 1), fill=GOLD)
    d.point((19, 3), fill=GOLD)

    OUT.parent.mkdir(parents=True, exist_ok=True)
    img.resize((SIZE * SCALE, SIZE * SCALE), Image.NEAREST).save(OUT)
    print(f"Wrote {OUT.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
