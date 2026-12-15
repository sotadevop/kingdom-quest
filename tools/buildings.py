"""Generates the KingdomQuest building templates (JSON) for every style and level.

Run: python3 tools/buildings.py            -> writes src/main/resources/kingdomquest/buildings/<style>/<id>.json
     python3 tools/buildings.py --render   -> also renders previews into build/previews (needs ../ref assets, see render.py)

Plot: 15 x 15 (x 0..14, z 0..14), entrance faces south (+z). y=0 is the first layer above the ground,
y=-1 is the ground itself (paths). The heart (campfire) is always at HEART, so upgrades keep it in place.
The kingdom color is written as the token {color} in block names and swapped by the mod.
"""
import json, os, sys

HEART = (7, 0, 10)
PLOT = (15, 8, 15)
OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "kingdomquest", "buildings")

STYLES = {
    # Central European: canvas tents, quartz canvas with a diorite hem
    "temperate": dict(canvas="smooth_quartz_stairs", hem="polished_diorite_stairs", ridge="smooth_quartz_slab",
                      gable="white_wool", pole="spruce_fence", wood="spruce", path=("dirt_path", "coarse_dirt"), snow=False),
    # Norse: wooden A-frame huts, cobblestone hem, spruce, braziers, snow on the ground
    "frozen": dict(canvas="spruce_stairs", hem="cobblestone_stairs", ridge="spruce_slab",
                   gable="spruce_planks", pole="spruce_fence", wood="spruce", path=("coarse_dirt", "podzol"), snow=True),
    # Moorish / North African: sandstone, acacia, flat roofs, terracotta accents
    "arid": dict(canvas="smooth_sandstone_stairs", hem="sandstone_stairs", ridge="smooth_sandstone_slab",
                 gable="orange_terracotta", pole="acacia_fence", wood="acacia", path=("dirt_path", "coarse_dirt"), snow=False),
    # Scottish Highlands: grey stone, dark slate roofs, spruce
    "highland": dict(canvas="dark_oak_stairs", hem="cobblestone_stairs", ridge="dark_oak_slab",
                     gable="cobblestone", pole="spruce_fence", wood="spruce", path=("coarse_dirt", "gravel"), snow=False),
    # Southeast Asian: jungle wood and bamboo on stilts, steep leafy roofs
    "wild": dict(canvas="bamboo_mosaic_stairs", hem="jungle_stairs", ridge="bamboo_mosaic_slab",
                 gable="bamboo_planks", pole="bamboo_fence", wood="jungle", path=("dirt_path", "rooted_dirt"), snow=False),
}

# per style building materials for the bigger buildings
MAT = {
    "temperate": dict(roof="brick_stairs", roof_slab="brick_slab", wall="calcite", frame="stripped_oak_log", stone="stone_bricks",
                      alt="mossy_stone_bricks", top="stone_brick_wall", log="oak_log"),
    "frozen": dict(roof="spruce_stairs", roof_slab="spruce_slab", wall="spruce_planks", frame="stripped_spruce_log", stone="cobblestone",
                   alt="mossy_cobblestone", top="cobblestone_wall", log="spruce_log"),
    "arid": dict(roof="smooth_sandstone_stairs", roof_slab="smooth_sandstone_slab", wall="smooth_sandstone", frame="stripped_acacia_log",
                 stone="sandstone", alt="chiseled_sandstone", top="sandstone_wall", log="acacia_log"),
    "highland": dict(roof="deepslate_tile_stairs", roof_slab="deepslate_tile_slab", wall="cobblestone", frame="stripped_spruce_log",
                     stone="stone_bricks", alt="cracked_stone_bricks", top="cobblestone_wall", log="spruce_log"),
    "wild": dict(roof="jungle_stairs", roof_slab="jungle_slab", wall="bamboo_planks", frame="stripped_jungle_log", stone="mossy_cobblestone",
                 alt="cobblestone", top="mossy_cobblestone_wall", log="jungle_log"),
}


class B:
    def __init__(self):
        self.b = {}
        self.seg = None  # road/lamp segment of the next blocks (see SEGMENTS), None = always
        self.segs = {}
        self.anchor = None  # terrain-following templates: column whose ground height this block follows
        self.anchors = {}

    def put(self, x, y, z, name, **p):
        self.b[(x, y, z)] = (name if ":" in name or name.startswith("{") else "minecraft:" + name,
                             {k: str(v).lower() for k, v in p.items()})
        if self.seg is not None:
            self.segs[(x, y, z)] = self.seg
        if self.anchor is not None:
            self.anchors[(x, y, z)] = self.anchor


ST = dict(half="bottom", shape="straight", waterlogged="false")


def a_frame(b, s, x0, z0, length, width=5, open_front=True, crossed=False, rise=1):
    """Hollow A-frame tent/hut, entrance at z0+length (south). width 5 or 7. {rise} blocks of upright side wall
    under the slopes, so you can stand inside without lanterns in your face."""
    half = width // 2
    for z in range(z0, z0 + length):
        for y in range(rise):
            b.put(x0, y, z, s["gable"])
            b.put(x0 + width - 1, y, z, s["gable"])
        for i in range(half):
            mat = s["hem"] if i == 0 else s["canvas"]
            b.put(x0 + i, i + rise, z, mat, facing="east", **ST)
            b.put(x0 + width - 1 - i, i + rise, z, mat, facing="west", **ST)
        b.put(x0 + half, half + rise, z, s["ridge"], type="bottom", waterlogged="false")
    # back gable closed
    for y in range(rise):
        for x in range(x0, x0 + width):
            b.put(x, y, z0, s["gable"])
    for i in range(1, half + 1):
        for x in range(x0 + i, x0 + width - i):
            b.put(x, i - 1 + rise, z0, s["gable"])
    # ridge pole tips
    b.put(x0 + half, half + rise, z0 - 1, s["pole"])
    b.put(x0 + half, half + rise, z0 + length, s["pole"])
    if crossed:  # Norse carved gable ends: crossed boards above the ridge
        for zz in (z0 - 1, z0 + length):
            b.put(x0 + half - 1, half + rise, zz, s["wood"] + "_fence")
            b.put(x0 + half + 1, half + rise, zz, s["wood"] + "_fence")
    # a plank floor with a rug down the middle, and nothing inside but what the tent holds: no grass, saplings or
    # bamboo growing through, no holes under the bed or chest (user, 2026-11-19: bamboo grew in a jungle tent and the
    # chest stood over a pit). Furniture put in after this takes its cell.
    for z in range(z0 + 1, z0 + length + 1):
        for x in range(x0 + 1, x0 + width - 1):
            b.put(x, -1, z, s["wood"] + "_planks")
    for z in range(z0 + 1, z0 + length):
        for y in range(half + rise):
            lo = x0 + 1 + max(0, y - rise + 1)
            hi = x0 + width - 2 - max(0, y - rise + 1)
            for x in range(lo, hi + 1):
                if (x, y, z) not in b.b:
                    b.put(x, y, z, "air")
        b.put(x0 + half, 0, z, "{color}_carpet")
    # entrance flaps
    tz = z0 + length
    for x in (x0 + 1, x0 + width - 2):
        for y in range(rise + 1):
            b.put(x, y, tz, s["wood"] + "_trapdoor", facing="south", half="bottom", open="true", powered="false", waterlogged="false")


def awning(b, s, x0, z0, w, d, h=2):
    """Lean-to: posts at the corners, canvas slab roof."""
    for x in (x0, x0 + w - 1):
        for z in (z0, z0 + d - 1):
            for y in range(h):
                b.put(x, y, z, s["pole"])
    for x in range(x0, x0 + w):
        for z in range(z0, z0 + d):
            b.put(x, h, z, s["ridge"], type="bottom", waterlogged="false")


def camp_common(b, s, level):
    hx, hy, hz = HEART
    b.put(hx, hy, hz, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    w = s["wood"]
    b.put(hx - 2, 0, hz, f"{w}_stairs", facing="west", **ST)
    b.put(hx - 2, 0, hz + 1, f"{w}_stairs", facing="west", **ST)
    b.put(hx + 2, 0, hz - 1, f"{w}_slab", type="bottom", waterlogged="false")
    b.put(hx + 2, 0, hz, f"{w}_slab", type="bottom", waterlogged="false")
    b.put(hx + 1, 0, hz + 2, "oak_trapdoor", facing="north", half="top", open="false", powered="false", waterlogged="false")
    if s["snow"]:  # braziers flanking the fire
        for x in (hx - 3, hx + 3):
            b.put(x, 0, hz - 2, "cobblestone_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
            b.put(x, 1, hz - 2, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")


def banner_pole(b, s, x, z, h=2):
    for y in range(h):
        b.put(x, y, z, s["pole"])
    b.put(x, h, z, "{color}_banner", rotation="8")


def interior(b, x_bed, z_bed, x_store, z_store):
    b.put(x_bed, 0, z_bed, "{color}_bed", facing="north", part="head", occupied="false")
    b.put(x_bed, 0, z_bed + 1, "{color}_bed", facing="north", part="foot", occupied="false")
    b.put(x_store, 0, z_store, "barrel", facing="up", open="false")
    b.put(x_store, 0, z_store + 1, "chest", facing="west", type="single", waterlogged="false")


def ground(b, s, cells):
    for i, (x, z) in enumerate(sorted(cells)):
        b.put(x, -1, z, s["path"][0] if (x * 7 + z * 3) % 4 else s["path"][1])


def snow(b, s, spots):
    if s["snow"]:
        for x, z in spots:
            if (x, 0, z) not in b.b:
                b.put(x, 0, z, "snow", layers="1")


def tent(style, level):
    s = STYLES[style]
    b = B()
    w = s["wood"]
    norse = style == "frozen"
    hx, hy, hz = HEART
    path = {(hx, z) for z in range(7, 15)} | {(hx + dx, hz + dz) for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
    if level == 1:
        a_frame(b, s, 5, 2, 5, crossed=norse)
        b.put(7, 2, 3, "lantern", hanging="true", waterlogged="false")
        interior(b, 6, 3, 8, 3)
        banner_pole(b, s, 11, 8)
        b.put(2, 0, 7, "crafting_table")
        b.put(2, 0, 9, "oak_log", axis="y")
        for z in (10, 11):
            b.put(2, 0, z, f"{w}_log", axis="x")
        b.put(2, 1, 10, f"{w}_log", axis="x")
        b.put(11, 0, 4, "barrel", facing="up", open="false")
        b.put(11, 0, 3, "composter", level="0")
    elif level == 2:
        a_frame(b, s, 5, 1, 7, crossed=norse)
        b.put(7, 2, 3, "lantern", hanging="true", waterlogged="false")
        b.put(7, 2, 6, "lantern", hanging="true", waterlogged="false")
        interior(b, 6, 2, 8, 2)
        b.put(6, 0, 5, f"{w}_stairs", facing="east", **ST)
        b.put(8, 0, 5, "barrel", facing="up", open="false")
        # workshop awning on the east side
        awning(b, s, 11, 2, 3, 4)
        b.put(12, 0, 3, "crafting_table")
        b.put(12, 0, 4, "furnace", facing="west", lit="false")
        b.put(13, 0, 3, "barrel", facing="up", open="false")
        banner_pole(b, s, 12, 9)
        # woodpile and chopping block on the west side
        b.put(2, 0, 8, "oak_log", axis="y")
        for z in (9, 10, 11):
            b.put(2, 0, z, f"{w}_log", axis="x")
        b.put(2, 1, 10, f"{w}_log", axis="x")
        b.put(2, 0, 4, "hay_block", axis="y")
        b.put(2, 0, 5, "composter", level="0")
        path |= {(x, 7) for x in range(9, 13)}
    else:
        a_frame(b, s, 4, 1, 7, width=7, crossed=norse)
        for z in (3, 6):
            b.put(7, 3, z, "lantern", hanging="true", waterlogged="false")
        interior(b, 5, 2, 9, 2)
        b.put(5, 0, 5, f"{w}_stairs", facing="east", **ST)
        b.put(6, 0, 5, f"{w}_trapdoor", facing="north", half="top", open="false", powered="false", waterlogged="false")
        b.put(9, 0, 5, "barrel", facing="up", open="false")
        b.put(9, 0, 6, "lectern", facing="west", has_book="false", powered="false")
        # workshop awning east
        awning(b, s, 11, 2, 4, 4)
        b.put(12, 0, 3, "crafting_table")
        b.put(12, 0, 4, "furnace", facing="west", lit="false")
        b.put(13, 0, 3, "smoker", facing="west", lit="false")
        b.put(13, 0, 4, "grindstone", face="floor", facing="west")
        # supply lean-to west
        awning(b, s, 0, 2, 3, 4)
        for z in (3, 4):
            b.put(1, 0, z, "barrel", facing="up", open="false")
        b.put(1, 1, 3, "barrel", facing="up", open="false")
        b.put(0, 0, 8, "oak_log", axis="y")
        for z in (9, 10, 11):
            b.put(1, 0, z, f"{w}_log", axis="x")
        b.put(1, 1, 10, f"{w}_log", axis="x")
        banner_pole(b, s, 5, 9, 3)
        banner_pole(b, s, 9, 9, 3)
        b.put(12, 0, 10, "hay_block", axis="y")
        b.put(12, 0, 11, "composter", level="0")
        path |= {(x, 7) for x in range(10, 14)} | {(x, 8) for x in range(2, 5)}
    camp_common(b, s, level)
    ground(b, s, path)
    snow(b, s, [(x, z) for x in range(15) for z in range(15) if (x * 73856093 ^ z * 19349663) % 11 == 0])
    return b.b


# ---------------- Hamlet ----------------
HAMLET_SIZE = (23, 12, 15)
FARM_SIZE = (32, 12, 15)  # farm add-on reaches further east (pasture, smokehouse)


def porch(b, cx, z, wood, width=3, facing="north"):
    """Steps up to a door one block above the road (the house floor sits on a stone base)."""
    for x in range(cx - width // 2, cx + width // 2 + 1):
        b.put(x, 0, z, wood + "_stairs", facing=facing, **ST)


def zroof(b, xl, xr, zl, zr, base, steps, block, stair, cap, lift=None):
    """Gable roof with the ridge along z, eaves at xl and xr. steps[i]: how much the i-th column in from each eave
    rises. block/stair: callables (x, y, z) -> name; lift(z): extra height at that z (ends sweeping up).
    Returns top (x -> y of its stair) and low (x -> its lowest roof block), both without lift."""
    top, low = {}, {}
    h = base - 1
    half = (xr - xl) // 2
    for i in range(half):
        lo, h = h + 1, h + steps[i]
        for x, f in ((xl + i, "east"), (xr - i, "west")):
            low[x], top[x] = lo, h
            for z in range(zl, zr + 1):
                u = lift(z) if lift else 0
                for y in range(lo, h):
                    b.put(x, y + u, z, block(x, y + u, z))
                b.put(x, h + u, z, stair(x, h + u, z), facing=f, **ST)
    if (xr - xl) % 2 == 0:
        xc = xl + half
        low[xc] = top[xc] = h + 1
        for z in range(zl, zr + 1):
            u = lift(z) if lift else 0
            b.put(xc, h + 1 + u, z, block(xc, h + 1 + u, z))
            if cap:
                b.put(xc, h + 2 + u, z, cap, type="bottom", waterlogged="false")
    return top, low


def house_inside(b, x0, z0, F, W, zf=None):
    """Inside a 7 wide house, floor at y F, front wall at zf: bed with a night stand and a shelf over it, the hearth
    (a furnace under the chimney), storage along the east wall with shelves, a table with two chairs (or a low
    table with cushions), a rug, a tie beam with its lantern. The middle line x0+3 stays free (workers sleep at
    x0+3, z0+4)."""
    x1 = x0 + 6
    zf = z0 + 8 if zf is None else zf
    y = F + 1
    hx, hz = W.get("hearth", (x1 - 1, z0 + 1))
    b.put(x0 + 1, y, z0 + 1, "{color}_bed", facing="north", part="head", occupied="false")
    b.put(x0 + 1, y, z0 + 2, "{color}_bed", facing="north", part="foot", occupied="false")
    b.put(x0 + 2, y, z0 + 1, "barrel", facing="up", open="false")
    b.put(x0 + 2, y + 1, z0 + 1, "candle", candles="2", lit="true", waterlogged="false")
    b.put(x0 + 1, y + 2, z0 + 1, W["shelf"], facing="south")
    b.put(hx, y, hz, "furnace", facing="south", lit="false")
    things = [(W["firewood"], dict(axis="z")), ("chest", dict(facing="west", type="single", waterlogged="false")),
              ("barrel", dict(facing="up", open="false")), ("crafting_table", {}), (W["work"], W.get("work_props", {}))]
    cells = [z for z in range(z0 + 1, zf) if (x1 - 1, z) != (hx, hz)]
    for z, (name, props) in zip(cells, things):
        b.put(x1 - 1, y, z, name, **props)
        if name == "barrel":
            b.put(x1 - 1, y + 1, z, W["pot"])
            b.put(x1 - 1, y + 2, z, W["shelf"], facing="west")
        if name == "chest":
            b.put(x1 - 1, y + 2, z, W["shelf"], facing="west")
    if W.get("floor_seating"):      # a low table with cushions round it
        b.put(x0 + 1, y, zf - 2, W["low_table"], type="bottom", waterlogged="false")
        for (x, z) in ((x0 + 1, zf - 3), (x0 + 1, zf - 1), (x0 + 2, zf - 2)):
            b.put(x, y, z, W["mat"])
    else:
        b.put(x0 + 1, y, zf - 3, W["fence"])
        b.put(x0 + 1, y + 1, zf - 3, W["plate"], powered="false")
        b.put(x0 + 1, y, zf - 4, W["stairs"], facing="north", **ST)
        b.put(x0 + 1, y, zf - 2, W["stairs"], facing="south", **ST)
        b.put(x0 + 1, y, zf - 1, W["plant"])
        for x in (x0 + 2, x0 + 3, x0 + 4):
            for z in (zf - 3, zf - 2):
                b.put(x, y, z, W["mat"])
    by = W["beam_y"]
    if W.get("beam"):
        for x in range(x0 + 1, x1):
            b.put(x, by, z0 + 3, W["beam"], axis="x")
    b.put(x0 + 3, by - 1, z0 + 3, W["lantern"], hanging="true", waterlogged="false")


def window_box(b, x, y, z, flowers):
    """A slatted box with a flower under a window (y = the window's lowest pane), on the wall's south face."""
    b.put(x, y - 1, z + 1, "spruce_trapdoor", facing="south", half="top", open="false", powered="false", waterlogged="false")
    b.put(x, y, z + 1, pick(flowers, x, y, z))


def shutters(b, x, ys, z, wood):
    """Open shutters either side of a window on the wall's south face."""
    for sx in (x - 1, x + 1):
        for y in ys:
            b.put(sx, y, z + 1, f"{wood}_trapdoor", facing="south", half="bottom", open="true", powered="false", waterlogged="false")


def house_yard(b, style, x0, z0, F=0):
    """What stands around a lived-in house: a rain butt at the back corner, a bench by the side wall, and a small bed
    of whatever grows there (flowers, berries, a cactus in a pot, ferns)."""
    x1, z1 = x0 + 6, z0 + 8
    wood = {"temperate": "spruce", "frozen": "spruce", "arid": "acacia", "highland": "spruce", "wild": "jungle"}[style]
    if style not in ("wild", "frozen"):        # (the log house keeps its firewood there)
        b.put(x1 + 1, 0, z0 + 1, "barrel", facing="up", open="false")             # the rain butt under the eave
    if style != "wild":
        b.put(x0 - 1, 0, z1 - 2, f"{wood}_stairs", facing="east", **ST)            # a bench against the side wall
    plants = {"temperate": ("rose_bush", "peony", "lilac"), "frozen": ("sweet_berry_bush",), "highland": ("fern",),
              "arid": None, "wild": ("fern", "large_fern")}[style]
    if style == "arid":
        b.put(x1 + 1, 0, z1 - 2, "decorated_pot", facing="south", cracked="false", waterlogged="false")
        b.put(x1 + 1, 0, z1 - 3, "potted_cactus")
    elif plants and style != "wild":
        for z in (z1 - 3, z1 - 2):
            b.put(x1 + 1, -1, z, "grass_block", snowy="false")
            p = plants[(z + x0) % len(plants)]
            if p in ("rose_bush", "peony", "lilac", "large_fern"):
                b.put(x1 + 1, 0, z, p, half="lower")
                b.put(x1 + 1, 1, z, p, half="upper")
            elif p == "sweet_berry_bush":
                b.put(x1 + 1, 0, z, p, age="3")
            else:
                b.put(x1 + 1, 0, z, p)
    else:                                       # under the stilt house: firewood and a water jar
        b.put(x0 + 1, 0, z0 + 2, "bamboo_block", axis="x")
        b.put(x0 + 1, 0, z0 + 3, "bamboo_block", axis="x")
        b.put(x1 - 1, 0, z0 + 2, "decorated_pot", facing="south", cracked="false", waterlogged="false")


def house_temperate(b, x0=4, z0=0):
    """German half-timbered house (Fachwerk), gable to the street: stone plinth, a dark oak frame with white or ochre
    infill, the 'Mann' braces at the corners, a framed upper gable, painted shutters and window boxes, a steep tiled
    roof, brick chimney. Shutter colour, infill and roof vary from house to house."""
    v = (x0 // 12) % 4
    x1, z1 = x0 + 6, z0 + 8
    cx = x0 + 3
    infill = ("calcite", "smooth_sandstone", "calcite", "white_terracotta")[v]
    shut = ("spruce", "warped", "dark_oak", "mangrove")[v]
    tiles = (("bricks", "brick_stairs", "brick_slab"), ("deepslate_tiles", "deepslate_tile_stairs", "deepslate_tile_slab"))[v % 2]
    LOG, BST = "stripped_dark_oak_log", "dark_oak_stairs"
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            b.put(x, 0, z, pick(("cobblestone", "mossy_cobblestone", "stone", "andesite"), x, 0, z) if edge else "spruce_planks")

    def wall(cells, posts, along, windows):
        lo_dir, hi_dir = ("west", "east") if along == "x" else ("north", "south")
        pane = PANE_X if along == "x" else PANE_Z
        us = [u for u, _, _ in cells]
        for u, x, z in cells:
            for y in range(1, 5):
                if u in posts:
                    b.put(x, y, z, LOG, axis="y")
                elif y == 4:
                    b.put(x, y, z, LOG, axis=along)
                elif u in windows and y in (2, 3):
                    b.put(x, y, z, "glass_pane", **pane)
                else:
                    b.put(x, y, z, infill)
        at = {u: (x, z) for u, x, z in cells}
        for u, toward in ((us[1], lo_dir), (us[-2], hi_dir)):   # the 'Mann' braces beside the corner posts
            if u not in posts and u not in windows:
                b.put(at[u][0], 3, at[u][1], BST, facing=toward, half="top", shape="straight", waterlogged="false")
                b.put(at[u][0], 1, at[u][1], BST, facing=toward, **ST)

    wall([(x, x, z1) for x in range(x0, x1 + 1)], {x0, x1}, "x", {x0 + 1, x1 - 1})
    wall([(x, x, z0) for x in range(x0, x1 + 1)], {x0, x0 + 3, x1}, "x", {x0 + 2, x0 + 4})
    for xx in (x0, x1):
        wall([(z, xx, z) for z in range(z0, z1 + 1)], {z0, z0 + 4, z1}, "z", {z0 + 2, z0 + 6})
    # door with a lintel, steps; window boxes and shutters on the street side
    porch(b, cx, z1 + 1, "spruce")
    b.put(cx, 1, z1, "spruce_door", facing="south", half="lower", hinge="left", open="false", powered="false")
    b.put(cx, 2, z1, "spruce_door", facing="south", half="upper", hinge="left", open="false", powered="false")
    b.put(cx, 3, z1, LOG, axis="x")
    for x in (x0 + 1, x1 - 1):
        window_box(b, x, 2, z1, ("potted_red_tulip", "potted_poppy", "potted_cornflower", "potted_azure_bluet"))
        b.put(x, 0, z1 + 1, "flowering_azalea_leaves", distance="7", persistent="true", waterlogged="false")
        sx = x - 1 if x < cx else x + 1     # one shutter, on the corner side: the door keeps its frame
        for y in (2, 3):
            b.put(sx, y, z1 + 1, f"{shut}_trapdoor", facing="south", half="bottom", open="true", powered="false", waterlogged="false")
    # steep tiled roof, overhanging the sides and the back; flush with the street gable so its framing shows
    top, low = zroof(b, x0 - 1, x1 + 1, z0 - 1, z1, 4, (1, 1, 2, 2), lambda x, y, z: tiles[0],
                     lambda x, y, z: tiles[1], tiles[2])
    # framed gables: a sill beam, the king post, plaster; two windows and an attic light at the front
    for zz in (z0, z1):
        for x in range(x0 + 1, x1):
            for y in range(5, low[x]):
                if y == 5:
                    b.put(x, y, zz, LOG, axis="x")
                elif zz == z1 and (x, y) in ((x0 + 2, 6), (x1 - 2, 6), (cx, 8)):
                    b.put(x, y, zz, "glass_pane", **PANE_X)
                elif x == cx:
                    b.put(x, y, zz, LOG, axis="y")
                else:
                    b.put(x, y, zz, infill)
    if v == 0:
        b.put(cx, low[cx] + 2, z1, "lightning_rod", facing="up", powered="false", waterlogged="false")
    # brick chimney over the hearth
    for y in range(2, 12):
        b.put(x1 - 1, y, z0 + 1, "bricks")
    b.put(x1 - 1, 12, z0 + 1, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    house_inside(b, x0, z0, 0, dict(shelf="spruce_shelf", firewood="spruce_log", work="barrel", work_props=dict(facing="up", open="false"),
                                    pot="potted_fern", fence="spruce_fence", plate="spruce_pressure_plate", stairs="spruce_stairs",
                                    plant="potted_azalea_bush", mat="brown_carpet", beam="dark_oak_log", beam_y=4, lantern="lantern"))
    house_yard(b, "temperate", x0, z0)


def house_norse(b, x0=4, z0=0):
    """Norwegian log house (laft): stacked spruce logs crossing at the corners, a boulder footing, a turf roof of moss
    on boards with a log at the eaves, dark bargeboards crossing over the ridge in a V, small shuttered windows, a
    carved door portal, firewood stacked under the eaves."""
    x1, z1 = x0 + 6, z0 + 8
    cx = x0 + 3
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            b.put(x, 0, z, pick(("cobblestone", "mossy_cobblestone", "andesite", "cobblestone"), x, 0, z) if edge else "spruce_planks")
            if edge:
                for y in (1, 2, 3):
                    ax = "x" if z in (z0, z1) else "z"
                    if x in (x0, x1) and z in (z0, z1):
                        ax = "x" if y % 2 else "z"
                    b.put(x, y, z, "spruce_log" if y % 2 else "stripped_spruce_log", axis=ax)
    for y in (1, 2, 3):                 # the log ends crossing at the corners
        for x, z in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):
            if y % 2:
                if z == z0:     # at the front they would reach into the neighbour's plot in the main square
                    b.put(x + (-1 if x == x0 else 1), y, z, "spruce_log", axis="x")
            else:
                b.put(x, y, z + (-1 if z == z0 else 1), "stripped_spruce_log", axis="z")
    for x in (x0 + 1, x1 - 1):
        b.put(x, 2, z1, "glass_pane", **PANE_X)
        b.put(x, 1, z1 + 1, "dark_oak_trapdoor", facing="south", half="top", open="false", powered="false", waterlogged="false")
    for x in (x0, x1):
        b.put(x, 2, z0 + 5, "glass_pane", **PANE_Z)
    # carved portal: dark posts and lintel round the door
    porch(b, cx, z1 + 1, "spruce")
    b.put(cx, 1, z1, "spruce_door", facing="south", half="lower", hinge="left", open="false", powered="false")
    b.put(cx, 2, z1, "spruce_door", facing="south", half="upper", hinge="left", open="false", powered="false")
    for x in (cx - 1, cx + 1):
        for y in (1, 2):
            b.put(x, y, z1, "stripped_dark_oak_log", axis="y")
    for x in (cx - 1, cx, cx + 1):
        b.put(x, 3, z1, "dark_oak_log", axis="x")
    # turf roof: boards, moss and a moss carpet on each step; an eave log holds the turf
    for i in range(4):
        for x in (x0 - 1 + i, x1 + 1 - i):
            for z in range(z0 - 1, z1 + 2):
                if i == 0:
                    b.put(x, 3, z, "stripped_spruce_log", axis="z")
                else:
                    b.put(x, 3 + i, z, "spruce_planks")
                b.put(x, 4 + i, z, "moss_block")
                b.put(x, 5 + i, z, "moss_carpet")
    for z in range(z0 - 1, z1 + 2):
        b.put(cx, 7, z, "spruce_planks")
        b.put(cx, 8, z, "moss_block")
        b.put(cx, 9, z, "moss_carpet")
    for zz in (z0, z1):                 # upright-board gables
        for x in range(x0 + 1, x1):
            for y in range(4, 4 + min(x - x0, x1 - x)):
                b.put(x, y, zz, "stripped_spruce_log", axis="y")
    b.put(cx, 5, z1, "glass_pane", **PANE_X)
    for zz in (z0 - 1, z1 + 1):         # bargeboards up both verges, crossing over the ridge
        for i in range(4):
            b.put(x0 - 1 + i, 5 + i, zz, "dark_oak_stairs", facing="east", **ST)
            b.put(x1 + 1 - i, 5 + i, zz, "dark_oak_stairs", facing="west", **ST)
        b.put(cx, 9, zz, "dark_oak_planks")
        b.put(cx - 1, 10, zz, "dark_oak_stairs", facing="west", **ST)
        b.put(cx + 1, 10, zz, "dark_oak_stairs", facing="east", **ST)
    # stone chimney, firewood under the east eave
    for y in range(2, 11):
        b.put(x1 - 1, y, z0 + 1, pick(("cobblestone", "mossy_cobblestone", "andesite"), x1 - 1, y, z0 + 1))
    b.put(x1 - 1, 11, z0 + 1, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    for z in (z0 + 1, z0 + 2, z0 + 3):
        for y in (0, 1):
            b.put(x1 + 1, y, z, "birch_log", axis="x")
    house_inside(b, x0, z0, 0, dict(shelf="spruce_shelf", firewood="birch_log", work="loom", work_props=dict(facing="west"),
                                    pot="potted_spruce_sapling", fence="spruce_fence", plate="spruce_pressure_plate",
                                    stairs="spruce_stairs", plant="potted_fern", mat="white_carpet", beam="stripped_dark_oak_log",
                                    beam_y=4, lantern="lantern"))
    house_yard(b, "frozen", x0, z0)


def house_arid(b, x0=4, z0=0):
    """Moroccan house (dar): thick limewashed sandstone walls with a zellige tile dado, a horseshoe-arch door framed
    in tiles, carved acacia lattice windows, a cedar-beamed ceiling, a flat roof terrace behind a parapet with
    merlons, a striped awning over cushions, reached by a ladder."""
    x1, z1 = x0 + 6, z0 + 8
    cx = x0 + 3
    ZEL = ("cyan_glazed_terracotta", "light_blue_glazed_terracotta", "white_glazed_terracotta", "blue_glazed_terracotta")
    PLASTER = ("smooth_sandstone", "smooth_sandstone", "smooth_sandstone", "sandstone")
    FAC = ("north", "east", "south", "west")

    def tile(x, y, z):
        b.put(x, y, z, pick(ZEL, x, y, z), facing=pick(FAC, z, x, y))

    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            b.put(x, 0, z, "cut_sandstone" if edge else "orange_terracotta" if (x + z) % 2 else "white_terracotta")
            if edge:
                for y in range(1, 5):
                    if y == 1:
                        tile(x, y, z)
                    else:
                        b.put(x, y, z, pick(PLASTER, x, y, z))
                b.put(x, 5, z, "smooth_sandstone")
                b.put(x, 6, z, "smooth_sandstone")
                if (x + z) % 2 == 0:
                    b.put(x, 7, z, "sandstone_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
            else:
                b.put(x, 5, z, "smooth_sandstone")
    for x in range(x0, x1 + 1):         # a tile frieze under the parapet on the street side
        if x != cx:
            tile(x, 4, z1)
    for z in (z0 + 2, z0 + 6):          # lattice windows
        for x in (x0, x1):
            for y in (2, 3):
                b.put(x, y, z, "acacia_trapdoor", facing="west" if x == x0 else "east", half="bottom", open="true", powered="false", waterlogged="false")
    for x in (x0 + 1, x1 - 1):
        b.put(x, 2, z1, "acacia_trapdoor", facing="south", half="bottom", open="true", powered="false", waterlogged="false")
        b.put(x, 3, z1, "smooth_sandstone_stairs", facing="south", half="top", shape="straight", waterlogged="false")
    # horseshoe-arch door in a tile frame
    porch(b, cx, z1 + 1, "acacia")
    b.put(cx, 1, z1, "acacia_door", facing="south", half="lower", hinge="left", open="false", powered="false")
    b.put(cx, 2, z1, "acacia_door", facing="south", half="upper", hinge="left", open="false", powered="false")
    for x in (cx - 1, cx + 1):
        tile(x, 1, z1)
        tile(x, 2, z1)
    b.put(cx - 1, 3, z1, "smooth_sandstone_stairs", facing="east", half="top", shape="straight", waterlogged="false")
    b.put(cx + 1, 3, z1, "smooth_sandstone_stairs", facing="west", half="top", shape="straight", waterlogged="false")
    b.put(cx, 3, z1, "chiseled_sandstone")
    b.put(cx, 4, z1, "chiseled_sandstone")
    for x in (x0 + 1, x1 - 1):
        b.put(x, 0, z1 + 1, "decorated_pot", facing="south", cracked="false", waterlogged="false")
    # cedar beams under the flat roof
    for z in (z0 + 2, z0 + 6):
        for x in range(x0 + 1, x1):
            b.put(x, 4, z, "stripped_acacia_log", axis="x")
    # roof terrace: ladder up, an awning on posts over cushions and a pot
    for y in range(1, 6):
        b.put(x0 + 1, y, z0 + 3, "ladder", facing="east", waterlogged="false")
    for (px, pz) in ((x0 + 3, z0 + 4), (x1 - 1, z0 + 4), (x0 + 3, z1 - 1), (x1 - 1, z1 - 1)):
        for y in (6, 7):
            b.put(px, y, pz, "acacia_fence")
    for x in range(x0 + 3, x1):
        for z in range(z0 + 4, z1):
            b.put(x, 8, z, "white_wool" if x % 2 else "{color}_wool")
    for x, z in ((x0 + 4, z0 + 5), (x0 + 4, z0 + 6), (x0 + 5, z0 + 5)):
        b.put(x, 6, z, "red_carpet" if (x + z) % 2 else "orange_carpet")
    b.put(x0 + 5, 6, z0 + 6, "potted_flowering_azalea_bush")
    b.put(x0 + 4, 7, z0 + 5, "copper_lantern", hanging="true", waterlogged="false")
    # the hearth's vent through the roof
    for y in range(2, 7):
        b.put(x1 - 1, y, z0 + 1, pick(PLASTER, x1 - 1, y, z0 + 1))
    b.put(x1 - 1, 7, z0 + 1, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    house_inside(b, x0, z0, 0, dict(shelf="acacia_shelf", firewood="acacia_log", work="decorated_pot",
                                    work_props=dict(facing="west", cracked="false", waterlogged="false"), pot="potted_cactus",
                                    fence="acacia_fence", plate="acacia_pressure_plate", stairs="acacia_stairs",
                                    plant="potted_flowering_azalea_bush", mat="red_carpet", beam_y=5, lantern="copper_lantern"))
    house_yard(b, "arid", x0, z0)


def house_highland(b, x0=4, z0=0):
    """Scottish burgh house (as in Culross or Dunkeld): white harled walls with grey stone quoins and window margins,
    a door with a keystone, crow-stepped gables to the street with a chimney stack on the back one, a steep slate
    roof, peat stacked under the eave."""
    x1, z1 = x0 + 6, z0 + 8
    cx = x0 + 3
    HARL = ("calcite", "diorite", "calcite", "calcite")
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            b.put(x, 0, z, pick(("cobblestone", "mossy_cobblestone", "andesite"), x, 0, z) if edge else "spruce_planks")
            if edge:
                for y in range(1, 5):
                    b.put(x, y, z, pick(HARL, x, y, z))
    for x, z in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):     # quoins, long and short
        for y in range(1, 5):
            b.put(x, y, z, "stone_bricks" if y % 2 else "polished_andesite")
            if y % 2:
                b.put(x + (1 if x == x0 else -1), y, z, "stone_bricks")
            else:
                b.put(x, y, z + (1 if z == z0 else -1), "polished_andesite")
    for x in (x0 + 1, x1 - 1):          # windows in stone margins
        for y in (2, 3):
            b.put(x, y, z1, "glass_pane", **PANE_X)
        b.put(x, 1, z1, "polished_andesite")
        b.put(x, 4, z1, "polished_andesite")
    for x in (x0, x1):
        for y in (2, 3):
            b.put(x, y, z0 + 5, "glass_pane", **PANE_Z)
        b.put(x, 1, z0 + 5, "polished_andesite")
        b.put(x, 4, z0 + 5, "polished_andesite")
    porch(b, cx, z1 + 1, "spruce")
    b.put(cx, 1, z1, "spruce_door", facing="south", half="lower", hinge="left", open="false", powered="false")
    b.put(cx, 2, z1, "spruce_door", facing="south", half="upper", hinge="left", open="false", powered="false")
    for x in (cx - 1, cx + 1):
        for y in (1, 2, 3):
            b.put(x, y, z1, "polished_andesite")
    b.put(cx, 3, z1, "chiseled_stone_bricks")
    # slate roof between the gables, overhanging the sides only
    SL = lambda x, y, z: "deepslate_tiles"
    top, low = zroof(b, x0 - 1, x1 + 1, z0, z1, 4, (1, 1, 2, 2), SL, lambda x, y, z: "deepslate_tile_stairs", "deepslate_tile_slab")
    # crow-stepped gables, each step capped; the back one carries the chimney stack
    for zz in (z0, z1):
        for x in range(x0, x1 + 1):
            step = top[x] + 1 if x != cx else top[cx] + 1
            for y in range(5, step + 1):
                b.put(x, y, zz, pick(HARL, x, y, zz))
            b.put(x, step + 1, zz, "stone_brick_slab", type="bottom", waterlogged="false")
    b.put(cx, 6, z1, "glass_pane", **PANE_X)
    b.put(cx, 7, z1, "glass_pane", **PANE_X)
    b.put(cx, top[cx] + 2, z1, "stone_brick_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
    for y in range(2, top[cx] + 1):     # the chimney breast in the back wall, a stack over the gable with pots
        b.put(cx, y, z0, "stone_bricks")
    for x in (cx - 1, cx, cx + 1):
        for y in range(top[cx] + 1, top[cx] + 4):
            b.put(x, y, z0, pick(("stone_bricks", "cobblestone", "andesite", "stone_bricks"), x, y, z0))
    b.put(cx, top[cx] + 4, z0, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    for x in (cx - 1, cx + 1):
        b.put(x, top[cx] + 4, z0, "decorated_pot", facing="south", cracked="false", waterlogged="false")
    for z in (z0 + 1, z0 + 2, z0 + 3):  # a peat stack under the west eave
        b.put(x0 - 1, 0, z, "packed_mud")
    house_inside(b, x0, z0, 0, dict(hearth=(cx, z0 + 1), shelf="spruce_shelf", firewood="spruce_log", work="barrel",
                                    work_props=dict(facing="up", open="false"), pot="potted_fern", fence="spruce_fence",
                                    plate="spruce_pressure_plate", stairs="spruce_stairs", plant="potted_azalea_bush",
                                    mat="green_carpet", beam="dark_oak_log", beam_y=4, lantern="lantern"))
    house_yard(b, "highland", x0, z0)


def house_wild(b, x0=4, z0=0):
    """Southeast Asian stilt house after the Toraja tongkonan: jungle log stilts, woven bamboo walls with a red carved
    band, a veranda with a railing, a steep dark saddle roof that sweeps up at both ends into horns, a mud-brick
    chimney; inside, a low table with cushions."""
    x1, z1 = x0 + 6, z0 + 8
    cx = x0 + 3
    F = 2               # floor height
    zb = z1 - 2         # front wall; the veranda is in front of it
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if x in (x0, x1, cx) and z in (z0, z0 + 4, z1):
                for y in range(0, F):
                    b.put(x, y, z, "jungle_log", axis="y")
            b.put(x, F, z, "jungle_planks" if x0 < x < x1 and z0 < z < zb else "stripped_jungle_log", **({} if x0 < x < x1 and z0 < z < zb else {"axis": "z" if x in (x0, x1) else "x"}))
            edge = x in (x0, x1) or z in (z0, zb)
            if edge and z <= zb:
                post = (x in (x0, x1) and z in (z0, zb)) or (z == zb and x in (cx - 1, cx + 1)) or (x in (x0, x1) and z == z0 + 3)
                for y in range(F + 1, F + 5):
                    if post:
                        b.put(x, y, z, "stripped_jungle_log", axis="y")
                    elif y == F + 4:
                        b.put(x, y, z, "mangrove_planks")
                    else:
                        b.put(x, y, z, "bamboo_mosaic" if (x + y + z) % 3 else "bamboo_planks")
    # veranda railing, posts carrying the roof
    for x in range(x0, x1 + 1):
        if x != cx:
            b.put(x, F + 1, z1, "bamboo_fence")
    for x in (x0, x1):
        b.put(x, F + 1, z1 - 1, "bamboo_fence")
        for y in range(F + 1, F + 5):
            b.put(x, y, z1, "stripped_jungle_log", axis="y")
    b.put(cx, F + 1, zb, "jungle_door", facing="south", half="lower", hinge="left", open="false", powered="false")
    b.put(cx, F + 2, zb, "jungle_door", facing="south", half="upper", hinge="left", open="false", powered="false")
    for x in (x0 + 1, x1 - 1):
        b.put(x, F + 2, zb, "bamboo_trapdoor", facing="south", half="top", open="true", powered="false", waterlogged="false")
    for x in (x0, x1):
        b.put(x, F + 2, z0 + 1, "bamboo_trapdoor", facing="west" if x == x0 else "east", half="top", open="true", powered="false", waterlogged="false")
    for i in range(F + 1):              # steps up to the veranda
        b.put(cx, i, z1 + F + 1 - i, "jungle_stairs", facing="north", **ST)
        for y in range(i):
            b.put(cx, y, z1 + F + 1 - i, "jungle_planks")
    for x in (x0 + 1, x1 - 1):
        b.put(x, F + 1, z1 - 1, "potted_fern" if x < cx else "potted_bamboo")
    # saddle roof sweeping up at the ends, horns at both ridge ends
    lift = lambda z: 1 if z in (z0 - 1, z1 + 1) else 0
    top, low = zroof(b, x0 - 2, x1 + 2, z0 - 1, z1 + 1, F + 3, (1, 1, 1, 2, 2), lambda x, y, z: "dark_oak_planks",
                     lambda x, y, z: "dark_oak_stairs", "dark_oak_slab", lift)
    r = top[cx]
    for zz, d, f in ((z0 - 2, -1, "north"), (z1 + 2, 1, "south")):
        b.put(cx, r + 2, zz, "dark_oak_stairs", facing=f, **ST)
        b.put(cx, r + 3, zz + d, "dark_oak_slab", type="bottom", waterlogged="false")
    for zz in (z0, zb):                 # carved gables
        for x in range(x0 + 1, x1):
            for y in range(F + 5, low[x]):
                b.put(x, y, zz, "mangrove_planks" if (y - x) % 3 == 0 else "dark_oak_planks" if x != cx else "stripped_jungle_log",
                      **({"axis": "y"} if x == cx and (y - x) % 3 else {}))
    for y in range(F + 2, r + 2):       # mud-brick chimney
        b.put(x1 - 1, y, z0 + 1, "mud_bricks")
    b.put(x1 - 1, r + 2, z0 + 1, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    house_inside(b, x0, z0, F, dict(shelf="jungle_shelf", firewood="bamboo_block", work="barrel", work_props=dict(facing="up", open="false"),
                                    pot="potted_bamboo", floor_seating=True, low_table="bamboo_slab", mat="lime_carpet",
                                    beam="stripped_jungle_log", beam_y=F + 4, lantern="lantern"), zf=zb)
    house_yard(b, "wild", x0, z0)


FARM = (22, 1, 9, 9)  # x0, z0, width, depth of the field


def farm_plot_markers(b, s):
    x0, z0, w, d = FARM
    for x in (x0 - 1, x0 + w):
        for z in (z0 - 1, z0 + d):
            b.put(x, 0, z, s["pole"])


FLIP = {"north": "south", "south": "north"}


def mirror_into(b, blocks, za, zb):
    """Copies blocks into b mirrored along z between za and zb (front becomes back)."""
    for (x, y, z), (name, props) in blocks.items():
        p = dict(props)
        if "facing" in p:
            p["facing"] = FLIP.get(p["facing"], p["facing"])
        if "north" in p and "south" in p:
            p["north"], p["south"] = props["south"], props["north"]
        if "hinge" in p:
            p["hinge"] = "right" if p["hinge"] == "left" else "left"
        b.b[(x, y, za + zb - z)] = (name, p)


HOUSES = {"temperate": None, "frozen": None, "arid": house_arid, "highland": house_highland, "wild": house_wild}


def house_fn(style):
    return {"frozen": house_norse, "arid": house_arid, "highland": house_highland, "wild": house_wild}.get(style, house_temperate)


def house(b, style, x0, z0, facing_north=False):
    t = B()
    house_fn(style)(t, x0, z0)
    if facing_north:
        mirror_into(b, t.b, z0, z0 + 8)
    else:
        b.b.update(t.b)


TAX_STORE = (12, 0, 9)
SMITH_STORE = (-15, 0, 2)
WOOD_STORE = (-28, 0, 22)


def street_lamp(b, s, x, z):
    b.put(x, 0, z, s["pole"])
    b.put(x, 1, z, s["pole"])
    b.put(x, 2, z, "lantern", hanging="false", waterlogged="false")


def hamlet(style, level):
    s = STYLES[style]
    b = B()
    w = s["wood"]
    hx, hy, hz = HEART
    if level >= 8:
        motte(b, style)
        donjon(b, style)
    elif level >= 7:
        motte(b, style)
    elif level >= 6:
        castle_keep(b, style)
    elif level >= 5:
        town_hall(b, style, 1, -4)
    else:
        house_fn(style)(b, 4, -3)
    # the forecourt: trodden ground from the door's steps to where the high street begins
    if level <= 5 and style != "wild":
        ground(b, s, {(x, 7) for x in ((6, 7, 8) if level < 5 else (5, 6, 7, 8, 9))})
    elif level == 6:
        for x in range(5, 10):
            for z in (6, 7):
                b.put(x, -1, z, "cobblestone" if (x * 7 + z * 3) % 4 else "gravel")
    b.put(hx, hy, hz, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    b.put(hx - 2, 0, hz, f"{w}_stairs", facing="west", **ST)
    b.put(hx - 2, 0, hz + 1, f"{w}_stairs", facing="west", **ST)
    b.put(hx + 2, 0, hz, f"{w}_stairs", facing="east", **ST)
    b.put(hx + 2, 0, hz + 1, f"{w}_stairs", facing="east", **ST)
    banner_pole(b, s, 0, 10, 3)
    for x in (6, 8):                                             # benches looking at the fire
        b.put(x, 0, 13, f"{w}_stairs", facing="south", **ST)
    # well
    for x in (1, 3):
        for z in (12, 14):
            b.put(x, 0, z, "cobblestone_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
            b.put(x, 1, z, s["pole"])
    for x in (1, 2, 3):
        for z in (12, 13, 14):
            if (x, z) != (2, 13):
                b.put(x, -1, z, "cobblestone")
            b.put(x, 2, z, s["ridge"], type="bottom", waterlogged="false")
    b.put(2, -1, 13, "water", level="0")
    b.put(2, -2, 13, "cobblestone")
    if level >= 2:
        # second house across the street, door facing the square; tax barrel by the fire
        house(b, style, -9, 31, facing_north=True)
        b.put(*TAX_STORE, "barrel", facing="up", open="false")
    if level >= 3:
        house(b, style, 17, 31, facing_north=True)
        # market stall on the east side of the square
        for x, z in ((11, 12), (13, 12), (11, 14), (13, 14)):
            b.put(x, 0, z, s["pole"])
            b.put(x, 1, z, s["pole"])
        for x in range(11, 14):
            for z in range(12, 15):
                b.put(x, 2, z, "{color}_wool" if z == 14 else "white_wool")
        b.put(12, 0, 12, "barrel", facing="up", open="false")
        b.put(12, 0, 13, "barrel", facing="up", open="true")
    if level >= 4:
        # Village: fourth house, bell on the square, flower beds
        house(b, style, -21, 31, facing_north=True)
        b.put(hx + 1, 0, hz - 2, "bell", attachment="floor", facing="south", powered="false")
        for x, z in ((9, 15), (5, 15)):
            b.put(x, -1, z, "grass_block", snowy="false")  # the bed's own soil: a road or regrade next to it can't take it away
            b.put(x, 0, z, "sweet_berry_bush" if style == "frozen" else "rose_bush", **({"age": "3"} if style == "frozen" else {"half": "lower"}))
            if style != "frozen":
                b.put(x, 1, z, "rose_bush", half="upper")
    return b.b


def pasture(b, s, style="temperate"):
    """Farm level 2: fenced pasture east of the field with hay, a water trough and a lean-to shelter."""
    w = s["wood"]
    x0, x1, z0, z1 = 35, 43, 0, 9
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            if edge:
                if (x, z) == (39, z1):
                    b.put(x, 0, z, w + "_fence_gate", facing="south", in_wall="false", open="false", powered="false")
                else:
                    b.put(x, 0, z, w + "_fence")
            elif (x * 7 + z * 3) % 6 == 0:
                b.put(x, -1, z, "coarse_dirt")
    # hay and troughs at least 2 blocks from the fence, so nothing can jump out
    b.put(x0 + 5, 0, z0 + 4, "hay_block", axis="x")
    b.put(x0 + 6, 0, z0 + 4, "hay_block", axis="x")
    b.put(x0 + 3, 0, z1 - 3, "water_cauldron", level="3")
    b.put(x0 + 4, 0, z1 - 3, "water_cauldron", level="3")
    # lean-to shelter in the north-west corner
    for x in (x0 + 1, x0 + 3):
        b.put(x, 0, z0 + 1, s["pole"])
        b.put(x, 1, z0 + 1, s["pole"])
    small_roof(b, style, x0, x0 + 4, z0 + 2, z0, 2)
    b.put(x0 + 2, 0, z0 + 1, "hay_block", axis="x")             # winter hay under the shelter


def smokehouse(b, s, style="temperate"):
    """Farm level 3: small smokehouse between the farm road and the street, where meat is cured over a smoker."""
    w = s["wood"]
    x0, x1, z0, z1 = 36, 40, 13, 16
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            b.put(x, 0, z, "cobblestone" if edge else "packed_mud")
            if edge:
                corner = x in (x0, x1) and z in (z0, z1)
                for y in (1, 2):
                    b.put(x, y, z, s["pole"] if corner else (w + "_planks" if s["wood"] == "spruce" else "mud_bricks"))
    door = (x0 + 2, z1)
    porch(b, door[0], z1 + 1, w, width=1)
    b.put(door[0], 1, door[1], w + "_door", facing="south", half="lower", hinge="left", open="false", powered="false")
    b.put(door[0], 2, door[1], w + "_door", facing="south", half="upper", hinge="left", open="false", powered="false")
    ridge = small_roof(b, style, x0 - 1, x1 + 1, z1 + 1, z0 - 1, 3)
    for y in range(3, ridge + 2):                                # the smoke goes up a stone chimney
        b.put(x0 + 2, y, z0 + 1, "cobblestone")
    b.put(x0 + 2, ridge + 2, z0 + 1, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    b.put(x0 + 2, 1, z0 + 1, "smoker", facing="south", lit="true")
    b.put(x0 + 1, 1, z0 + 1, "barrel", facing="up", open="false")
    b.put(x0 + 3, 1, z0 + 1, "barrel", facing="up", open="false")


def farm(style, level):
    s = STYLES[style]
    b = B()
    x0, z0, w, d = FARM
    zc = z0 + d // 2
    for x in range(x0, x0 + w):
        for z in range(z0, z0 + d):
            if z == zc:
                b.put(x, -1, z, "water", level="0")
                b.put(x, -2, z, "dirt")
                continue
            b.put(x, -1, z, "farmland", moisture="7")
            crop = ("wheat", "carrots", "potatoes")[(z - z0) % 3 if z < zc else (z - zc) % 3]
            b.put(x, 0, z, crop, age="3")
    # fence with a gate on the road side (south)
    for x in range(x0 - 1, x0 + w + 1):
        for z in (z0 - 1, z0 + d):
            b.put(x, 0, z, s["wood"] + "_fence")
    for z in range(z0, z0 + d):
        for x in (x0 - 1, x0 + w):
            b.put(x, 0, z, s["wood"] + "_fence")
    b.put(x0 + w // 2, 0, z0 + d, s["wood"] + "_fence_gate", facing="south", in_wall="false", open="false", powered="false")
    # scarecrow
    sx, sz = x0 + 2, z0 + 1
    b.put(sx, -1, sz, "coarse_dirt")
    b.put(sx, 0, sz, s["wood"] + "_fence")
    b.put(sx, 1, sz, "hay_block", axis="y")
    b.put(sx, 2, sz, "carved_pumpkin", facing="south")
    # storehouse barrel: the farmer puts the harvest in here
    b.put(x0 - 2, 0, zc - 1, "barrel", facing="up", open="false")
    b.put(x0 - 2, 0, zc - 2, "composter", level="0")
    b.put(x0 - 2, 0, zc + 1, "hay_block", axis="z")              # the harvest stacked by the store
    b.put(x0 - 2, 1, zc + 1, "hay_block", axis="x")
    b.put(x0 - 2, 0, zc + 2, "water_cauldron", level="3")
    if level >= 2:
        pasture(b, s, style)
    if level >= 3:
        smokehouse(b, s, style)
    return b.b


def smithy(style, level):
    """Blacksmith add-on, west of the square: open-fronted forge under a lean-to roof, stone back wall, chimney."""
    s = STYLES[style]
    b = B()
    w = s["wood"]
    x0, x1, z0, z1 = -16, -8, 1, 8
    log = MAT[style]["frame"]
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            b.put(x, -1, z, "stone_bricks" if (x + z) % 3 else "cobblestone")
    # back wall and side walls (open front)
    for x in range(x0, x1 + 1):
        for y in range(0, 4):
            b.put(x, y, z0, "cobblestone" if (x * 5 + y) % 4 else "stone_bricks")
    for z in range(z0 + 1, z1 + 1):
        for x in (x0, x1):
            for y in range(0, 3 if level >= 2 else 1):
                b.put(x, y, z, "cobblestone" if (z + y) % 3 else "mossy_cobblestone")
    for x in (x0, x0 + 4, x1):
        for y in range(0, 3):
            b.put(x, y, z1, log, axis="y")
    for x in range(x0, x1 + 1):
        b.put(x, 3, z1, log, axis="x")
    knee_braces(b, w, [(x0, z1), (x0 + 4, z1), (x1, z1)], 2)
    # lean-to roof, high at the back
    for x in range(x0 - 1, x1 + 2):
        for i, z in enumerate(range(z0 - 1, z1 + 2)):
            y = 5 - i // 3
            b.put(x, y, z, MAT[style]["roof"], facing="north", **ST)
    # forge: chimney, lava, blast furnace, anvil, smithing table, grindstone, quench trough
    cx = x0 + 5
    for y in range(0, 8):
        b.put(cx, y, z0, "bricks")
    b.put(cx, 8, z0, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    b.put(cx, 0, z0 + 1, "lava_cauldron")
    b.put(cx - 1, 0, z0 + 1, "blast_furnace", facing="south", lit="true")
    b.put(cx + 1, 0, z0 + 1, "furnace", facing="south", lit="true")
    b.put(cx, 0, z0 + 4, "anvil", facing="east")
    b.put(x0 + 2, 0, z0 + 1, "smithing_table")
    b.put(x1 - 1, 0, z0 + 1, "grindstone", face="floor", facing="south")
    b.put(x1 - 1, 0, z0 + 4, "water_cauldron", level="3")
    b.put(*SMITH_STORE, "barrel", facing="up", open="false")
    b.put(x0 + 1, 0, z0 + 3, "chest", facing="east", type="single", waterlogged="false")
    b.put(cx, 3, z0 + 3, "lantern", hanging="true", waterlogged="false")
    for x in (x0 + 1, x0 + 2, x0 + 3, x1 - 3, x1 - 2):     # tool racks on the back wall
        if (x, 1, z0 + 1) not in b.b:
            b.put(x, 1, z0 + 1, f"{w}_shelf", facing="south")
    if (cx + 2, 0, z0 + 1) not in b.b:                     # a coal heap by the forge
        b.put(cx + 2, 0, z0 + 1, "coal_block")
    if level >= 3:
        # the citadel smith: a netherite anvil corner and an end rod lamp for the elytra work
        b.put(x0 + 3, 0, z0 + 6, "netherite_block")
        b.put(x0 + 3, 1, z0 + 6, "smithing_table")
        b.put(x1 - 2, 2, z0 + 3, "end_rod", facing="up")
        b.put(x1 - 3, 0, z0 + 6, "purpur_block")
    if level >= 2:
        # second anvil, iron bars window, tool rack, kingdom banner on the front post
        b.put(cx - 2, 0, z0 + 5, "chipped_anvil", facing="south")
        for x in (x0 + 2, x1 - 2):
            b.put(x, 2, z0, "iron_bars", north="false", south="false", east="true", west="true", waterlogged="false")
        b.put(x0 + 1, 1, z0 + 5, w + "_trapdoor", facing="east", half="top", open="false", powered="false", waterlogged="false")
        b.put(x0 + 4, 2, z1 + 1, "{color}_wall_banner", facing="south")
    return b.b


def woodcutter(style, level):
    """Woodcutter add-on, west of the second house: log store, chopping block, shed; level 2 adds a sawmill."""
    s = STYLES[style]
    b = B()
    w = s["wood"]
    log = MAT[style]["log"]
    x0, x1, z0, z1 = -30, -23, 21, 29
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if (x * 3 + z) % 5 == 0:
                b.put(x, -1, z, "coarse_dirt")
    # open shed: posts, slab roof
    for x in (x0, x0 + 4):
        for z in (z0, z0 + 4):
            for y in range(0, 3):
                b.put(x, y, z, log, axis="y")
    # one roof over the log shed, and over the sawmill behind it once there is one
    small_roof(b, style, x0 - 1, x0 + 5, z1 if level >= 2 else z0 + 5, z0 - 1, 3)
    knee_braces(b, w, [(x0, z0), (x0 + 4, z0)], 2)
    # log piles inside the shed
    for x in range(x0 + 1, x0 + 4):
        for y in range(0, 2 if x != x0 + 2 else 3):
            b.put(x, y, z0 + 1, log, axis="x")
            b.put(x, y, z0 + 2, log, axis="x")
    b.put(*WOOD_STORE, "barrel", facing="up", open="false")
    # chopping block and stacked logs outside
    b.put(x0 + 6, 0, z0 + 6, "stripped_" + log, axis="y")
    for z in range(z0 + 7, z1):
        b.put(x1, 0, z, log, axis="z")
        if z % 2:
            b.put(x1, 1, z, log, axis="z")
    b.put(x0 + 2, 0, z1 - 1, "composter", level="0")
    if level >= 2:
        # sawmill: stonecutter under a small roof, plank stacks
        sx, sz = x0 + 1, z1 - 3
        b.put(sx, 0, sz, "stonecutter", facing="east")
        for x in (sx - 1, sx + 2):
            for y in range(0, 3):
                b.put(x, y, sz - 1, log, axis="y")
                b.put(x, y, sz + 1, log, axis="y")
        for x in (sx - 1, sx + 2):          # the sawmill's posts reach up to the shed roof
            for z in (sz - 1, sz + 1):
                if (x, 3, z) not in b.b:
                    b.put(x, 3, z, log, axis="y")
        b.put(sx + 1, 0, sz, w + "_planks")
        b.put(sx + 1, 1, sz, w + "_slab", type="bottom", waterlogged="false")
    return b.b


# x0, x1, z0, z1 of the wall ring: about 320 x 250 (user, 2026-11-23: the whole site twice as big; 2026-11-29: a
# quarter bigger again, laid out like a real castle town). The gate is in the middle of the south side (z1).
WALL = (-153, 167, -125, 125)
WALL_SQUARE = WALL
# The round castle (19.11, founding menu): a ring wall, an ellipse around the same town (centre x, z, half axes),
# sized so every building stays 9+ blocks inside it; its bottom (z1) is the gate. Round templates are written to
# <style>_round/ and only for what the shape changes (walls, gate, posterns, roads, lamps); the mod takes a round one
# where it exists, else the square one (Settlements.template).
ROUND = (7, 0, 190, 158)
SHAPE = ["square"]
_RING = {}


def set_shape(shape):
    global WALL
    SHAPE[0] = shape
    cx, cz, a, bb = ROUND
    WALL = WALL_SQUARE if shape == "square" else (cx - a, cx + a, cz - bb, cz + bb)
    # the main street runs on to the gate; the lanes to the side gates start three in from their doors
    for i, t in enumerate(ROAD_TRUNKS):
        if t[0] == "gate":
            ROAD_TRUNKS[i] = (t[0], t[1], (t[2][0], WALL[3]), *t[3:])
    k = 3 if shape == "square" else 4      # past the round wall's two-wide walkway
    ROAD_GOALS["postern"] = [(n, (c[0] - POSTERN_DIRS[n][0][0] * k, c[1] - POSTERN_DIRS[n][0][1] * k))
                             for n, c in sorted(postern_cells().items())]


def round_shape():
    return SHAPE[0] == "round"


def ring_info():
    """The ring of the current shape: (ordered closed path of wall cells, set of them, set of the cells inside)."""
    key = (SHAPE[0], WALL)
    if key in _RING:
        return _RING[key]
    import math
    x0, x1, z0, z1 = WALL
    if not round_shape():
        path = [(x, z0) for x in range(x0, x1 + 1)] + [(x1, z) for z in range(z0 + 1, z1 + 1)]
        path += [(x, z1) for x in range(x1 - 1, x0 - 1, -1)] + [(x0, z) for z in range(z1 - 1, z0, -1)]
    else:
        cx, cz, a, bb = ROUND
        f = lambda x, z: ((x - cx) / a) ** 2 + ((z - cz) / bb) ** 2
        path = []
        n = 8000
        for i in range(n):
            t = 2 * math.pi * i / n
            c = (round(cx + a * math.cos(t)), round(cz + bb * math.sin(t)))
            if path and c == path[-1]:
                continue
            if path:
                px, pz = path[-1]
                if c[0] != px and c[1] != pz:     # keep it closed for mobs: a step, never only a corner touch
                    m1, m2 = (c[0], pz), (px, c[1])
                    path.append(m1 if abs(f(*m1) - 1) <= abs(f(*m2) - 1) else m2)
            if c not in path[-3:]:
                path.append(c)
        if path[-1] == path[0]:
            path.pop()
        px, pz = path[-1]
        c = path[0]
        if c[0] != px and c[1] != pz:
            m1, m2 = (c[0], pz), (px, c[1])
            path.append(m1 if abs(f(*m1) - 1) <= abs(f(*m2) - 1) else m2)
        # a single cell sticking out (path goes there and straight back) is cut off
        seen, out = set(), []
        for c in path:
            if c in seen:
                while out and out[-1] != c:
                    seen.discard(out.pop())
                continue
            out.append(c)
            seen.add(c)
        path = out
    ring = set(path)
    inside, todo = set(), [(HEART[0], 0)]
    while todo:
        c = todo.pop()
        if c in inside or c in ring or not (x0 < c[0] < x1 and z0 < c[1] < z1):
            continue
        inside.add(c)
        todo += [(c[0] + 1, c[1]), (c[0] - 1, c[1]), (c[0], c[1] + 1), (c[0], c[1] - 1)]
    _RING[key] = (path, ring, inside)
    return _RING[key]


def ring_normal(x, z):
    """Outward direction of the wall at ring cell (x, z): one of the four, or both set at a corner / diagonal."""
    x0, x1, z0, z1 = WALL
    if not round_shape():
        return (-1 if x == x0 else 1 if x == x1 else 0, -1 if z == z0 else 1 if z == z1 else 0)
    cx, cz, a, bb = ROUND
    u, v = (x - cx) / a, (z - cz) / bb
    return ((1 if u > 0 else -1) if abs(u) > 0.38 else 0, (1 if v > 0 else -1) if abs(v) > 0.38 else 0)


def ring_inner():
    """The walkway's cells inside the ring: the cells beside the wall and the next ones in (on the round wall's
    diagonal steps a single row would only touch at its corners, so it is two wide)."""
    path, ring, inside = ring_info()
    one = {(x + dx, z + dz) for x, z in path for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))} & inside
    if not round_shape():
        return one
    return one | ({(x + dx, z + dz) for x, z in one for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))} & inside)


def ring_section(x, z):
    """Anchor column of the 4-cell wall section that the ring cell (x, z) belongs to."""
    path, _, _ = ring_info()
    idx = RING_INDEX.setdefault((SHAPE[0], WALL), {c: i for i, c in enumerate(path)})
    i = idx[(x, z)]
    return path[min(len(path) - 1, i // 4 * 4 + 2)]


RING_INDEX = {}


def inward(cx, cz):
    """Direction from a wall tower at (cx, cz) on the ring into the settlement: (dx, dz), both set for a corner."""
    x0, x1, z0, z1 = WALL
    if round_shape():
        nx, nz = ring_normal(cx, cz)
        return (-nx, -nz)
    return (1 if cx == x0 else -1 if cx == x1 else 0, 1 if cz == z0 else -1 if cz == z1 else 0)


GATE_TOWER = 6  # the towers flanking the gate stand this far from its middle, clear of the gatehouse
# signal fire on every tower top: an unlit campfire the mod lights in a chain when an attack comes (SignalFires.java
# takes every unlit campfire of a template for one, so later watchtowers only need to place this too)
SIGNAL_FIRE = ("campfire", dict(facing="south", lit="false", signal_fire="false", waterlogged="false"))


def outer_corner(cx, cz, x0, z0, size=5):
    """The corner of a tower (size x size from x0, z0) that looks out of the settlement, for its signal fire."""
    dx, dz = inward(cx, cz)
    return (x0 if dx > 0 else x0 + size - 1 if dx < 0 else x0 if cx < HEART[0] else x0 + size - 1,
            z0 if dz > 0 else z0 + size - 1 if dz < 0 else z0 if cz < HEART[2] else z0 + size - 1)


def tower_spots(level):
    """Where the wall towers stand (ring coordinates): corners and gate from the first towers on, the stone wall's
    last level adds towers along the long sides."""
    x0, x1, z0, z1 = WALL
    gx = HEART[0]
    if round_shape():
        import math
        cx, cz, a, bb = ROUND
        path, _, _ = ring_info()
        spots = [(gx - GATE_TOWER, z1), (gx + GATE_TOWER, z1)]
        angles = (0, 180, 240, 300) if level < 4 else (0, 30, 150, 180, 210, 240, 270, 300, 330)
        for deg in angles:
            t = math.radians(deg)
            px, pz = cx + a * math.cos(t), cz + bb * math.sin(t)
            spots.append(min(path, key=lambda c: (c[0] - px) ** 2 + (c[1] - pz) ** 2))
        return spots
    spots = [(x0, z0), (x1, z0), (x0, z1), (x1, z1), (gx - GATE_TOWER, z1), (gx + GATE_TOWER, z1)]
    if level >= 4:
        # along the sides about every 50 blocks, none crowding the gate's own towers
        for k in range(1, 5):
            x = x0 + round(k * (x1 - x0) / 5)
            spots.append((x, z0))
            if abs(x - gx) > 3 * GATE_TOWER:
                spots.append((x, z1))
        for k in range(1, 4):
            z = z0 + round(k * (z1 - z0) / 4)
            spots += [(x0, z), (x1, z)]
    return spots


# Side gates (user, 2026-11-23): one main gate, small posterns on the other sides, bought one by one (track postern:
# 1 west, 2 east, 3 north). The wall keeps a plug in each opening until its postern is built (a segment with the rule
# (postern, -n): on while the postern track is below n).
POSTERNS = ((1, "w"), (2, "e"), (3, "n"))


def postern_cells():
    # each on the anchor column of its wall section (palisade and stone wall stand on the same ground there)
    x0, x1, z0, z1 = WALL
    if round_shape():
        # on the round wall: the section anchor nearest the square castle's spots (west and east at z 26, north at x -45)
        path, _, _ = ring_info()
        anchors = {ring_section(*c) for c in path}
        pick = lambda tx, tz: min(anchors, key=lambda c: (c[0] - tx) ** 2 + (c[1] - tz) ** 2)
        return {1: pick(x0, 25), 2: pick(x1, 25), 3: pick(-47, z0)}
    # on a section's anchor column (x0 + 2 + 4k, z0 + 2 + 4k): with the 2026-11-29 ring they moved from z 26 / x -45
    return {1: (x0, 25), 2: (x1, 25), 3: (-47, z0)}


POSTERN_DIRS = {1: ((-1, 0), (0, 1)), 2: ((1, 0), (0, 1)), 3: ((0, -1), (1, 0))}  # n -> (outward, across)


def plug_segments(b):
    """Registers the postern plugs' segments on a walls template; returns {ring cell: segment index}."""
    SEGDEF_OF[id(b.b)] = [(f"postern_{n}", [("postern", -n)]) for n, _ in POSTERNS]
    SEGS_OF[id(b.b)] = {}
    return {cell: n - 1 for n, cell in postern_cells().items()}


def postern_columns(n):
    """Columns outside the wall that postern n builds on: its bridge and the posts at its foot."""
    cx, cz = postern_cells()[n]
    out, across = POSTERN_DIRS[n]
    cols = set(postern_deck(n))
    cols |= {(cx + out[0] + across[0] * k * 2, cz + out[1] + across[1] * k * 2) for k in (-1, 1)}
    return cols


def mark_plugs(b, plugs, top):
    """Puts the blocks of the plug cells up to y top, and whatever the wall has where the postern's bridge goes,
    into their postern's segment."""
    segs = SEGS_OF[id(b.b)]
    cols = {c: n - 1 for n, _ in POSTERNS for c in postern_columns(n)}
    for (x, y, z) in list(b.b):
        if (x, z) in plugs and 0 <= y <= top:
            segs[(x, y, z)] = [plugs[(x, z)]]
        elif (x, z) in cols:
            segs[(x, y, z)] = [cols[(x, z)]]


def walls(style, level):
    """Walls track. 1: log palisade with sharpened tops and a gate on the main road.
    2: inner walkway, corner watchtowers and gate towers with lanterns."""
    if level >= 3:
        return stone_walls(style, level)
    s = STYLES[style]
    b = B()
    FOLLOW.add(id(b.b))
    ANCHORS_OF[id(b.b)] = b.anchors
    plugs = plug_segments(b)
    w = s["wood"]
    log = MAT[style]["log"]
    x0, x1, z0, z1 = WALL
    gx = HEART[0]
    ring = [(x, z0) for x in range(x0, x1 + 1)] + [(x, z1) for x in range(x0, x1 + 1)]
    ring += [(x0, z) for z in range(z0 + 1, z1)] + [(x1, z) for z in range(z0 + 1, z1)]
    if round_shape():
        ring = ring_info()[0]
    ring_set = set(ring)
    for x, z in ring:
        if z == z1 and abs(x - gx) <= 2:
            continue  # the gate and its posts
        h = 3 + ((x * 7 + z * 13) % 3 == 0)
        for y in range(0, h):
            b.put(x, y, z, log, axis="y")
        b.put(x, h, z, w + "_fence")
        if not (z == z1 and abs(x - gx) <= 2):
            b.put(x, -1, z, "coarse_dirt")
    # the gate opening stays free: gates are their own track
    if level >= 2:
        # walkway on the inside at y=2, reached from the towers
        inner = {(x, z0 + 1) for x in range(x0 + 1, x1)} | {(x, z1 - 1) for x in range(x0 + 1, x1) if abs(x - gx) > 2}
        inner |= {(x0 + 1, z) for z in range(z0 + 1, z1)} | {(x1 - 1, z) for z in range(z0 + 1, z1)}
        if round_shape():
            inner = {(x, z) for x, z in ring_inner() if not (z >= z1 - 2 and abs(x - gx) <= 2)}
        for x, z in (sorted(inner) if round_shape() else inner):
            b.put(x, 2, z, w + "_slab", type="top", waterlogged="false")
        for cx, cz in tower_spots(level):
            # 5x5 watchtower straddling the wall, which runs on through it: corner posts, a platform at 6 with
            # rails and a roof, and a ladder on the inside of the wall
            tx = max(x0 - 2, min(x1 - 2, cx - 2))
            tz = max(z0 - 2, min(z1 - 2, cz - 2))
            if round_shape():
                tx, tz = cx - 2, cz - 2
            ccx, ccz = tx + 2, tz + 2
            b.anchor = (ccx, ccz)
            for x in range(tx, tx + 5):
                for z in range(tz, tz + 5):
                    corner = x in (tx, tx + 4) and z in (tz, tz + 4)
                    edge = x in (tx, tx + 4) or z in (tz, tz + 4)
                    for y in range(0, 10):
                        if corner or (x, z) in ring_set and y < 6:
                            b.put(x, y, z, log, axis="y")
                        elif y < 6:
                            b.put(x, y, z, "air")
                        else:
                            b.b.pop((x, y, z), None)
                    b.put(x, 6, z, w + "_planks")
                    if edge and not corner:
                        b.put(x, 7, z, w + "_fence")
                    b.put(x, 10, z, w + "_slab", type="bottom", waterlogged="false")
            dx, dz = inward(cx, cz)
            lx, lz = ccx + dx, ccz + dz
            fx, fz = (dx, 0) if dx else (0, dz)  # the ladder leans on the wall behind it
            if round_shape():
                # the round wall crosses the tower slantwise: the ladder stands inside, against a wall log
                inside = ring_info()[2]
                opts = [((x, z), (-wx, -wz)) for x in range(tx + 1, tx + 4) for z in range(tz + 1, tz + 4)
                        if (x, z) not in ring_set and (x, z) in inside
                        for wx, wz in ((1, 0), (-1, 0), (0, 1), (0, -1)) if (x + wx, z + wz) in ring_set]
                if opts:
                    (lx, lz), (fx, fz) = min(opts)
            for y in range(0, 7):
                b.put(lx, y, lz, "ladder", facing={(1, 0): "east", (-1, 0): "west", (0, 1): "south", (0, -1): "north"}[(fx, fz)], waterlogged="false")
            b.put(ccx, 9, ccz, "lantern", hanging="true", waterlogged="false")
            fx, fz = outer_corner(cx, cz, tx, tz)
            b.put(fx, 11, fz, SIGNAL_FIRE[0], **SIGNAL_FIRE[1])   # on the roof, over its outer corner post
            b.anchor = None
    mark_plugs(b, plugs, 1)
    return b.b


# ---------------- roads ----------------
# The streets are laid out by hand (ROAD_TRUNKS); the lane to every door, gate and work yard is then routed around
# everything that is ever built, so no road runs through a building and no door is left without one. A street or
# lane is built once something it leads to exists: each piece carries the (track, level) rules of what lies on it
# or beyond it. tools/check.py verifies the result at every tier.
#   name, (x from, to), (z from, to), centre line ('x' or 'z', value), the piece it branches off, its own rules
ROAD_TRUNKS = [
    # the street hierarchy (user, 2026-11-23): the main street 7 wide (gate - square - castle), side streets 5 wide,
    # lanes to the doors 3 wide (routed below), alleys of 1-2 between houses that stand in pairs. A street is laid
    # once something on it or beyond it is built; from the town tier (main 8) the whole grid is there.
    # The plan of a real castle town (user, 2026-11-29): the inner ward (Kernburg) behind the keep with its own wall,
    # the outer ward (Vorburg) on both sides of it with the garrison in the west and the stores in the east, the
    # town between the keep and the gate. Streets named castle_* carry no town houses and no clear strip.
    ("gate", (4, 10), (8, 125), ("x", 7), None, [("main", 1)]),                 # the main street: square to the gate
    ("plaza", (-14, 28), (8, 26), ("x", 7), "gate", [("main", 7)]),             # the big town square
    ("main_w1", (-47, 7), (15, 19), ("z", 17), "gate", [("main", 8)]),         # the high street through the square
    ("main_w2", (-88, -48), (15, 19), ("z", 17), "main_w1", [("main", 8)]),
    ("main_w3", (-143, -89), (15, 19), ("z", 17), "main_w2", [("main", 8)]),
    ("main_e1", (7, 61), (15, 19), ("z", 17), "gate", [("main", 8)]),
    ("main_e2", (62, 100), (15, 19), ("z", 17), "main_e1", [("main", 8)]),
    ("main_e3", (101, 157), (15, 19), ("z", 17), "main_e2", [("main", 8)]),
    ("town_w", (-60, -56), (17, 110), ("x", -58), "main_w2", [("main", 8)]),    # the two long streets of the town
    ("town_e", (70, 74), (17, 110), ("x", 72), "main_e2", [("main", 8)]),
    ("south_w1", (-55, 7), (56, 60), ("z", 58), "gate", [("main", 8)]),        # the crafts street
    ("south_w2", (-143, -56), (56, 60), ("z", 58), "town_w", [("main", 8)]),
    ("south_e1", (7, 69), (56, 60), ("z", 58), "gate", [("main", 8)]),
    ("south_e2", (70, 157), (56, 60), ("z", 58), "town_e", [("main", 8)]),
    ("south2_w", (-56, 7), (92, 96), ("z", 94), "gate", [("main", 8)]),        # the street near the gate
    ("south2_e", (7, 70), (92, 96), ("z", 94), "gate", [("main", 8)]),
    # the outer ward: one street on each side of the inner ward
    ("castle_outer_w", (-88, -84), (-108, 17), ("x", -86), "main_w2", []),
    ("castle_outer_e", (96, 100), (-108, 17), ("x", 98), "main_e2", []),
    # the inner ward: two gates in its south wall, a street across it
    ("castle_gw", (-47, -43), (-24, 17), ("x", -45), "main_w1", []),
    ("castle_ge", (57, 61), (-24, 17), ("x", 59), "main_e1", []),
    ("castle_iw", (-47, -43), (-57, -25), ("x", -45), "castle_gw", []),
    ("castle_ie", (57, 61), (-57, -25), ("x", 59), "castle_ge", []),
    ("castle_inner", (-75, 89), (-57, -53), ("z", -55), "castle_iw", []),
]
# plots kept free: the church (built in a later wave, on the highest hill of a hill town) and the lord's own plot
# (user, 2026-11-29: his to build on, reserved at its biggest from the start, never touched by the builders). No lane
# crosses them and no town house stands on them.
RESERVED = {"church": (-121, 64, -83, 101), "lord": (-20, -108, 27, -61)}
# the streets a building keeps 3 blocks of clear ground from (main and side streets; not lanes, alleys or the square)
WIDE_STREETS = {t[0] for t in ROAD_TRUNKS if not t[0].startswith(("castle_", "plaza", "place_"))}
# places without a door that still need a way to them: track -> [(level, (x, z))], in the frame of the templates
# before RELOCATE (they move with their building)
ROAD_GOALS = {
    "smith": [(1, (-12, 10))], "wood": [(1, (-31, 20))], "farm": [(1, (26, 11)), (1, (20, 5)), (2, (39, 10))],
    "stables": [(1, (47, 25))], "apiary": [(1, (52, 11))], "kennel": [(1, (52, 22))], "lair": [(1, (9, -23))],
    "cellar": [(1, (3, 11))], "garden": [(1, (79, -75))], "markethall": [(1, (-13, 2))],
    "postern": [(1, (-150, 25)), (2, (164, 25)), (3, (-47, -122))],
    "lordplot": [(1, (3, -60))],   # the gate of the lord's plot, in the middle of its south side at every size
}
# Where each track's plot lies in the big site: a move of the whole track (all levels) from where its templates draw
# it (after the spacing moves of build_jobs). Laid out anew on 2026-11-29 as a real castle town (see ROAD_TRUNKS). The one source of truth for the layout: written to
# kingdomquest/layout.json, from which the mod places workers, trophies, pets and the rest (see Layout.java).
RELOCATE = {
    "church": (-21, 130),
    "apiary": (-71, 64),
    "archaeology": (47, -111),
    "armorer": (-78, -141),
    "bakery": (139, 75),
    "barracks": (-130, -137),
    "belfry": (-57, -1),
    "brewery": (-55, -34),
    "carpenter": (-78, 111),
    "cartographer": (-17, -57),
    "dyehouse": (55, 151),
    "farm": (-72, 66),
    "garden": (-30, -11),
    "guild": (-45, -26),
    "herbs": (210, -145),
    "jail": (-144, -123),
    "kennel": (-151, -83),
    "lair": (67, -65),
    "library": (-38, -98),
    "market": (-8, 19),
    "markethall": (-24, 41),
    "mill": (160, 32),
    "mine": (-182, -29),
    "monastery": (3, 118),
    "music": (-7, -76),
    "nether": (188, -91),
    "royal": (-71, -39),
    "saddler": (-149, -121),
    "sawmill": (-102, 111),
    "smelter": (36, -162),
    "smith": (-85, -88),
    "stables": (-178, -113),
    "storehouse": (140, -169),
    "tannery": (9, 29),
    "tavern": (28, 49),
    "tourney": (-111, -33),
    "townhall": (-17, 32),
    "trophy": (-37, -91),
    "weaver": (136, 111),
    "wood": (-106, -48),
    "workshop": (151, -101),
}
ROAD_PLAN = {}   # style -> the plan of that style's roads
SEGS_OF = {}     # blocks dict id -> {pos: [segment index, ...]}
SEGDEF_OF = {}   # blocks dict id -> [(segment name, rules)]
DOCK_JOBS = []
FOLLOW = set()  # ids of block dicts whose blocks follow the terrain (roads, lamps, walls)
ANCHORS_OF = {}  # blocks dict id -> {pos: (x, z) anchor column}


# Rows of town houses along the east-west streets (user, 2026-11-24: rows of houses with small alleys between them,
# a lived-in town instead of an empty grid). They belong to the main track: the town fills up as it grows, the houses
# nearest the square first. Each house keeps an alley of 2-3 blocks to the next; doors open onto the street.
HOUSE_RECTS = {}   # style -> [(x0, z0, x1, z1)] footprints of the town houses (their own levelled plots)
HOUSE_TIERS = (("village_1", 4), ("town_1", 10), ("castle_1", 10), ("castle_2", 10), ("citadel_1", 999))


CW = {"north": "east", "east": "south", "south": "west", "west": "north"}


def turned(blocks, cw):
    """The blocks turned a quarter round about the origin (clockwise seen from above if cw), properties with them."""
    out = {}
    m = CW if cw else {v: k for k, v in CW.items()}
    for (x, y, z), (name, props) in blocks.items():
        p = dict(props)
        if "facing" in p and p["facing"] in m:
            p["facing"] = m[p["facing"]]
        if p.get("axis") in ("x", "z"):
            p["axis"] = "z" if p["axis"] == "x" else "x"
        if all(d in props for d in CW):
            for d in CW:
                p[m[d]] = props[d]
        if "rotation" in p:
            p["rotation"] = str((int(p["rotation"]) + (4 if cw else 12)) % 16)
        out[(-z, y, x) if cw else (z, y, -x)] = (name, p)
    return out


def town_house(style, variant, side, along, edge):
    """One town house, door to the street: blocks and footprint. side: 'n'/'s' of an east-west street (edge = the
    street's z edge on that side), 'e'/'w' of a north-south street (edge = its x edge); along = where it stands along it."""
    t = B()
    house(t, style, 12 * variant, 0)       # door south at z 8, porch at z 9; footprint x -1..7, z -1..9 (after the shift)
    base = {(x - 12 * variant, y, z): v for (x, y, z), v in t.b.items()}
    if side == "n":                         # as drawn: porch on the street's north edge
        dx, dz, blocks = along, edge - 10, base
    elif side == "s":                       # mirrored: door north
        m = B()
        mirror_into(m, base, 0, 8)
        dx, dz, blocks = along, edge + 2, m.b
    elif side == "e":                       # turned clockwise: door west, porch at x = -9
        dx, dz, blocks = edge + 10, along, turned(base, True)
    else:                                   # turned back: door east, porch at x = 9
        dx, dz, blocks = edge - 10, along, turned(base, False)
    out = {(x + dx, y, z + dz): v for (x, y, z), v in blocks.items()}
    xs = [x for x, _, _ in out]
    zs = [z for _, _, z in out]
    # a house whose steps reach further (the stilt house's stair) moves back so it ends at the street's edge
    sx = {"e": edge - min(xs), "w": edge - max(xs)}.get(side, 0)
    sz = {"n": edge - max(zs), "s": edge - min(zs)}.get(side, 0)
    sx = max(sx, 0) if side == "e" else min(sx, 0)
    sz = max(sz, 0) if side == "s" else min(sz, 0)
    if sx or sz:
        out = {(x + sx, y, z + sz): v for (x, y, z), v in out.items()}
    return out, (min(xs) + sx, min(zs) + sz, max(xs) + sx, max(zs) + sz)


def add_town_houses(style, jobs):
    taken = set()
    for j in jobs:
        for (x, y, z), (bn, _) in j[2].items():
            if y >= -1 and bn not in ("minecraft:snow", "minecraft:air"):
                taken.add((x, z))
    taken = {(x + dx, z + dz) for (x, z) in taken for dx in (-2, -1, 0, 1, 2) for dz in (-2, -1, 0, 1, 2)}
    streets = set()
    for name, (xa, xb), (za, zb), _axis, _par, _own in ROAD_TRUNKS:
        streets |= {(x, z) for x in range(xa, xb + 1) for z in range(za, zb + 1)}
    for x0_, z0_, x1_, z1_ in RESERVED.values():
        taken |= {(x, z) for x in range(x0_ - 2, x1_ + 3) for z in range(z0_ - 2, z1_ + 3)}
    wx0, wx1, wz0, wz1 = WALL
    spots = []   # (distance to the heart, order, blocks, rect)
    n = 0
    for name, (xa, xb), (za, zb), (axis, line), _par, _own in ROAD_TRUNKS:
        if name.startswith(("plaza", "place_", "castle_")):
            continue
        if axis == "z":
            sides, lo, hi = (("n", za - 1), ("s", zb + 1)), xa + 1, xb - 7
        else:
            sides, lo, hi = (("e", xb + 1), ("w", xa - 1)), za + 1, zb - 7
        for side, edge in sides:
            a, k = lo, 0
            while a <= hi:
                blocks, r = town_house(style, (a // 9 + k) % 4, side, a, edge)
                cells = {(x, z) for x in range(r[0], r[2] + 1) for z in range(r[1], r[3] + 1)}
                inside = wx0 + 12 <= r[0] and r[2] <= wx1 - 12 and wz0 + 12 <= r[1] and r[3] <= wz1 - 12
                # the town houses are the same in a round castle: they stay 9 inside its ring too
                rcx, rcz, ra, rb = ROUND
                inside = inside and all(((qx - rcx) / (ra - 9)) ** 2 + ((qz - rcz) / (rb - 9)) ** 2 <= 1
                                        for qx in (r[0], r[2]) for qz in (r[1], r[3]))
                if inside and not cells & taken and not cells & streets:
                    cx, cz = (r[0] + r[2]) // 2, (r[1] + r[3]) // 2
                    spots.append((abs(cx - HEART[0]) + abs(cz - HEART[2]), n, blocks, r))
                    n += 1
                    taken |= {(x + dx, z + dz) for (x, z) in cells for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
                    a += 9 + (k % 3 == 2)   # an alley of 2, every third one 3
                    k += 1
                else:
                    a += 1
    spots.sort(key=lambda sp: sp[:2])
    by_name = {j[1]: j for j in jobs}
    rects = HOUSE_RECTS.setdefault(style, [])
    start = 0
    for tier_i, (tier, count) in enumerate(HOUSE_TIERS):
        for _d, _n, blocks, r in spots[start:start + count]:
            for later, _ in HOUSE_TIERS[tier_i:]:
                if later in by_name:
                    by_name[later][2].update(blocks)
            rects.append(r)
        start += count


def track_of(name):
    t = name.rsplit("_", 1)[0]
    return {"tent": "main", "hamlet": "main", "village": "main", "town": "main", "castle": "main", "citadel": "main",
            "wall": "walls", "road": "roads", "lamp": "lamps"}.get(t, t)


def plan_roads(style, jobs):
    """Lays out the style's road network around its buildings. jobs: the finished (moved) templates of the style.
    Returns dict(cells={(x, z): (kind, [segment names])}, segments=[(name, rules)], lamps=[(x, z, dx, dz, segment)])."""
    import heapq
    x0, x1, z0, z1 = WALL
    gx = HEART[0]
    hard = set()      # cells a road may never use
    plots_of = {}     # cells of the add-ons' buildings -> track (for the clear strip along the wide streets)
    eaves = set()     # cells under a roof's edge: fine for a road, not for a lamp post
    doors = []        # (track, level, door cell, (dx, dz))
    for j in jobs:
        name, blocks = j[1], j[2]
        track, level = track_of(name), int(name.rsplit("_", 1)[1])
        if name.startswith(("tent_", "road_", "lamp_", "dock_", "tram_", "quarry_", "lumbercamp_", "minecamp_")):
            continue
        if track == "main":
            level += {"hamlet": 3, "village": 6, "town": 7, "castle": 8, "citadel": 10}[name.rsplit("_", 1)[0]]
        for (x, y, z), (bn, props) in blocks.items():
            if bn == "minecraft:snow" or bn == "minecraft:air" and y != -1:
                continue  # (air at ground level is a stairwell or a moat: no road there either)
            if -1 <= y <= 2:
                hard.add((x, z))
                if track not in ("main", "walls", "gate", "cellar"):
                    plots_of.setdefault((x, z), track)
            elif 3 <= y <= 5:
                eaves.add((x, z))
            if bn.endswith("_door") and props.get("half") == "lower" and y <= 3:
                d = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}[props["facing"]]
                doors.append((track, level, (x, z), d))
    for x0_, z0_, x1_, z1_ in RESERVED.values():
        hard |= {(x, z) for x in range(x0_, x1_ + 1) for z in range(z0_, z1_ + 1)}
    for x in range(gx - 1, gx + 2):
        for z in range(z1 - 3, z1 + 1):
            hard.discard((x, z))  # the gate's passage
    hard.discard((HEART[0], HEART[2]))
    hard.add((HEART[0], HEART[2]))
    lo_x, hi_x, lo_z, hi_z = x0 + 3, x1 - 3, z0 + 3, z1 - 3
    deep = None
    if round_shape():
        # three in from the round wall (past the walkway): the cells inside it, less the wall and the two next to it
        _, wall_cells, inside = ring_info()
        band = set(wall_cells)
        for _ in range(2):
            band |= {(x + dx, z + dz) for x, z in band for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))}
        deep = inside - band
    near = {(x + dx, z + dz) for (x, z) in hard for dx in (-1, 0, 1) for dz in (-1, 0, 1)} - hard

    cells = {}   # (x, z) -> [kind, [segments]]
    rules = {}
    parent = {}
    for name, (xa, xb), (za, zb), (axis, line), par, own in ROAD_TRUNKS:
        rules[name] = list(own)
        parent[name] = par
        for x in range(xa, xb + 1):
            for z in range(za, zb + 1):
                if (x, z) in hard:
                    continue
                core = (x if axis == "x" else z) == line
                if (x, z) in cells:
                    if core:
                        cells[(x, z)][0] = "core"
                    cells[(x, z)][1].append(name)  # shared by two streets: there as soon as either is
                    continue
                cells[(x, z)] = ["core" if core else "side", [name]]
    # the 3-block clear strip (user, 2026-11-23): no add-on stands within 3 blocks of a main or side street
    wide = {c for c, v in cells.items() if any(n in WIDE_STREETS for n in v[1])}
    for (x, z), track in plots_of.items():
        if any((x + dx, z + dz) in wide for dx in range(-3, 4) for dz in range(-3, 4)):
            raise SystemExit(f"{style}: {track} at {(x, z)} stands within 3 blocks of a main or side street")
    # a lane ends at a street; the square is only paved at the village tier, so lanes cross it to the street beyond
    trunk = {c for c, v in cells.items() if v[1] != ["plaza"]}

    goals = []
    seen = set()
    for track, level, (x, z), (dx, dz) in sorted(doors):
        if track == "main" and (x, z) == (HEART[0], z) and abs(z - HEART[2]) < 12 and abs(x - HEART[0]) <= 1:
            continue  # the main building's own door: its forecourt reaches the high street
        for i in range(1, 7):
            c = (x + dx * i, z + dz * i)
            if c not in hard:
                if (track, c) not in seen:
                    seen.add((track, c))
                    goals.append((track, level, c))
                break
    for track, extra in ROAD_GOALS.items():
        dx, dz = RELOCATE.get(track, (0, 0))
        for level, c in extra:
            goals.append((track, level, (c[0] + dx, c[1] + dz)))

    def add_rule(piece, rule):
        while piece is not None:
            if rule not in rules[piece]:
                rules[piece].append(rule)
            piece = parent.get(piece)

    lanes = set()
    for track, level, goal in goals:
        seg = f"{track}_{level}_{goal[0]}_{goal[1]}".replace("-", "m")
        if goal in hard:
            raise SystemExit(f"{style}: the road goal of {track} at {goal} is inside a building")
        # Dijkstra from the goal to the nearest street, straight lines preferred, away from walls where possible
        start = (goal[0], goal[1], 0, 0)
        dist = {start: 0.0}
        prev = {}
        heap = [(0.0, start)]
        end = None
        while heap:
            d, cur = heapq.heappop(heap)
            if d > dist.get(cur, 1e9):
                continue
            x, z, px, pz = cur
            if (x, z) in trunk:
                end = cur
                break
            for ddx, ddz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                n = (x + ddx, z + ddz)
                if n in hard or not (lo_x <= n[0] <= hi_x and lo_z <= n[1] <= hi_z and (deep is None or n in deep)):
                    continue
                step = 0.55 if n in lanes or n in trunk else 1.0
                step += 1.5 if n in near else 0.0
                step += 1.2 if (px, pz) != (0, 0) and (px, pz) != (ddx, ddz) else 0.0
                nxt = (n[0], n[1], ddx, ddz)
                if d + step < dist.get(nxt, 1e9):
                    dist[nxt] = d + step
                    prev[nxt] = cur
                    heapq.heappush(heap, (d + step, nxt))
        if end is None:
            raise SystemExit(f"{style}: no way for a road from {track} at {goal} to the streets")
        rule = (track, level)
        add_rule([n for n in cells[(end[0], end[1])][1] if n != "plaza"][0], rule)
        if goal in cells:
            cells[goal][0] = "core"  # the first road level only treads centre lines: a doorstep is always one
        cur = end
        path = []
        while cur in prev:
            cur = prev[cur]
            c = (cur[0], cur[1])
            if c in cells:
                if seg not in cells[c][1] and c not in trunk:
                    cells[c][1].append(seg)
                    if cells[c][1][0] != "plaza":
                        cells[c][0] = "core"
            else:
                cells[c] = ["core", [seg]]
            lanes.add(c)
            path.append(c)
        # a lane is 3 wide: its centre line and a cell on each side, wherever no building stands
        for c in path:
            for n in ((c[0] + 1, c[1]), (c[0] - 1, c[1]), (c[0], c[1] + 1), (c[0], c[1] - 1)):
                if n in hard or n in trunk or not (lo_x <= n[0] <= hi_x and lo_z <= n[1] <= hi_z and (deep is None or n in deep)):
                    continue
                if n in cells:
                    if seg not in cells[n][1]:
                        cells[n][1].append(seg)
                else:
                    cells[n] = ["side", [seg]]
        rules[seg] = [rule]
        parent[seg] = None

    # the centre lines must hang together (the first road level only treads those): link them through the streets
    core = {c for c, v in cells.items() if v[0] == "core"}
    start = (gx, HEART[2] + 2)
    comp = {start}
    queue = [start]
    while queue:
        x, z = queue.pop()
        for n in ((x + 1, z), (x - 1, z), (x, z + 1), (x, z - 1)):
            if n in core and n not in comp:
                comp.add(n)
                queue.append(n)
    changed = True
    while changed:
        changed = False
        rest = core - comp
        if not rest:
            break
        # breadth-first from the connected part through any road cell to the nearest loose centre cell
        back = {c: None for c in comp}
        queue = sorted(comp)
        found = None
        i = 0
        while i < len(queue) and found is None:
            x, z = queue[i]
            i += 1
            for n in ((x + 1, z), (x - 1, z), (x, z + 1), (x, z - 1)):
                if n in cells and n not in back and cells[n][1] != ["plaza"]:
                    back[n] = (x, z)
                    if n in rest:
                        found = n
                        break
                    queue.append(n)
        if found is None:
            break
        c = found
        while c is not None and c not in comp:
            cells[c][0] = "core"
            core.add(c)
            c = back[c]
        queue = [found]
        comp.add(found)
        while queue:
            x, z = queue.pop()
            for n in ((x + 1, z), (x - 1, z), (x, z + 1), (x, z - 1)):
                if n in core and n not in comp:
                    comp.add(n)
                    queue.append(n)
        changed = True

    # lamp posts along the streets: every 13th block of a centre line, on alternating sides, never on a road,
    # in a doorway or against a wall
    lamps = []
    goal_cells = {g for _, _, g in goals}
    taken = set()
    for name, (xa, xb), (za, zb), (axis, line), par, own in ROAD_TRUNKS:
        if name == "plaza" or (xb - xa + 1) * (zb - za + 1) < 16:
            continue
        along = range(za, zb + 1) if axis == "x" else range(xa, xb + 1)
        side = 1
        for n, v in enumerate(along):
            # one post every 13 blocks, sides alternating: a lantern's light reaches ~14 blocks, and since 1.18
            # hostile mobs only spawn in complete darkness, so the streets stay safe with half the clutter
            if n % 13 != 6:
                continue
            for sgn in (side, -side):
                for off in (1, 2, 3):
                    c = (line + sgn * off, v) if axis == "x" else (v, line + sgn * off)
                    if c not in cells:
                        break
                else:
                    continue
                d = (-sgn, 0) if axis == "x" else (0, -sgn)
                ok = c not in hard and c not in eaves and c not in goal_cells and (c[0] + d[0], c[1] + d[1]) in cells and \
                    all((c[0] + ex, c[1] + ez) not in taken and (c[0] + ex, c[1] + ez) not in goal_cells for ex in (-1, 0, 1) for ez in (-1, 0, 1)) and \
                    lo_x <= c[0] <= hi_x and lo_z <= c[1] <= hi_z and (deep is None or c in deep) and \
                    not any((c[0] + ex, c[1] + ez) in hard for ex, ez in ((1, 0), (-1, 0), (0, 1), (0, -1)))
                if ok:
                    lamps.append((c[0], c[1], d[0], d[1], name))
                    taken.add(c)
                    side = -sgn
                    break
    for c, d in (((-15, 8), (1, 0)), ((29, 8), (-1, 0)), ((-15, 26), (1, 0)), ((29, 26), (-1, 0))):
        if c not in hard and c not in cells and not any((c[0] + ex, c[1] + ez) in hard for ex, ez in ((1, 0), (-1, 0), (0, 1), (0, -1))):
            lamps.append((c[0], c[1], d[0], d[1], "plaza"))
    names = [t[0] for t in ROAD_TRUNKS] + sorted(k for k in rules if k not in {t[0] for t in ROAD_TRUNKS})
    segments = [(n, sorted(rules[n])) for n in names]
    plan = dict(cells={c: (v[0], v[1]) for c, v in cells.items()}, segments=segments, lamps=lamps, goals=goals, hard=hard)
    ROAD_PLAN[style] = plan
    return plan


ROAD_MATS = {
    1: ("dirt_path", "coarse_dirt"),
    2: ("dirt_path", "coarse_dirt"),
    3: ("cobblestone", "gravel", "mossy_cobblestone"),
    4: ("stone_bricks", "polished_andesite", "cracked_stone_bricks"),
}
# the region's own road stone from level 3 (user, 2026-11-18): main, border/second, a little of the third.
# Desert towns on red land get the red sandstone versions from the mod (see Settlements.redLand).
ROAD_STYLE = {
    "temperate": {3: ("cobblestone", "gravel", "mossy_cobblestone"), 4: ("stone_bricks", "polished_andesite", "cracked_stone_bricks")},
    "frozen": {3: ("cobblestone", "gravel", "andesite"), 4: ("cobblestone", "stone_bricks", "mossy_cobblestone")},
    "arid": {3: ("sandstone", "smooth_sandstone", "cut_sandstone"), 4: ("smooth_sandstone", "cut_sandstone", "sandstone")},
    "highland": {3: ("cobblestone", "gravel", "andesite"), 4: ("cobblestone", "polished_andesite", "andesite")},
    "wild": {3: ("mossy_cobblestone", "packed_mud", "coarse_dirt"), 4: ("mossy_stone_bricks", "mud_bricks", "packed_mud")},
}


def roads(style, level, key=None):
    """Roads track: 1 trodden path (centre line only), 2 full dirt roads, 3 cobblestone and gravel,
    4 stone brick with polished andesite borders."""
    b = B()
    plan = ROAD_PLAN[key or style]
    cells = plan["cells"]
    seg = {name: i for i, (name, _) in enumerate(plan["segments"])}
    m = ROAD_STYLE[style].get(level, ROAD_MATS[level])
    segs = {}
    for (x, z), (kind, names) in cells.items():
        h = (x * 73856093 ^ z * 19349663) % 20
        if level == 1:
            if kind != "core":
                continue
            block = m[0]
        elif level == 2:
            block = m[0] if h >= 2 else m[1]
        elif level == 3:
            block = m[1] if h < 5 else m[2] if h < 8 else m[0]
        else:
            border = any((x + dx, z + dz) not in cells for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            block = m[1] if border and kind != "core" else m[2] if h < 3 else m[0]
        b.put(x, -1, z, block)
        segs[(x, -1, z)] = [seg[n] for n in names]
    SEGS_OF[id(b.b)] = segs
    SEGDEF_OF[id(b.b)] = plan["segments"]
    FOLLOW.add(id(b.b))
    return b.b


def seg_trunks():
    return {t[0] for t in ROAD_TRUNKS}


def lamps(style, level, key=None):
    """Lamps track: 1 torches on posts, 2 lanterns on posts, 3 stone-footed posts with a hanging lantern on an arm."""
    s = STYLES[style]
    b = B()
    fence = s["wood"] + "_fence"
    plan = ROAD_PLAN[key or style]
    seg = {name: i for i, (name, _) in enumerate(plan["segments"])}
    segs = {}
    for x, z, dx, dz, name in plan["lamps"]:
        before = set(b.b)
        if level == 1:
            b.put(x, 0, z, fence)
            b.put(x, 1, z, "torch")
        elif level == 2:
            b.put(x, 0, z, fence)
            b.put(x, 1, z, fence)
            b.put(x, 2, z, "lantern", hanging="false", waterlogged="false")
        else:
            b.put(x, 0, z, "stone_brick_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
            for y in (1, 2, 3):
                b.put(x, y, z, fence)
            b.put(x + dx, 3, z + dz, fence)
            b.put(x + dx, 2, z + dz, "lantern", hanging="true", waterlogged="false")  # one lantern per post, on the arm
        for p in set(b.b) - before:
            segs[p] = [seg[name]]
    SEGS_OF[id(b.b)] = segs
    SEGDEF_OF[id(b.b)] = plan["segments"]
    FOLLOW.add(id(b.b))
    return b.b


def stairs_of(block):
    return {"stone_bricks": "stone_brick_stairs", "mossy_stone_bricks": "mossy_stone_brick_stairs", "nether_bricks": "nether_brick_stairs",
            "bricks": "brick_stairs", "mud_bricks": "mud_brick_stairs"}.get(block, block + "_stairs")


WALLMAT = {
    # castle walls, towers and gatehouse per region, after real ones (user, 2026-11-18)
    "temperate": dict(main="stone_bricks", alt="mossy_stone_bricks", crack="cracked_stone_bricks", top="stone_brick_wall", slab="stone_brick_slab",
                      gallery=("stripped_dark_oak_log", "brick_stairs", "brick_slab", "dark_oak")),
    "frozen": dict(main="cobblestone", alt="mossy_cobblestone", crack="stone_bricks", top="cobblestone_wall", slab="cobblestone_slab",
                   gallery=("stripped_spruce_log", "dark_oak_stairs", "dark_oak_slab", "spruce")),
    "arid": dict(main="smooth_sandstone", alt="sandstone", crack="cut_sandstone", top="sandstone_wall", slab="smooth_sandstone_slab",
                 merlon="cut_sandstone", point=True),
    "highland": dict(main="cobblestone", alt="andesite", crack="mossy_cobblestone", top="cobblestone_wall", slab="cobblestone_slab"),
    "wild": dict(main="mud_bricks", alt="packed_mud", crack="bricks", top="mud_brick_wall", slab="mud_brick_slab", merlon="calcite"),
}


def stone_walls(style, level):
    """Walls 3: stone curtain wall with a parapet and battlements, a walkway behind them and stairs up to it beside
    the gate. Walls 4: square towers at the corners, beside the gate and along the long sides. Each tower has a door
    at the ground, doors onto the walkway, a ladder inside up to the roof, arrow slits and the kingdom's banner."""
    b = B()
    # follows the land in 4-block sections: each section stands on the ground at its middle, so on a mountain
    # the wall steps up and down with the hills instead of floating over valleys
    FOLLOW.add(id(b.b))
    ANCHORS_OF[id(b.b)] = b.anchors
    plugs = plug_segments(b)
    WM = WALLMAT[style]
    main, alt, crack, wall_top, slab = WM["main"], WM["alt"], WM["crack"], WM["top"], WM["slab"]
    gal = WM.get("gallery")
    x0, x1, z0, z1 = WALL
    gx = HEART[0]
    H = 5
    POST = dict(up="true", north="none", south="none", east="none", west="none", waterlogged="false")

    def mat(x, y, z):
        h = (x * 73856093 ^ y * 19349663 ^ z * 83492791) % 20
        return alt if h < 3 else crack if h < 5 else main

    def section(x, z):
        """Anchor column of the wall section that the ring cell (x, z) belongs to."""
        if round_shape():
            return ring_section(x, z)
        if z in (z0, z1):
            return (min(x1, x0 + (x - x0) // 4 * 4 + 2), z)
        return (x, min(z1, z0 + (z - z0) // 4 * 4 + 2))

    ring = [(x, z0) for x in range(x0, x1 + 1)] + [(x, z1) for x in range(x0, x1 + 1)]
    ring += [(x0, z) for z in range(z0 + 1, z1)] + [(x1, z) for z in range(z0 + 1, z1)]
    if round_shape():
        ring = ring_info()[0]
    ring_set = set(ring)
    for x, z in ring:
        passage = z == z1 and abs(x - gx) <= 1
        house = z == z1 and abs(x - gx) <= 3  # where the gatehouse stands: plain stone, so both fit together
        b.anchor = section(x, z)
        for y in range(-6, -1):
            b.put(x, y, z, main)  # foundation: fills under a section where the ground dips
        for y in range(0, H + 1):
            if passage and y < 4:
                continue
            b.put(x, y, z, main if house else mat(x, y, z))
        if gal and not house:
            # a covered wooden gallery on the wall, loopholes between its posts (Rothenburg; the hoardings of the North)
            post, roof_st, roof_slab, _ = gal
            out = "north" if z == z0 else "south" if z == z1 else "west" if x == x0 else "east"
            along = "x" if z in (z0, z1) else "z"
            if round_shape():
                nx, nz = ring_normal(x, z)
                out = ("south" if nz > 0 else "north") if nz and not nx else ("east" if nx > 0 else "west") if nx else "south"
                along = "x" if nz and not nx else "z"
            if (x + z) % 3 == 0:
                b.put(x, H + 1, z, post, axis="y")
            b.put(x, H + 2, z, post, axis=along)
            b.put(x, H + 3, z, roof_st, facing=out, **ST)
        elif (x + z) % 2 == 0 and not house:
            if WM.get("merlon"):    # stepped, pointed merlons (Morocco) or white ones (Siam)
                b.put(x, H + 1, z, WM["merlon"])
                if WM.get("point"):
                    b.put(x, H + 2, z, wall_top, **POST)
            else:
                b.put(x, H + 1, z, wall_top, **POST)
        if not passage:
            b.put(x, -1, z, "cobblestone")
    # walkway behind the battlements
    inner = {(x, z0 + 1) for x in range(x0 + 1, x1)} | {(x, z1 - 1) for x in range(x0 + 1, x1) if abs(x - gx) > 3}
    inner |= {(x0 + 1, z) for z in range(z0 + 1, z1)} | {(x1 - 1, z) for z in range(z0 + 1, z1)}
    if round_shape():
        inner = {(x, z) for x, z in ring_inner() if not (z >= z1 - 2 and abs(x - gx) <= 3)}
    for x, z in (sorted(inner) if round_shape() else inner):
        ox = x0 if x == x0 + 1 else x1 if x == x1 - 1 else x
        oz = z0 if z == z0 + 1 else z1 if z == z1 - 1 else z
        if round_shape():
            ox, oz = next((x + dx, z + dz) for k in (1, 2) for dx, dz in ((0, k), (0, -k), (k, 0), (-k, 0), (k - 1, k - 1), (1 - k, k - 1))
                          if (x + dx, z + dz) in ring_set)
        b.anchor = section(ox, oz)
        b.put(x, H - 1, z, slab, type="top", waterlogged="false")
        if gal and not (oz == z1 and abs(ox - gx) <= 3):
            b.put(x, H + 3, z, gal[2], type="bottom", waterlogged="false")     # the gallery's roof over the walkway
    if level == 3:
        # stairs up to the walkway on both sides of the gate (the towers of the next level take their place)
        for i in range(H):
            for x, f in ((gx - 5 - i, "west"), (gx + 5 + i, "east")):
                b.anchor = section(x, z1)
                b.put(x, i, z1 - 2, stairs_of(main), facing=f, **ST)
                for y in range(0, i):
                    b.put(x, y, z1 - 2, main)
    else:
        for cx, cz in tower_spots(level):
            tx0 = max(x0 - 1, min(x1 - 3, cx - 2))
            tz0 = max(z0 - 1, min(z1 - 3, cz - 2))
            if cz == z1:
                tz0 = z1 - 2
            if round_shape():
                tx0, tz0 = cx - 2, cz - 2
            b.anchor = (tx0 + 2, tz0 + 2)
            dx, dz = inward(cx, cz)
            mx, mz = tx0 + 2, tz0 + 2
            # door at the ground, on the side that looks into the settlement
            face = (mx, tz0 if dz < 0 else tz0 + 4) if dz else (tx0 if dx < 0 else tx0 + 4, mz)
            # doors onto the walkway wherever it meets the tower
            doors = set()
            for x in range(tx0, tx0 + 5):
                for z in range(tz0, tz0 + 5):
                    corner = x in (tx0, tx0 + 4) and z in (tz0, tz0 + 4)
                    edge = x in (tx0, tx0 + 4) or z in (tz0, tz0 + 4)
                    if edge and not corner:
                        ox, oz = (x - 1 if x == tx0 else x + 1 if x == tx0 + 4 else x), (z - 1 if z == tz0 else z + 1 if z == tz0 + 4 else z)
                        if (ox, oz) in inner:
                            doors.add((x, z))
            # the ladder stands in a corner no door opens into, on the east or west wall
            lx = lz = side = None
            for cz_ in (tz0 + 1, tz0 + 3):
                for cx_, wx, f in ((tx0 + 1, tx0, "east"), (tx0 + 3, tx0 + 4, "west")):
                    if lx is None and (wx, cz_) not in doors and (cx_, tz0 if cz_ == tz0 + 1 else tz0 + 4) not in doors:
                        lx, lz, side = cx_, cz_, f
            for x in range(tx0, tx0 + 5):
                for z in range(tz0, tz0 + 5):
                    edge = x in (tx0, tx0 + 4) or z in (tz0, tz0 + 4)
                    for y in range(-6, 0):
                        b.put(x, y, z, main)  # tower foundation
                    for y in range(0, 9):
                        if edge and style == "highland" and y > 0:
                            corner = x in (tx0, tx0 + 4) and z in (tz0, tz0 + 4)
                            b.put(x, y, z, QUOIN[y % 2] if corner else pick(("calcite", "diorite", "calcite", "calcite"), x, y, z))
                        elif edge:
                            b.put(x, y, z, mat(x, y, z))
                        elif y in (0, H - 1) and (x, z) != (lx, lz):
                            b.put(x, y, z, main)
                        else:
                            b.put(x, y, z, "air")
                    b.put(x, 9, z, main if not edge else mat(x, 9, z))
                    if edge:
                        b.put(x, 10, z, mat(x, 10, z))
                        if (x + z) % 2 == 0:
                            b.put(x, 11, z, wall_top, **POST)
            b.put(lx, 0, lz, main)
            for y in range(1, 10):
                b.put(lx, y, lz, "ladder", facing=side, waterlogged="false")
            for y in (1, 2):
                b.put(face[0], y, face[1], "air")
            for x, z in doors:
                for y in (H, H + 1):
                    b.put(x, y, z, "air")
            # arrow slits on the other faces, the banner on the face that looks out
            out_face = (mx, tz0 + 4 if dz < 0 else tz0) if dz else (tx0 + 4 if dx < 0 else tx0, mz)
            for fx, fz in ((mx, tz0), (mx, tz0 + 4), (tx0, mz), (tx0 + 4, mz)):
                if (fx, fz) in doors or (fx, fz) == face:
                    continue
                if (fx, fz) == out_face:
                    ox, oz = fx + (fx == tx0 + 4) - (fx == tx0), fz + (fz == tz0 + 4) - (fz == tz0)
                    b.put(ox, 7, oz, "{color}_wall_banner", facing="east" if ox > fx else "west" if ox < fx else "south" if oz > fz else "north")
                else:
                    b.put(fx, 6, fz, "iron_bars", **(PANE_X if fz in (tz0, tz0 + 4) else PANE_Z))
            b.put(mx, 8, mz, "lantern", hanging="true", waterlogged="false")
            if style in TURRET_ROOF:        # a roof over the archers' platform in the region's way
                blk, st, rise, up, fin = TURRET_ROOF[style]
                fin = SIGNAL_FIRE                               # the signal fire crowns the roof in place of its finial
                if cz == z1 and abs(cx - gx) <= GATE_TOWER:     # beside the gatehouse's roof: no eave
                    pyramid_roof(b, tx0, tz0, 5, 12, blk, st, rise, up, fin)
                else:
                    pyramid_roof(b, tx0 - 1, tz0 - 1, 7, 12, blk, st, rise, up, fin)
            else:                           # an open platform: the fire stands on the parapet in place of a merlon
                fx, fz = outer_corner(cx, cz, tx0, tz0)
                if (fx + fz) % 2:
                    fx += 1 if fx == tx0 else -1
                b.put(fx, 11, fz, SIGNAL_FIRE[0], **SIGNAL_FIRE[1])
    if round_shape() and level >= 4:
        # on the round wall the gallery and the battlements stop two short of each tower (its steps would leave closed
        # pockets against the tower)
        for cx, cz in tower_spots(level):
            for x in range(cx - 4, cx + 5):
                for z in range(cz - 4, cz + 5):
                    if abs(x - cx) <= 2 and abs(z - cz) <= 2:
                        continue
                    if (x, z) in ring_set or (x, z) in inner:
                        for y in range(H + 1, H + 4):
                            b.b.pop((x, y, z), None)
    inner_ward_wall(b, style, level)
    b.anchor = None
    mark_plugs(b, plugs, 1)
    return b.b


# The inner ward (Kernburg, user 2026-11-29: laid out like a real castle): the lord's own part behind the keep, with
# his house, his plot, the garden, the library and the great hall's trophies, closed off by a wall of its own with two
# gates toward the town. It comes with the stone wall; on its north side lies the strip between the two walls (the
# Zwinger) with the tram.
INNER_WARD = (-78, 92, -112, -24)     # x0, x1, z0, z1 of the wall line
INNER_GATES = (-45, 59)               # middle of each gate in the south side, 5 wide
INNER_H = 4


def inner_ward_wall(b, style, level):
    WM = WALLMAT[style]
    main, alt, crack, top = WM["main"], WM["alt"], WM["crack"], WM["top"]
    POST = dict(up="true", north="none", south="none", east="none", west="none", waterlogged="false")
    x0, x1, z0, z1 = INNER_WARD

    def mat(x, y, z):
        h = (x * 73856093 ^ y * 19349663 ^ z * 83492791) % 20
        return alt if h < 3 else crack if h < 5 else main

    ring = [(x, z) for x in range(x0, x1 + 1) for z in (z0, z1)] + [(x, z) for z in range(z0 + 1, z1) for x in (x0, x1)]
    for x, z in ring:
        gate = z == z1 and min(abs(x - g) for g in INNER_GATES) <= 2
        post = z == z1 and min(abs(x - g) for g in INNER_GATES) == 3
        b.anchor = (min(x1, x0 + (x - x0) // 4 * 4 + 2), z) if z in (z0, z1) else (x, min(z1, z0 + (z - z0) // 4 * 4 + 2))
        for y in range(-4, -1):
            b.put(x, y, z, main)
        if not gate:
            b.put(x, -1, z, "cobblestone")
        lo = INNER_H - 1 if gate else 0               # a gate: open three high, the wall goes on over it
        for y in range(lo, INNER_H):
            b.put(x, y, z, main if gate or post else mat(x, y, z))
        if post:                                      # the gate's posts stand a block higher, a lantern on each
            b.put(x, INNER_H, z, main)
            b.put(x, INNER_H + 1, z, "lantern", hanging="false", waterlogged="false")
        elif (x + z) % 2 == 0:
            if WM.get("merlon"):
                b.put(x, INNER_H, z, WM["merlon"])
            else:
                b.put(x, INNER_H, z, top, **POST)
    if level >= 4:
        # the last wall level: a turret on each corner of the inner ward, its banner in the kingdom's colour
        for cx, cz in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):
            b.anchor = (cx, cz)
            for x in range(cx - 1, cx + 2):
                for z in range(cz - 1, cz + 2):
                    for y in range(-4, INNER_H + 3):
                        b.put(x, y, z, main if y < INNER_H + 2 else main)
                    if (x + z) % 2 == 0:
                        b.put(x, INNER_H + 3, z, top, **POST)
            b.put(cx, INNER_H + 3, cz, "{color}_banner", rotation="0")


# The lord's own plot (user, 2026-11-29): his to build on, in the inner ward north of the inner street. Bought and
# made bigger like an add-on; each level is only the garden wall around it (two blocks of the region's stone with a
# wall block on top, a wooden gate in the middle of the south side). The builders never touch what is inside.
LORD_PLOT = {1: (-4, -76, 11, -61), 2: (-8, -84, 15, -61), 3: (-12, -92, 19, -61), 4: (-20, -108, 27, -61)}
LORD_GATE = (3, 4)


def lord_ring(level):
    x0, z0, x1, z1 = LORD_PLOT[level]
    return [(x, z) for x in range(x0, x1 + 1) for z in (z0, z1)] + [(x, z) for z in range(z0 + 1, z1) for x in (x0, x1)]


def lord_pieces(level):
    """The ground a level of the lord's plot adds (x0, z0, x1, z1 rects): its job levels and clears only that, never
    what he already had."""
    x0, z0, x1, z1 = LORD_PLOT[level]
    if level == 1:
        return [(x0, z0, x1, z1)]
    a0, c0, a1, c1 = LORD_PLOT[level - 1]
    return [(x0, z0, a0 - 1, z1), (a1 + 1, z0, x1, z1), (a0, z0, a1, c0 - 1)]


def lord_plot(style, level):
    b = B()
    WM = WALLMAT[style]
    main, alt, top = WM["main"], WM["alt"], WM["top"]
    wood = STYLES[style]["wood"]
    POST = dict(up="true", north="none", south="none", east="none", west="none", waterlogged="false")
    x0, z0, x1, z1 = LORD_PLOT[level]
    ring = lord_ring(level)
    for x, z in ring:
        gate = z == z1 and x in LORD_GATE
        post = z == z1 and x in (LORD_GATE[0] - 1, LORD_GATE[1] + 1)
        b.put(x, -1, z, main)
        if gate:
            b.put(x, 0, z, wood + "_fence_gate", facing="south", in_wall="false", open="false", powered="false")
            b.put(x, 1, z, "air")
            b.put(x, 2, z, "air")
            continue
        h = (x * 73856093 ^ z * 83492791) % 7
        for y in (0, 1):
            b.put(x, y, z, alt if h == 0 else main)
        if post:
            b.put(x, 2, z, main)
            b.put(x, 3, z, "lantern", hanging="false", waterlogged="false")
        else:
            b.put(x, 2, z, top, **POST)
    # the smaller walls before it go: their cells are inside the plot now
    have = set(ring)
    for lv in range(1, level):
        for x, z in lord_ring(lv):
            if (x, z) not in have:
                for y in (0, 1, 2, 3):
                    b.put(x, y, z, "air")
                have.add((x, z))
    b.anchor = None
    return b.b


def town_hall(b, style, x0=1, z0=-1):
    """Town level: the first house becomes a town hall in the region's style (the shared hall shell, two storeys),
    with a double door and a clock tower over the entrance whose top follows the region: a slate spire, a shingle
    pyramid, a tiered roof with upturned corners, or merlons and a small dome in the desert. Inside: benches before
    the lectern, the council table upstairs."""
    W, D = 13, 10
    x1, z1 = x0 + W - 1, z0 + D - 1
    cx = x0 + W // 2
    stone = MAT[style]["stone"]
    peak = hall(b, style, x0, z0, x1, z1, 8, "s", kind="stone", base_h=3, windows_back=True)
    for x in range(x0 + 1, x1):                 # the upper floor
        for z in range(z0 + 1, z1):
            b.put(x, 4, z, "spruce_planks")
    # double door with a stone pier between the leaves, wide steps
    porch(b, cx, z1 + 1, "spruce", width=5)
    for x in (cx - 1, cx, cx + 1):
        if x != cx:
            b.put(x, 1, z1, "spruce_door", facing="south", half="lower", hinge="left" if x < cx else "right", open="false", powered="false")
            b.put(x, 2, z1, "spruce_door", facing="south", half="upper", hinge="left" if x < cx else "right", open="false", powered="false")
        else:
            b.put(x, 1, z1, stone)
            b.put(x, 2, z1, stone)
        b.put(x, 3, z1, "chiseled_sandstone" if style == "arid" else "chiseled_stone_bricks")
    # clock tower over the entrance, rising clear of the roof
    tx0, tz0 = cx - 1, z1 - 2
    T = max(peak + 3, 14)
    for y in range(9, T + 3):
        for x in range(tx0, tx0 + 3):
            for z in range(tz0, tz0 + 3):
                edge = x in (tx0, tx0 + 2) or z in (tz0, tz0 + 2)
                if not edge:
                    b.put(x, y, z, "air") if y > peak else None
                    continue
                belfry = y in (T + 1, T + 2) and (x == cx or z == tz0 + 1)
                b.put(x, y, z, "air" if belfry else stone if y <= T else MAT[style]["frame"] if "log" in MAT[style]["frame"] else stone,
                      **({"axis": "y"} if y > T and "log" in MAT[style]["frame"] and not belfry else {}))
    b.put(cx, T, tz0 + 1, "spruce_planks")
    b.put(cx, T + 3, tz0 + 1, stone)
    b.put(cx, T + 2, tz0 + 1, "bell", attachment="ceiling", facing="south", powered="false")
    for (fx, fz, f) in ((cx, tz0 + 3, "south"), (cx, tz0 - 1, "north"), (tx0 - 1, tz0 + 1, "west"), (tx0 + 3, tz0 + 1, "east")):
        b.put(fx, T - 2, fz, "{color}_wall_banner", facing=f)
    if style in TURRET_ROOF:
        blk, st, rise, up, fin = TURRET_ROOF[style]
        pyramid_roof(b, tx0 - 1, tz0 - 1, 5, T + 3, blk, st, rise, up, fin)
    else:                                       # merlons and a small dome
        for x in range(tx0, tx0 + 3):
            for z in range(tz0, tz0 + 3):
                b.put(x, T + 3, z, "smooth_sandstone")
                if (x + z) % 2 == 0 and (x in (tx0, tx0 + 2) or z in (tz0, tz0 + 2)):
                    b.put(x, T + 4, z, "sandstone_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
        b.put(cx, T + 4, tz0 + 1, "smooth_sandstone")
        b.put(cx, T + 5, tz0 + 1, "lightning_rod", facing="up", powered="false", waterlogged="false")
    # inside: benches before the lectern, chest, map table, the steward's bed, a ladder up
    for x in range(x0 + 2, x1 - 1):
        if x != cx:
            b.put(x, 1, z0 + 6, "spruce_stairs", facing="south", **ST)
    b.put(cx, 1, z0 + 3, "lectern", facing="south", has_book="false", powered="false")
    b.put(x0 + 1, 1, z0 + 1, "chest", facing="east", type="single", waterlogged="false")
    b.put(x1 - 1, 1, z0 + 1, "cartography_table")
    b.put(x0 + 1, 1, z1 - 1, "{color}_bed", facing="north", part="foot", occupied="false")
    b.put(x0 + 1, 1, z1 - 2, "{color}_bed", facing="north", part="head", occupied="false")
    for y in range(1, 5):
        b.put(x1 - 1, y, z1 - 1, "ladder", facing="west", waterlogged="false")
    for x in range(cx - 2, cx + 3):  # the council table upstairs
        b.put(x, 5, z0 + 3, "spruce_slab", type="top", waterlogged="false")
        b.put(x, 5, z0 + 2, "spruce_stairs", facing="south", **ST)
    b.put(cx, 7, z0 + 4, "lantern", hanging="true", waterlogged="false")
    b.put(x0 + 1, 5, z0 + 1, "bookshelf")
    b.put(x0 + 1, 6, z0 + 1, "bookshelf")
    b.put(x0 + 1, 5, z0 + 2, "chest", facing="east", type="single", waterlogged="false")
    for x in (x0 + 2, x1 - 2):
        b.put(x, 3, z0 + 4, "lantern", hanging="true", waterlogged="false")
    furnish(b, style, "guild", x0, z0, x1, z1)
    for p_, v in cellar(style, 1).items():      # where the cellar's door hood meets the front, use its blocks
        if 2 <= p_[0] <= 4 and p_[2] in (z1, z1 + 1) and p_[1] >= 0:
            b.b[p_] = v
    for x in range(2, 5):
        for y in range(0, 4):
            if (x, y, z1 + 1) in b.b and (x, y, z1 + 1) not in cellar(style, 1):
                del b.b[(x, y, z1 + 1)]


def hsh(x, y, z):
    return (x * 73856093 ^ y * 19349663 ^ z * 83492791) & 0x7FFFFFFF


def pick(seq, x, y, z):
    return seq[hsh(x, y, z) % len(seq)]


# What the bigger buildings of each style are made of. "base" is the foundation course, "stone" the masonry of
# stone ground floors, "plaster" the fill between the timbers; lists are mixed block by block so no wall is one flat texture.
KIT = {
    "temperate": dict(base=("cobblestone", "cobblestone", "mossy_cobblestone", "stone_bricks"),
                      stone=("stone_bricks", "stone_bricks", "stone_bricks", "cobblestone", "mossy_stone_bricks", "andesite"),
                      plaster=("calcite",), plank="spruce_planks", door="spruce_door", shutter="spruce_trapdoor",
                      bush="flowering_azalea_leaves", flat=False, chimney="bricks"),
    "frozen": dict(base=("cobblestone", "cobblestone", "mossy_cobblestone"),
                   stone=("cobblestone", "cobblestone", "stone", "mossy_cobblestone", "andesite"),
                   plaster=("spruce_planks",), plank="spruce_planks", door="spruce_door", shutter="spruce_trapdoor",
                   bush=None, flat=False, chimney="cobblestone", logwall="spruce_log", ridge="dark_oak_slab"),
    "arid": dict(base=("cut_sandstone", "cut_sandstone", "sandstone"),
                 stone=("sandstone", "sandstone", "cut_sandstone", "smooth_sandstone"),
                 plaster=("smooth_sandstone",), plank="acacia_planks", door="acacia_door", shutter="acacia_trapdoor",
                 bush=None, flat=True, chimney="sandstone", post="cut_sandstone"),  # stone piers, timber only for the roof beams
    "highland": dict(base=("cobblestone", "mossy_cobblestone", "andesite"),
                     stone=("stone_bricks", "stone_bricks", "cobblestone", "andesite", "cracked_stone_bricks"),
                     plaster=("cobblestone", "cobblestone", "andesite", "stone"), plank="spruce_planks", door="spruce_door",
                     shutter="spruce_trapdoor", bush=None, flat=False, chimney="cobblestone"),
    "wild": dict(base=("mossy_cobblestone", "mossy_cobblestone", "cobblestone"),
                 stone=("mossy_cobblestone", "cobblestone", "mossy_stone_bricks", "cobblestone"),
                 plaster=("bamboo_planks",), plank="jungle_planks", door="jungle_door", shutter="jungle_trapdoor",
                 bush="azalea_leaves", flat=False, chimney="mud_bricks"),
}
NETHER_KIT = dict(base=("blackstone", "blackstone", "polished_blackstone_bricks"),
                  stone=("nether_bricks", "nether_bricks", "cracked_nether_bricks"), plaster=("nether_bricks",),
                  plank="blackstone", door="crimson_door", shutter="crimson_trapdoor", bush=None, flat=False, chimney="nether_bricks")
PANE_X = dict(north="false", south="false", east="true", west="true", waterlogged="false")
PANE_Z = dict(north="true", south="true", east="false", west="false", waterlogged="false")


def posts_along(lo, hi, door=None):
    """Timber posts of a wall from lo to hi: the corners, a pair framing the door, and one in every span of five or more."""
    posts = [lo, hi]
    if door is not None and door - 1 > lo and door + 1 < hi:
        posts += [door - 1, door + 1]
    elif (hi - lo) % 2 == 0:
        posts.append((lo + hi) // 2)
    posts = sorted(set(posts))
    out = set(posts)
    for a, c in zip(posts, posts[1:]):
        if c - a - 1 >= 5:
            out.add((a + c) // 2)
    return sorted(out)


def window_cells(posts, skip=None):
    """The window cells of each bay between posts: one in a narrow bay, the middle two of a wide one."""
    cells = []
    for a, c in zip(posts, posts[1:]):
        bay = [v for v in range(a + 1, c)]
        if not bay or skip is not None and skip in bay:
            continue
        n = len(bay)
        cells.append(bay if n <= 2 else bay[n // 2 - (0 if n % 2 else 1): n // 2 + 1])
    return cells


# The halls built into each template, so the mod knows a building's real front door (user, 2026-12-14: teleports
# landed at the tavern's back door): the template's blocks -> (those blocks, [(area, x0, z0, x1, z1, door side)]).
# The blocks are kept with their entry, so a dict that is gone can't hand its id to another one.
HALL_DOORS = {}


def note_hall(b, x0, z0, x1, z1, door):
    entry = HALL_DOORS.setdefault(id(b.b), (b.b, []))
    if entry[0] is b.b:
        entry[1].append(((x1 - x0) * (z1 - z0), x0, z0, x1, z1, door))


# the main track's templates from the first tent to the citadel
MAIN_ORDER = ("tent_1", "tent_2", "tent_3", "hamlet_1", "hamlet_2", "hamlet_3", "village_1", "town_1", "castle_1", "castle_2", "citadel_1")


# Thin things that don't make a building's outline as seen from above
NOT_OUTLINE = ("fence", "lantern", "torch", "sign", "banner", "flower", "carpet", "trapdoor", "button", "pressure_plate", "rail",
               "chain", "bell", "candle", "pot", "_wall", "leaves", "grass", "fern", "bush", "sapling", "door", "pane", "bars",
               "ladder", "vine", "head", "skull", "campfire", "scaffold", "lever", "air", "tripwire", "rod", "web")


def front_and_outline(style, name, blocks, before=None):
    """Where the building is entered and what it covers, in this file's frame: ([door x, z, outward x, z] or None,
    [x0, z0, x1, z1] or None). The door is the biggest hall's (the street door every hall has); without a hall, the
    door whose outside is open sky, nearest the heart. The outline is what stands from 3 blocks up (walls and roof,
    not the steps, paths and fences around it); a yard or field whose outline covers under 40% of its plot keeps the
    plot. For the main track only the keep counts (north of the square, as in write_layout), not the town around it.
    {before}: the front of the level below; while its door is still there, it stays the front (the inn's third level
    puts an oriel over its street door, which must not make the back door the way in)."""
    main = track_of(name) == "main"
    houses = HOUSE_RECTS.get(style, []) if main else []

    def house(x, z):
        return (main and z >= HEART[2] - 2) or any(r[0] <= x <= r[2] and r[1] <= z <= r[3] for r in houses)
    front = None
    entry = HALL_DOORS.get(id(blocks))
    halls = [h for h in entry[1] if not house((h[1] + h[3]) // 2, (h[2] + h[4]) // 2)] if entry and entry[0] is blocks else []
    if before and any(n.endswith("_door") and not n.endswith("trapdoor") and x == before[0] and z == before[1]
                      for (x, y, z), (n, p) in blocks.items()):
        front = before
    elif halls:
        _, x0, z0, x1, z1, door = max(halls)
        front = [(x0 + x1) // 2, z0 if door == "n" else z1, 0, -1 if door == "n" else 1]
    else:
        best = None
        for (x, y, z), (n, p) in blocks.items():
            if not n.endswith("_door") or n.endswith("trapdoor") or p.get("half") != "lower" or house(x, z):
                continue
            ax = (0, 1) if p.get("facing") in ("north", "south") else (1, 0)
            for sign in (1, -1):
                ox, oz = ax[0] * sign, ax[1] * sign
                tx, tz = x + 2 * ox, z + 2 * oz
                if all(any(blocks.get((x + k * ox, yy, z + k * oz), ("minecraft:air",))[0] != "minecraft:air" for yy in range(y + 2, y + 16))
                       for k in range(2, 6)):
                    continue  # a roof over every step out: the inside (eaves or a porch only cover the first steps)
                d = (tx - HEART[0]) ** 2 + (tz - HEART[2]) ** 2
                if best is None or d < best[0]:
                    best = (d, [x, z, ox, oz])
        front = best[1] if best else None
    xs, zs, cells = [], [], []
    for (x, y, z), (n, p) in blocks.items():
        if y >= 0 and n != "minecraft:air" and not house(x, z):
            cells.append((x, z))
        if y < 3 or any(d in n for d in NOT_OUTLINE) or house(x, z):
            continue
        xs.append(x)
        zs.append(z)
    outline = None
    if xs and cells:
        o = [min(xs), min(zs), max(xs), max(zs)]
        plot = (max(c[0] for c in cells) - min(c[0] for c in cells) + 1) * (max(c[1] for c in cells) - min(c[1] for c in cells) + 1)
        if (o[2] - o[0] + 1) * (o[3] - o[1] + 1) >= 0.4 * plot:
            outline = o
    return front, outline


def hall_basic(b, style, x0, z0, x1, z1, h, door, kind="timber", floor=None, base_h=None, chimney=None, windows_back=True):
    """A building of the village in its style, used for every workshop, shop and hall: a stone foundation, timber
    posts with fill between them (kind 'timber') or a masonry ground floor (kind 'stone'), windows in every bay with
    shutters on the door side, a door with steps, and a roof with eaves on all sides (flat with a parapet in the
    desert). With base_h the building has two storeys: the upper floor's beams lie at base_h + 1.
    The roof reaches one block past the walls on every side, nothing else does."""
    note_hall(b, x0, z0, x1, z1, door)
    nether = kind == "nether"
    k = NETHER_KIT if nether else KIT[style]
    m = MAT[style]
    frame = "red_nether_bricks" if nether else k.get("post", m["frame"])
    roof, roof_slab = ("nether_brick_stairs", "nether_brick_slab") if nether else (m["roof"], k.get("ridge", m["roof_slab"]))
    log = "log" in frame
    cx = (x0 + x1) // 2
    dz = z0 if door == "n" else z1
    out = -1 if door == "n" else 1
    facing = "north" if door == "n" else "south"
    stone_kind = kind in ("stone", "nether")

    def beam(x, y, z, axis):
        b.put(x, y, z, frame, **({"axis": axis} if log else {}))

    def fill(x, y, z, along):
        upper = base_h is not None and y > base_h
        if stone_kind and not upper:
            b.put(x, y, z, pick(k["stone"], x, y, z))
        elif k.get("logwall") and not upper and not stone_kind:
            b.put(x, y, z, k["logwall"], axis=along)
        else:
            b.put(x, y, z, pick(k["plaster"], x, y, z))

    px = posts_along(x0, x1, cx)
    pz = posts_along(z0, z1)
    rows = [2, 3] if (base_h or h) >= 5 else [2]
    if base_h is not None:
        rows += [base_h + 3]
    plates = {h} | ({base_h + 1} if base_h is not None else set())
    if k["flat"]:
        plates = {base_h + 1} if base_h is not None else set()
    # foundation and floor
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            b.put(x, 0, z, pick(k["base"], x, 0, z) if edge else (floor or k["plank"]))
    # walls
    for y in range(1, h + 1):
        for x in range(x0, x1 + 1):
            for z in (z0, z1):
                if x in px:
                    beam(x, y, z, "y")
                elif y in plates:
                    beam(x, y, z, "x")
                else:
                    fill(x, y, z, "x")
        for z in range(z0 + 1, z1):
            for x in (x0, x1):
                if z in pz:
                    beam(x, y, z, "y")
                elif y in plates:
                    beam(x, y, z, "z")
                else:
                    fill(x, y, z, "z")
    # windows
    front = window_cells(px, cx)
    for z in (z0, z1):
        if z != dz and not windows_back:
            continue
        for group in front:
            for x in group:
                for y in rows:
                    b.put(x, y, z, "glass_pane", **PANE_X)
            if z == dz:
                for y in [2] + ([base_h + 3] if base_h is not None else []):
                    for x in (group[0] - 1, group[-1] + 1):
                        if x != cx and x0 <= x <= x1:
                            b.put(x, y, z + out, k["shutter"], facing=facing, half="bottom", open="true", powered="false", waterlogged="false")
                if k["bush"]:
                    for x in group:
                        b.put(x, 0, z + out, k["bush"], distance="7", persistent="true", waterlogged="false")
    for x in (x0, x1):
        for group in window_cells(pz):
            for z in group:
                for y in rows:
                    b.put(x, y, z, "glass_pane", **PANE_Z)
    # door, steps and a lantern beside it
    porch(b, cx, dz + out, k["plank"].replace("_planks", "") if not nether else "blackstone", facing="south" if door == "n" else "north")
    for half, y in (("lower", 1), ("upper", 2)):
        b.put(cx, y, dz, k["door"], facing=facing, half=half, hinge="left", open="false", powered="false")
    if h >= 4 and 3 not in plates:
        beam(cx, 3, dz, "x")
    # roof
    depth = z1 - z0 + 1
    if k["flat"]:
        top = h + 1
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                edge = x in (x0, x1) or z in (z0, z1)
                if not edge:
                    b.put(x, top, z, "smooth_sandstone")
                elif (x + z) % 2 == 0 or (x in (x0, x1) and z in (z0, z1)):
                    b.put(x, top, z, "cut_sandstone")
                    b.put(x, top + 1, z, "sandstone_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
                else:
                    b.put(x, top, z, "cut_sandstone")
        for x in px[1:-1]:  # roof beams poke out of the long walls
            for z, o in ((z0, -1), (z1, 1)):
                b.put(x, h, z + o, m["frame"], axis="z")
        for x in (cx - 1, cx, cx + 1):  # awning over the door
            b.put(x, 3, dz + out, m["frame"].replace("stripped_", "").replace("_log", "_slab"), type="top", waterlogged="false")
        peak = top
    else:
        half = depth // 2 + 1
        for x in range(x0 - 1, x1 + 2):
            for i in range(half):
                b.put(x, h + i, z0 - 1 + i, roof, facing="south", **ST)
                b.put(x, h + i, z1 + 1 - i, roof, facing="north", **ST)
            if depth % 2 == 1:
                b.put(x, h + half - 1, z0 - 1 + half, roof_slab, type="bottom", waterlogged="false")
        mid = (z0 + z1) // 2
        for xx in (x0, x1):
            for i in range(1, half - (depth % 2)):
                for z in range(z0 + i, z1 - i + 1):
                    if depth % 2 == 1 and z == mid:
                        beam(xx, h + i, z, "y")
                    else:
                        b.put(xx, h + i, z, pick(k["plaster"], xx, h + i, z))
            if half >= 5 and depth % 2 == 1:
                b.put(xx, h + 2, mid, "glass_pane", **PANE_Z)
        # tie beams across the hall at every post: the lanterns hang on them
        for x in px[1:-1]:
            for z in range(z0 + 1, z1):
                beam(x, h, z, "z")
        peak = h + half - 1
    if chimney:
        chx, chz = chimney
        for y in range(1, peak + 2):
            b.put(chx, y, chz, k["chimney"])
        b.put(chx, peak + 2, chz, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    return peak


HALL = {
    # how each region dresses the shared hall shell (see hall)
    "temperate": dict(post="stripped_dark_oak_log", brace="dark_oak_stairs", infill=("calcite",), rises=(1, 1, 2, 1, 2, 1, 2, 1, 2, 1),
                      roof=("bricks", "brick_stairs", "brick_slab"), shutter="spruce_trapdoor", sign="spruce_hanging_sign"),
    "frozen": dict(post="stripped_dark_oak_log", infill=("stripped_spruce_log",), rises=(1,) * 9,
                   roof=("spruce_planks", "spruce_stairs", "dark_oak_slab"), shutter="dark_oak_trapdoor", sign="spruce_hanging_sign"),
    "arid": dict(rises=None, shutter="acacia_trapdoor", sign="acacia_hanging_sign"),
    "highland": dict(infill=("calcite", "diorite", "calcite", "calcite"), rises=(1, 1, 2, 1, 2, 1, 2, 1, 2, 1),
                     roof=("deepslate_tiles", "deepslate_tile_stairs", "deepslate_tile_slab"), shutter="spruce_trapdoor",
                     sign="dark_oak_hanging_sign"),
    "wild": dict(post="stripped_jungle_log", infill=("bamboo_mosaic", "bamboo_planks", "bamboo_mosaic"), rises=(1, 1, 1, 2, 2, 2, 2, 2),
                 roof=("spruce_planks", "spruce_stairs", "spruce_slab"), shutter="bamboo_trapdoor", sign="bamboo_hanging_sign"),
}
ZELLIGE = ("cyan_glazed_terracotta", "light_blue_glazed_terracotta", "white_glazed_terracotta", "blue_glazed_terracotta")
QUOIN = ("stone_bricks", "polished_andesite")


def hall(b, style, x0, z0, x1, z1, h, door, kind="timber", floor=None, base_h=None, chimney=None, windows_back=True, sign=True):
    """A building of the village in its region's style, used for every workshop, shop and hall. Same footprint, door,
    storeys and tie beams in every region; the shell follows the region's tradition:
    - temperate: German half-timbering (dark frame, white infill, 'Mann' braces at the corners, window boxes, framed
      gables, steep tiled roof); stone buildings get a masonry ground floor under a framed upper storey.
    - frozen: Norwegian log walls crossing at the corners, upright-board upper storey and gables, a shingle roof with
      dark bargeboards crossing over the ridge.
    - arid: Moorish limewashed walls with a zellige dado and frieze, carved lattice windows under pointed arches, a
      horseshoe door in a tile frame, a flat roof behind merlons.
    - highland: Scottish harled walls with stone quoins and window margins, a door with a keystone, crow-stepped gables
      and a steep slate roof.
    - wild: Southeast Asian frame of jungle posts with woven bamboo, a red carved band, bamboo blinds, a flared roof
      with carved gables and upturned ridge ends.
    With base_h the building has two storeys: the upper floor's beams lie at base_h + 1. The roof reaches one block
    past the walls on every side (crossing log ends of the frozen walls too), the door's steps, shutters and sign stand
    in front of the door wall. Returns the height of the roof's top."""
    if kind == "nether":
        return hall_basic(b, style, x0, z0, x1, z1, h, door, kind, floor, base_h, chimney, windows_back)
    note_hall(b, x0, z0, x1, z1, door)
    k, m, R = KIT[style], MAT[style], HALL[style]
    cx = (x0 + x1) // 2
    dz = z0 if door == "n" else z1
    out = -1 if door == "n" else 1
    facing = "north" if door == "n" else "south"
    stone_kind = kind == "stone"
    frame = R.get("post", m["frame"])
    log = "log" in frame
    px = posts_along(x0, x1, cx)
    pz = posts_along(z0, z1)
    rows = [2, 3] if (base_h or h) >= 5 else [2]
    if base_h is not None:
        rows += [base_h + 3]
    plates = {h} | ({base_h + 1} if base_h is not None else set())
    storeys = [(1, base_h if base_h is not None else h)] + ([(base_h + 2, h)] if base_h is not None else [])

    def beam(x, y, z, axis):
        b.put(x, y, z, frame, **({"axis": axis} if log else {}))

    def upper(y):
        return base_h is not None and y > base_h

    def tile(x, y, z):
        b.put(x, y, z, pick(ZELLIGE, x, y, z), facing=pick(("north", "east", "south", "west"), z, x, y))

    # foundation and floor
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            b.put(x, 0, z, pick(k["base"], x, 0, z) if edge else (floor or k["plank"]))
    # walls
    cells = [(x, z, "x", x, px) for x in range(x0, x1 + 1) for z in (z0, z1)] + \
            [(x, z, "z", z, pz) for z in range(z0 + 1, z1) for x in (x0, x1)]
    for (x, z, along, u, posts) in cells:
        corner = x in (x0, x1) and z in (z0, z1)
        for y in range(1, h + 1):
            masonry = stone_kind and not upper(y)
            if style == "arid":
                if y == 1:
                    tile(x, y, z)
                else:
                    b.put(x, y, z, pick(("smooth_sandstone", "smooth_sandstone", "smooth_sandstone", "sandstone"), x, y, z))
            elif style == "highland":
                if corner:
                    b.put(x, y, z, QUOIN[y % 2])
                elif base_h is not None and y == base_h + 1:
                    b.put(x, y, z, "stone_bricks")             # a string course between the storeys
                elif masonry:
                    b.put(x, y, z, pick(("cobblestone", "andesite", "stone", "cobblestone", "tuff"), x, y, z))
                else:
                    b.put(x, y, z, pick(R["infill"], x, y, z))
            elif style == "frozen" and not upper(y) and not masonry:
                ax = along if not corner else ("x" if y % 2 else "z")
                b.put(x, y, z, "spruce_log" if y % 2 else "stripped_spruce_log", axis=ax)
            elif masonry and style != "wild":
                b.put(x, y, z, QUOIN[y % 2] if corner else pick(k["stone"], x, y, z))
            elif u in posts:
                beam(x, y, z, "y")
            elif y in plates:
                beam(x, y, z, along)
            elif style == "frozen":
                b.put(x, y, z, "stripped_spruce_log", axis="y")   # upright boards
            elif style == "wild" and masonry:
                b.put(x, y, z, pick(k["stone"], x, y, z))
            elif style == "wild" and y + 1 in plates:
                b.put(x, y, z, "mangrove_planks")                  # the red carved band under the plate
            else:
                b.put(x, y, z, pick(R["infill"], x, y, z))
    if style == "frozen":                   # log ends crossing at the corners
        for y in range(1, (base_h or h) + 1):
            if stone_kind:
                break
            for x, z in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):
                if y % 2:
                    b.put(x + (-1 if x == x0 else 1), y, z, "spruce_log", axis="x")
                else:
                    b.put(x, y, z + (-1 if z == z0 else 1), "stripped_spruce_log", axis="z")
    if style == "temperate":                # the 'Mann' braces beside the corner posts, in each framed storey
        for (lo, hi) in storeys:
            if stone_kind and lo == 1:
                continue
            for (x, z, along, u, posts) in cells:
                lo_dir, hi_dir = ("west", "east") if along == "x" else ("north", "south")
                ends = {posts[0] + 1: lo_dir, posts[-1] - 1: hi_dir}
                if u in ends and u not in posts and (x, z) != (cx, dz):
                    b.put(x, hi - 1, z, R["brace"], facing=ends[u], half="top", shape="straight", waterlogged="false")
                    b.put(x, lo, z, R["brace"], facing=ends[u], **ST)
    # windows
    groups_x = window_cells(px, cx)
    groups_z = window_cells(pz)
    sides = [(z, "x", g) for z in (z0, z1) if z == dz or windows_back for g in groups_x] + \
            [(x, "z", g) for x in (x0, x1) for g in groups_z]
    for (w, along, group) in sides:
        pane = PANE_X if along == "x" else PANE_Z
        for v in group:
            x, z = (v, w) if along == "x" else (w, v)
            outward = ("south" if z == z1 else "north") if along == "x" else ("east" if x == x1 else "west")
            for y in rows:
                if style == "arid":
                    b.put(x, y, z, "acacia_trapdoor", facing=outward, half="bottom", open="true", powered="false", waterlogged="false")
                elif style == "frozen" and y == 3:
                    continue                                   # small windows in the log walls
                else:
                    b.put(x, y, z, "glass_pane", **pane)
            if style == "arid" and along == "x" and w == dz and max(rows) + 1 <= h:     # pointed arches on the street side
                b.put(x, max(rows) + 1, z, "smooth_sandstone_stairs", facing=outward, half="top", shape="straight", waterlogged="false")
            if style == "highland":                            # stone margins: sill and lintel
                for y in (min(rows) - 1, max(rows) + 1):
                    if y <= h:
                        b.put(x, y, z, "polished_andesite")
            if style == "wild":
                b.put(x, max(rows), z, R["shutter"], facing=outward, half="top", open="true", powered="false", waterlogged="false")
        if along == "x" and w == dz:
            if style in ("temperate", "frozen", "highland"):
                for y in [2] + ([base_h + 3] if base_h is not None else []):
                    for x in (group[0] - 1, group[-1] + 1):
                        if x != cx and x0 <= x <= x1:
                            b.put(x, y, dz + out, R["shutter"], facing=facing, half="bottom", open="true", powered="false", waterlogged="false")
            if style == "temperate":                           # window boxes
                for x in group:
                    b.put(x, 1, dz + out, "spruce_trapdoor", facing=facing, half="top", open="false", powered="false", waterlogged="false")
                    b.put(x, 2, dz + out, pick(("potted_red_tulip", "potted_poppy", "potted_cornflower", "potted_azure_bluet"), x, 0, z0))
            if k["bush"] and style == "wild":
                for x in group:
                    b.put(x, 0, dz + out, k["bush"], distance="7", persistent="true", waterlogged="false")
            if style == "temperate":
                for x in group:
                    b.put(x, 0, dz + out, "flowering_azalea_leaves", distance="7", persistent="true", waterlogged="false")
    # door, steps; its frame in the region's way
    porch(b, cx, dz + out, k["plank"].replace("_planks", ""), facing="south" if door == "n" else "north")
    for half_, y in (("lower", 1), ("upper", 2)):
        b.put(cx, y, dz, k["door"], facing=facing, half=half_, hinge="left", open="false", powered="false")
    if style == "arid":
        for x in (cx - 1, cx + 1):
            tile(x, 1, dz)
            tile(x, 2, dz)
        if h >= 4:
            b.put(cx - 1, 3, dz, "smooth_sandstone_stairs", facing="east", half="top", shape="straight", waterlogged="false")
            b.put(cx + 1, 3, dz, "smooth_sandstone_stairs", facing="west", half="top", shape="straight", waterlogged="false")
            b.put(cx, 3, dz, "chiseled_sandstone")
    elif style == "highland":
        for x in (cx - 1, cx + 1):
            for y in (1, 2, 3):
                b.put(x, y, dz, "polished_andesite")
        b.put(cx, 3, dz, "chiseled_stone_bricks")
    elif style == "frozen":
        for x in (cx - 1, cx + 1):
            for y in (1, 2):
                b.put(x, y, dz, "stripped_dark_oak_log", axis="y")
        b.put(cx, 3, dz, "dark_oak_log", axis="x")
    elif h >= 4 and 3 not in plates:
        beam(cx, 3, dz, "x")
    # roof
    if k["flat"]:
        top = h + 1
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                edge = x in (x0, x1) or z in (z0, z1)
                if not edge:
                    b.put(x, top, z, "smooth_sandstone")
                elif (x + z) % 2 == 0 or (x in (x0, x1) and z in (z0, z1)):
                    b.put(x, top, z, "cut_sandstone")
                    b.put(x, top + 1, z, "sandstone_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
                else:
                    b.put(x, top, z, "cut_sandstone")
        for x in range(x0, x1 + 1):             # a zellige frieze under the parapet on the door side
            if abs(x - cx) > 1:
                tile(x, h, dz)
        for x in px[1:-1]:  # roof beams poke out of the long walls
            for z, o in ((z0, -1), (z1, 1)):
                b.put(x, h, z + o, m["frame"], axis="z")
        for x in (cx - 1, cx, cx + 1):  # awning over the door
            b.put(x, 3, dz + out, m["frame"].replace("stripped_", "").replace("_log", "_slab"), type="top", waterlogged="false")
        for x in (cx - 2, cx + 2):
            b.put(x, 0, dz + out, "decorated_pot", facing=facing, cracked="false", waterlogged="false")
        return top
    blk, st, cap = R["roof"]
    xl, xr = (x0 + 1, x1 - 1) if style == "highland" else (x0 - 1, x1 + 1)
    if style == "frozen":                       # shingles: rows alternate spruce and dark oak
        bf = lambda x, y, z, i: "dark_oak_planks" if i % 2 else "spruce_planks"
        sf = lambda x, y, z, i: "dark_oak_stairs" if i % 2 else "spruce_stairs"
    else:
        bf = lambda x, y, z, i: blk
        sf = lambda x, y, z, i: st
    rises = R["rises"]
    if rises[2] == 2 and (z1 - z0 + 3) // 2 >= 6:     # deep halls: steep only at the eaves, or the roof towers over the walls
        rises = (1, 1, 2) + (1,) * 8
    top, low, zc, ridge = gable_roof(b, xl, xr, z1 + 1, z0 - 1, h, rises, bf, sf, cap)
    peak = ridge
    # small dormer windows in the roof over the street side's windows (not in Norway or Scotland: their roofs stay whole)
    if style in ("temperate", "wild") and x1 - x0 >= 8:
        for g in groups_x:
            x = g[len(g) // 2]
            if abs(x - cx) > 2 and xl < x - 1 and x + 1 < xr:
                cheek = {"temperate": "calcite", "frozen": "stripped_spruce_log", "highland": "calcite", "wild": "bamboo_mosaic"}[style]
                for z in (dz, dz - out):                        # the dormer's room in the roof
                    for y in (h + 1, h + 2):
                        b.put(x, y, z, "air")
                for y in (h + 1, h + 2):                        # its front: two cheeks and a window
                    for xx in (x - 1, x + 1):
                        b.put(xx, y, dz, cheek, **({"axis": "y"} if "log" in cheek else {}))
                    b.put(x, y, dz, "glass_pane", **PANE_X)
                for z in (dz, dz - out):                        # its own little gable roof (none over the eave: nothing to hide under)
                    b.put(x - 1, h + 3, z, st, facing="east", **ST)
                    b.put(x + 1, h + 3, z, st, facing="west", **ST)
                    b.put(x, h + 3, z, blk)
                    b.put(x, h + 4, z, cap, type="bottom", waterlogged="false")
    # gables
    for xx in (x0, x1):
        for z in range(z0, z1 + 1):
            if style == "highland":             # crow steps, each capped, above the roof
                for y in range(h + 1, top[z] + 2):
                    if z == zc and y in (h + 2, h + 3):
                        b.put(xx, y, z, "glass_pane", **PANE_Z)
                    else:
                        b.put(xx, y, z, QUOIN[y % 2] if z in (z0, z1) else pick(R["infill"], xx, y, z))
                b.put(xx, top[z] + 2, z, "stone_brick_slab", type="bottom", waterlogged="false")
                continue
            for y in range(h + 1, low[z]):
                if style == "temperate":
                    if z == zc or y == h + 1:
                        beam(xx, y, z, "y" if z == zc else "z")
                    elif abs(z - zc) == 1 and y in (h + 2, h + 3) and low[zc] > h + 4:
                        b.put(xx, y, z, "glass_pane", **PANE_Z)
                    else:
                        b.put(xx, y, z, pick(R["infill"], xx, y, z))
                elif style == "frozen":
                    b.put(xx, y, z, "glass_pane", **PANE_Z) if z == zc and y == h + 2 else b.put(xx, y, z, "stripped_spruce_log", axis="y")
                else:   # wild: carved boards
                    b.put(xx, y, z, "mangrove_planks" if (y - z) % 3 == 0 else "dark_oak_planks" if z != zc else "stripped_jungle_log",
                          **({"axis": "y"} if z == zc and (y - z) % 3 else {}))
    if style == "highland":
        peak = max(top.values()) + 2
    if style == "frozen":                       # dark bargeboards, crossing over the ridge
        for xv in (x0 - 1, x1 + 1):
            for z, y in top.items():
                if z != zc:
                    b.put(xv, y, z, "dark_oak_stairs", facing="north" if z > zc else "south", **ST)
            for d in (-1, 1):
                b.put(xv, ridge, zc + d, "dark_oak_planks")
                b.put(xv, ridge + 1, zc + 2 * d, "dark_oak_stairs", facing="north" if d > 0 else "south", **ST)
        peak = ridge + 1
    if style == "wild":                         # the ridge turns up at both ends
        b.put(x0 - 1, ridge, zc, "spruce_stairs", facing="west", **ST)
        b.put(x1 + 1, ridge, zc, "spruce_stairs", facing="east", **ST)
    # tie beams across the hall at every post: the lanterns hang on them
    for x in px[1:-1]:
        for z in range(z0 + 1, z1):
            beam(x, h, z, "z") if style != "highland" else b.put(x, h, z, "dark_oak_log", axis="z")
    if style != "arid":                         # a lantern under the eave by the door; a shop's sign hangs there too
        b.put(cx - 2, h - 1, dz + out, "lantern", hanging="true", waterlogged="false")
        if sign:
            b.put(cx + 2, h - 1, dz + out, R["sign"], rotation="4", attached="false", waterlogged="false")
        else:
            b.put(cx + 2, h - 1, dz + out, "lantern", hanging="true", waterlogged="false")
    if chimney:
        chx, chz = chimney
        for y in range(1, peak + 2):
            b.put(chx, y, chz, k["chimney"])
        b.put(chx, peak + 2, chz, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    return peak


SHELF_WOOD = {"temperate": "spruce", "frozen": "spruce", "arid": "acacia", "highland": "dark_oak", "wild": "jungle"}
RUG = {"temperate": ("brown_carpet", "red_carpet"), "frozen": ("white_carpet", "light_gray_carpet"), "arid": ("red_carpet", "orange_carpet"),
       "highland": ("green_carpet", "red_carpet"), "wild": ("lime_carpet", "yellow_carpet")}
TRADE_DECOR = {
    # what stands in the corners of each trade's room (blocks without properties take their defaults)
    "market": ("barrel", "hay_block", "decorated_pot", "barrel"),
    "cartographer": ("chiseled_bookshelf", "bookshelf", "barrel", "decorated_pot"),
    "music": ("note_block", "bookshelf", "barrel", "note_block"),
    "workshop": ("copper_golem_statue", "copper_chest", "copper_bulb", "copper_grate"),
    "armorer": ("grindstone", "barrel", "anvil", "barrel"),
    "tannery": ("hay_block", "composter", "barrel", "barrel"),
    "bakery": ("barrel", "hay_block", "barrel", "barrel"),
    "weaver": ("white_wool", "barrel", "light_gray_wool", "barrel"),
    "dyehouse": ("barrel", "cauldron", "barrel", "decorated_pot"),
    "carpenter": ("barrel", "barrel", "stripped_spruce_log", "barrel"),
    "sawmill": ("barrel", "stripped_oak_log", "barrel", "barrel"),
    "smelter": ("coal_block", "barrel", "barrel", "coal_block"),
    "saddler": ("hay_block", "barrel", "barrel", "hay_block"),
    "herbs": ("composter", "barrel", "decorated_pot", "barrel"),
    "archaeology": ("decorated_pot", "suspicious_gravel", "decorated_pot", "barrel"),
    "mine": ("barrel", "barrel", "iron_ore", "coal_ore"),
    "nether": ("gilded_blackstone", "barrel", "crying_obsidian", "barrel"),
    "library": ("chiseled_bookshelf", "bookshelf", "barrel", "chiseled_bookshelf"),
    "brewery": ("barrel", "decorated_pot", "barrel", "hay_block"),
    "barracks": ("barrel", "barrel", "grindstone", "barrel"),
    "guild": ("barrel", "bookshelf", "barrel", "decorated_pot"),
}
OPEN = ("pane", "trapdoor", "door", "air", "bars", "ladder")


def small_roof(b, style, x_lo, x_hi, front, back, base):
    """A small roof in the region's way over an open shed (ridge along x, eaves at front and back): tiles, slate,
    shingles with dark bargeboards, a jungle roof with upturned ends; flat acacia slabs in the desert."""
    if style == "arid":
        for x in range(x_lo, x_hi + 1):
            for z in range(back, front + 1):
                b.put(x, base, z, "acacia_slab", type="bottom", waterlogged="false")
        return base
    blk, st, cap = HALL[style]["roof"]
    if style == "frozen":
        bf = lambda x, y, z, i: "dark_oak_planks" if i % 2 else "spruce_planks"
        sf = lambda x, y, z, i: "dark_oak_stairs" if i % 2 else "spruce_stairs"
    else:
        bf, sf = (lambda x, y, z, i: blk), (lambda x, y, z, i: st)
    top, low, zc, ridge = gable_roof(b, x_lo, x_hi, front, back, base, (1,) * 8, bf, sf, cap)
    gable = {"temperate": "spruce_planks", "frozen": "stripped_spruce_log", "highland": "spruce_planks", "wild": "bamboo_mosaic"}[style]
    for xg in (x_lo + 1, x_hi - 1):         # boarded gables over the end posts
        for z in range(back + 1, front):
            for y in range(base + 1, low[z]):
                if (xg, y, z) not in b.b:
                    b.put(xg, y, z, gable, **({"axis": "y"} if "log" in gable else {}))
    if style == "frozen":
        for xv in (x_lo, x_hi):
            for z, y in top.items():
                if z != zc:
                    b.put(xv, y, z, "dark_oak_stairs", facing="north" if z > zc else "south", **ST)
    if style == "wild":
        b.put(x_lo, ridge, zc, "spruce_stairs", facing="west", **ST)
        b.put(x_hi, ridge, zc, "spruce_stairs", facing="east", **ST)
    return ridge


def knee_braces(b, wood, posts, y):
    """Upside-down stairs either side of each post top (along x), the brackets of a timber shed."""
    for (x, z) in posts:
        for dx, f in ((1, "west"), (-1, "east")):
            if (x + dx, y, z) not in b.b:
                b.put(x + dx, y, z, f"{wood}_stairs", facing=f, half="top", shape="straight", waterlogged="false")


def wall_banner(b, x, y, z, facing):
    """A wall banner in the kingdom's colour, only where a solid wall block is behind it."""
    dx, dz = {"north": (0, 1), "south": (0, -1), "east": (-1, 0), "west": (1, 0)}[facing]
    behind = b.b.get((x + dx, y, z + dz), ("air",))[0]
    if not any(o in behind for o in OPEN + ("stairs", "slab", "wall_banner")):
        b.put(x, y, z, "{color}_wall_banner", facing=facing)


def furnish(b, style, trade, x0, z0, x1, z1, y=1):
    """Dresses a room once its trade's own blocks are in: a shelf on the wall over every piece of furniture that
    stands against a solid wall, the trade's things in free corners (a candle on a barrel), and a rug in the middle.
    Never covers a window, a door, a ladder, a hatch or anything already placed; the middle line stays walkable."""
    wood = SHELF_WOOD[style]
    nm = lambda p: b.b[p][0].split(":")[-1] if p in b.b else "air"
    ring = [(x, z0 + 1, (x, z0), "south") for x in range(x0 + 2, x1 - 1)] + [(x, z1 - 1, (x, z1), "north") for x in range(x0 + 2, x1 - 1)] + \
           [(x0 + 1, z, (x0, z), "east") for z in range(z0 + 2, z1 - 1)] + [(x1 - 1, z, (x1, z), "west") for z in range(z0 + 2, z1 - 1)]
    for (x, z, (wx, wz), f) in ring:
        wall = nm((wx, y + 1, wz))
        if (x, y, z) in b.b and (x, y + 1, z) not in b.b and not any(o in wall for o in OPEN) and not any(o in nm((x, y, z)) for o in OPEN):
            b.put(x, y + 1, z, f"{wood}_shelf", facing=f)
    decor = TRADE_DECOR.get(trade, ("barrel",) * 4)
    for i, (x, z) in enumerate(((x0 + 1, z0 + 1), (x1 - 1, z0 + 1), (x0 + 1, z1 - 1), (x1 - 1, z1 - 1))):
        if (x, y, z) in b.b or (x, y + 1, z) in b.b or nm((x, y - 1, z)) in ("air",) or "trapdoor" in nm((x, y - 1, z)):
            continue
        d = decor[i]
        b.put(x, y, z, d, **({"facing": "up", "open": "false"} if d == "barrel" else {"axis": "y"} if d == "hay_block" else {}))
        if d == "barrel":
            b.put(x, y + 1, z, "candle", candles="3", lit="true", waterlogged="false")
    cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
    rug = RUG[style]
    for x in range(cx - 1, cx + 2):
        for z in range(cz - 1, cz + 2):
            under = nm((x, y - 1, z))
            if (x, y, z) not in b.b and under.endswith(("_planks", "packed_mud", "polished_andesite", "stone_bricks", "blackstone")) and "trapdoor" not in under:
                b.put(x, y, z, rug[(x + z) % 2])


def hang_lanterns(blocks):
    """A hanging lantern with nothing above it gets a chain up to the next beam or roof block."""
    for (x, y, z), (name, p) in list(blocks.items()):
        if name == "minecraft:lantern" and p.get("hanging") == "true":
            gap = []
            for yy in range(y + 1, y + 9):
                above = blocks.get((x, yy, z))
                if above is not None and above[0] != "minecraft:air":
                    for g in gap:
                        blocks[g] = ("minecraft:iron_chain", {"axis": "y", "waterlogged": "false"})
                    break
                gap.append((x, yy, z))
            else:
                blocks[(x, y, z)] = ("minecraft:lantern", {"hanging": "false", "waterlogged": "false"})
                # nothing to hang on: it stands on what is below (checked by tools/check.py)


def mats(style):
    m = MAT[style]
    return dict(wall=m["wall"], corner=m["frame"], stone=m["stone"], roof=m["roof"], slab=m["roof_slab"])


LIB = (-33, -6, -23, 4)      # x0, z0, x1, z1 (door south)
BREW = (-21, 25, -13, 31)    # door north
STABLE = (41, 26, 53, 34)    # door north
LIB_STORE = (-31, 0, 3)
BREW_STORE = (-19, 0, 30)
STABLE_STORE = (43, 0, 27)


def library(style, level):
    """Library add-on (enchanting): stone hall with bookshelves and an enchanting table; level 2 a reading room
    with more shelves (a full 15-shelf ring around the table), lecterns and lanterns."""
    m = mats(style)
    b = B()
    x0, z0, x1, z1 = LIB
    hall(b, style, x0, z0, x1, z1, 4, "s", kind="stone", windows_back=False)
    cx, cz = (x0 + x1) // 2, (z0 + z1) // 2 - 1
    b.put(cx, 1, cz, "enchanting_table")
    ring = [(cx + dx, cz + dz) for dx in range(-2, 3) for dz in range(-2, 3) if max(abs(dx), abs(dz)) == 2 and (dx, dz) != (0, 2)]
    shelves = ring if level >= 2 else [(x, z) for x, z in ring if z == cz - 2]
    for x, z in shelves:
        b.put(x, 2, z, "bookshelf")
        b.put(x, 1, z, "bookshelf" if level >= 2 else "spruce_planks")
    for x in range(x0 + 1, x1):
        b.put(x, 1, z0 + 1, "bookshelf")
        b.put(x, 2, z0 + 1, "bookshelf" if level >= 2 else "air")
    b.put(*LIB_STORE, "chest", facing="east", type="single", waterlogged="false")
    b.put(x1 - 1, 1, (z0 + z1) // 2 + 1, "lectern", facing="west", has_book="false", powered="false")
    if level >= 2:
        b.put(x0 + 1, 1, (z0 + z1) // 2 + 1, "lectern", facing="east", has_book="false", powered="false")
        for x in (x0 + 2, x1 - 2):
            b.put(x, 4, cz, "lantern", hanging="true", waterlogged="false")
        b.put(cx, 1, z1 - 1, "{color}_carpet")
    b.put(cx, 4, cz, "lantern", hanging="true", waterlogged="false")
    furnish(b, style, "library", x0, z0, x1, z1)
    return b.b


def brewery(style, level):
    """Brewery add-on: small stone house with brewing stands, cauldrons, a herb garden; level 2 adds a cellar room."""
    m = mats(style)
    b = B()
    x0, z0, x1, z1 = BREW
    hall(b, style, x0, z0, x1, z1, 3, "n", kind="stone", floor="packed_mud", chimney=(x1 - 1, z1))
    cx = (x0 + x1) // 2
    b.put(cx - 2, 1, z1 - 1, "brewing_stand", has_bottle_0="false", has_bottle_1="false", has_bottle_2="false")
    b.put(cx - 1, 1, z1 - 1, "water_cauldron", level="3")
    b.put(cx + 1, 1, z1 - 1, "cauldron")
    b.put(*BREW_STORE, "barrel", facing="up", open="false")
    b.put(x0 + 1, 1, z0 + 1, "barrel", facing="up", open="false")
    for x in range(x0 + 1, x1):
        b.put(x, 3, z0 + 1, "spruce_trapdoor", facing="south", half="top", open="false", powered="false", waterlogged="false")
    # herb garden in front
    for x in range(x0, x0 + 3):
        b.put(x, -1, z0 - 2, "farmland", moisture="7")
        b.put(x, 0, z0 - 2, "sweet_berry_bush" if style == "frozen" else "beetroots", age="3")
    if level >= 2:
        b.put(cx + 2, 1, z1 - 1, "brewing_stand", has_bottle_0="false", has_bottle_1="false", has_bottle_2="false")
        for x in range(x0 + 1, x1):
            b.put(x, 0, z1 - 2, "barrel", facing="up", open="false") if x % 2 else None
        for x in (x0 + 2, x1 - 2):
            b.put(x, 3, (z0 + z1) // 2, "lantern", hanging="true", waterlogged="false")
    furnish(b, style, "brewery", x0, z0, x1, z1)
    return b.b


def stables(style, level):
    """Stables add-on: long timber barn with stalls, hay and a paddock; level 2 a second row of stalls and a tack room."""
    m = mats(style)
    b = B()
    w = STYLES[style]["wood"]
    x0, z0, x1, z1 = STABLE
    log = MAT[style]["log"]
    for x in range(x0, x1 + 1):
        for z in range(z0, z0 + 5):
            b.put(x, -1, z, "coarse_dirt" if (x + z) % 3 else "dirt")
            post = (x - x0) % 3 == 0 and z in (z0, z0 + 4)
            if post:
                for y in range(0, 3):
                    b.put(x, y, z, log, axis="y")
            elif z == z0 + 4 and x not in (x0, x1):
                b.put(x, 0, z, w + "_fence")
            elif z == z0:
                b.put(x, 0, z, w + "_fence") if (x - x0) % 3 != 1 else b.put(x, 0, z, w + "_fence_gate", facing="north", in_wall="false", open="false", powered="false")
        for i, z in enumerate(range(z0 - 1, z0 + 6)):
            y = 3 + min(i, 6 - i) // 1 // 2
            b.put(x, y, z, m["roof"], facing="south" if i < 3 else "north", **ST) if i != 3 else b.put(x, y, z, m["slab"], type="bottom", waterlogged="false")
    for x in range(x0 + 2, x1 - 1, 3):
        b.put(x, 0, z0 + 2, "hay_block", axis="y")
    for x in range(x0 + 3, x1, 3):                               # partitions between the stalls, a lantern over each
        for z in (z0 + 1, z0 + 3):
            b.put(x, 0, z, w + "_fence")
        b.put(x, 2, z0 + 2, "lantern", hanging="true", waterlogged="false")
    for x in range(x0 + 1, x1, 3):                               # a water trough in each stall
        if (x, 0, z0 + 3) not in b.b:
            b.put(x, 0, z0 + 3, "water_cauldron", level="3")
    b.put(*STABLE_STORE, "barrel", facing="up", open="false")
    # paddock behind (south)
    for x in range(x0, x1 + 1):
        for z in range(z0 + 5, z1 + 1):
            if x in (x0, x1) or z == z1:
                b.put(x, 0, z, w + "_fence")
    b.put(x0 + 3, 0, z1 - 3, "water_cauldron", level="3")
    if level >= 2:
        for x in range(x0 + 5, x1 - 2, 4):
            b.put(x, 0, z1 - 3, "hay_block", axis="x")
        b.put(x1 - 1, 0, z0 + 1, "chest", facing="west", type="single", waterlogged="false")
        b.put(x1 - 1, 1, z0 + 3, "{color}_wool")
        b.put(x1 - 1, 1, z0 + 1, f"{SHELF_WOOD[style]}_shelf", facing="west")      # the saddle rack
    return b.b


# distance from the wall -> depth of the moat there: scarp, bottom, then the bank rising away from the castle
MOAT_PROFILE = {3: 3, 4: 5, 5: 5, 6: 5, 7: 4, 8: 3, 9: 2, 10: 1}


def gate(style, level):
    """Gate track. 1 wooden gate (fence gates under a log lintel); 2 stone gatehouse with a portcullis;
    3 moat around the walls with a drawbridge; 4 arrow traps: dispensers above the gate, fired by levers on the roof."""
    s = STYLES[style]
    b = B()
    w = s["wood"]
    log = MAT[style]["log"]
    stone = WALLMAT[style]["main"]
    x0, x1, z0, z1 = WALL
    gx = HEART[0]
    if level == 1:
        for x in range(gx - 1, gx + 2):
            b.put(x, 0, z1, w + "_fence_gate", facing="south", in_wall="false", open="false", powered="false")
            b.put(x, 1, z1, w + "_fence_gate", facing="south", in_wall="false", open="false", powered="false")
            b.put(x, 3, z1, "stripped_" + log, axis="x")
        for x in (gx - 2, gx + 2):
            for y in range(0, 5):
                b.put(x, y, z1, "stripped_" + log, axis="y")
        b.put(gx, 3, z1 + 1, "{color}_wall_banner", facing="south")
        return b.b
    # stone gatehouse: x gx-3..gx+3, z z1-1..z1+1, passage 3 wide and 4 high
    for x in range(gx - 3, gx + 4):
        for z in range(z1 - 1, z1 + 2):
            for y in range(0, 8):
                passage = abs(x - gx) <= 1 and y < 4
                b.put(x, y, z, "air" if passage else stone)
            if (x + z) % 2 == 0 and (x in (gx - 3, gx + 3) or z in (z1 - 1, z1 + 1)) and (x, z) != (gx - 2, z1 - 1):
                b.put(x, 8, z, WALLMAT[style]["top"], up="true", north="none", south="none",
                      east="none", west="none", waterlogged="false")
    for x in range(gx - 1, gx + 2):
        b.put(x, 3, z1 + 1, "iron_bars", north="false", south="false", east="true", west="true", waterlogged="false")  # portcullis, raised
        b.put(x, 0, z1, w + "_fence_gate", facing="south", in_wall="false", open="false", powered="false")
        b.put(x, 1, z1, w + "_fence_gate", facing="south", in_wall="false", open="false", powered="false")
    for y in range(0, 8):
        b.put(gx - 2, y, z1 - 2, "ladder", facing="north", waterlogged="false")  # up to the roof, on the inner face
    b.put(gx, 6, z1 + 2, "{color}_wall_banner", facing="south")
    # the portal and the front: zellige in the desert, voussoirs elsewhere; machicolations under the parapet
    for x in (gx - 2, gx + 2):
        for y in range(0, 4):
            if style == "arid":
                b.put(x, y, z1 + 1, pick(ZELLIGE, x, y, z1), facing=pick(("north", "east", "south", "west"), z1, x, y))
    for x in range(gx - 1, gx + 2):
        b.put(x, 4, z1 + 1, "chiseled_sandstone" if style == "arid" else "chiseled_stone_bricks" if not style == "frozen" else stone)
    wall_top_ = WALLMAT[style]["top"]
    for x in range(gx - 3, gx + 4):
        if x != gx:                         # machicolations, a parapet of wall posts on them
            b.put(x, 7, z1 + 2, stairs_of(stone), facing="north", half="top", shape="straight", waterlogged="false")
            b.put(x, 8, z1 + 2, wall_top_, up="true", north="none", south="none", east="none", west="none", waterlogged="false")
    if style in TURRET_ROOF:                # a roof over the fighting platform, high enough to stand under
        blk, st, rise, up, fin = TURRET_ROOF[style]
        bf = lambda x, y, z, i: blk
        sf = lambda x, y, z, i: st
        top, low, zc, ridge = gable_roof(b, gx - 3, gx + 3, z1 + 2, z1 - 2, 10, (1, 2, 2) if rise == 2 else (1, 1, 1), bf, sf,
                                         st.replace("_stairs", "_slab"))
        gab = {"temperate": stone, "highland": stone, "frozen": "stripped_spruce_log", "wild": "dark_oak_planks"}[style]
        for xx in (gx - 3, gx + 3):
            for z in range(z1 - 1, z1 + 2):
                for y in range(10, low[z]):
                    b.put(xx, y, z, gab, **({"axis": "y"} if "log" in gab else {}))
        for xx in (gx - 3, gx + 3):         # posts at the corners carry it
            for z in (z1 - 1, z1 + 1):
                for y in (8, 9):
                    b.put(xx, y, z, stone)
    if level >= 3:
        # dry moat, three blocks outside the wall: a steep scarp on the castle side (too high to climb), a flat
        # bottom five deep, and on the far side a bank that rises one block per block like a natural hollow.
        # In front of the gate it keeps its full depth right up to the landing: only the drawbridge crosses it.
        ring = {}
        source = {}
        if round_shape():
            # around the round wall: cells by their distance out from it (steps in all eight directions, as the
            # square's rings), each remembering the wall cell it was reached from
            path, wall_cells, inside = ring_info()
            dist = {c: 0 for c in path}
            source = {c: c for c in path}
            frontier = list(path)
            for o in range(1, max(MOAT_PROFILE) + 1):
                nxt = []
                for c in frontier:
                    for dx in (-1, 0, 1):
                        for dz in (-1, 0, 1):
                            q = (c[0] + dx, c[1] + dz)
                            if q in dist or q in inside:
                                continue
                            dist[q] = o
                            source[q] = source[c]
                            nxt.append(q)
                frontier = nxt
            for (x, z), o in dist.items():
                if o not in MOAT_PROFILE:
                    continue
                front = z > z1 and abs(x - gx) <= 4
                if front and o > 6:
                    continue
                ring[(x, z)] = 5 if front else MOAT_PROFILE[o]
        for o, depth in MOAT_PROFILE.items():
            if round_shape():
                break
            cells = set()
            for x in range(x0 - o, x1 + o + 1):
                cells |= {(x, z0 - o), (x, z1 + o)}
            for z in range(z0 - o, z1 + o + 1):
                cells |= {(x0 - o, z), (x1 + o, z)}
            for x, z in cells:
                front = z > z1 and abs(x - gx) <= 4
                if front and o > 6:
                    continue  # the landing stands here
                ring[(x, z)] = 5 if front else depth
        # the ditch follows the land: every column is dug from the ground just outside it (its anchor, beyond the
        # bank, where nothing is ever dug), so it runs unbroken around the whole wall, over hills too. In front of
        # the gate it is tied to the gate's own level (anchor = the heart column, which the mod reads as "level").
        ANCHORS_OF[id(b.b)] = b.anchors
        far = max(MOAT_PROFILE) + 4
        for (x, z), depth in sorted(ring.items()):
            if z > z1 and abs(x - gx) <= 6:
                b.anchor = (HEART[0], HEART[2])
            elif round_shape():
                import math
                sx, sz = source[(x, z)]
                cx, cz, a, bb = ROUND
                gx_, gz_ = (sx - cx) / a ** 2, (sz - cz) / bb ** 2
                n = math.hypot(gx_, gz_) or 1
                b.anchor = (round(sx + gx_ / n * far), round(sz + gz_ / n * far))
            else:
                b.anchor = (x0 - far if x < x0 else x1 + far if x > x1 else x, z0 - far if z < z0 else z1 + far if z > z1 else z)
            for y in range(-depth, 0):
                b.put(x, y, z, "air")
            b.put(x, -depth - 1, z, "coarse_dirt")
        b.anchor = None
        # under a postern's bridge the ditch's top layer is left to the bridge once the postern is built
        SEGDEF_OF[id(b.b)] = [(f"postern_{n}", [("postern", -n)]) for n, _ in POSTERNS]
        SEGS_OF[id(b.b)] = {(x, y, z): [n - 1] for n, _ in POSTERNS for (x, z), (i, _) in postern_deck(n).items()
                            if (x, z) in ring for y in ((-3, -2, -1) if i == 3 else (-1,))}
        # drawbridge: five wide over the moat (crimson wood doesn't burn: lava trap), a fixed sill in front of the gate
        for x in range(gx - 2, gx + 3):
            for z in range(z1 + 2, z1 + 7):
                b.put(x, -1, z, "crimson_planks")
        # landing platform on the far side, with posts, chains up to the bridge and lanterns
        for x in range(gx - 4, gx + 5):
            for z in range(z1 + 7, z1 + 11):
                b.put(x, -1, z, stone)
                for y in range(-5, -1):
                    if z == z1 + 7:
                        b.put(x, y, z, stone)  # the outer moat wall under the platform edge
        wall_top = WALLMAT[style]["top"]
        for x in (gx - 4, gx + 4):
            for z in range(z1 + 7, z1 + 11):
                b.put(x, 0, z, wall_top, up="true", north="none", south="none", east="none", west="none", waterlogged="false")
        for x in (gx - 3, gx + 3):
            for y in range(0, 4):
                b.put(x, y, z1 + 7, "stripped_" + log, axis="y")
            b.put(x, 4, z1 + 7, "lantern", hanging="false", waterlogged="false")
            for y in range(4, 7):
                b.put(x, y, z1 + 2, "iron_chain", axis="y", waterlogged="false")
        # the lever inside the gatehouse raises and lowers the drawbridge (handled by the mod)
        b.put(gx + 2, 1, z1 - 2, "lever", face="wall", facing="north", powered="false")
    if level >= 4:
        # arrow slits: dispensers in the front face; while the lever on the roof is on, the mod fires volleys from them
        for x in (gx - 3, gx - 1, gx + 1, gx + 3):
            b.put(x, 5, z1 + 1, "dispenser", facing="south", triggered="false")
        b.put(gx - 2, 8, z1, "lever", face="floor", facing="south", powered="false")
    return b.b


def motte(b, style):
    """Castle level 2: the keep stands on a raised stone-walled mound (motte), 4 blocks above the square,
    reached by a grand staircase. The keep moves 3 blocks north to make room for the stairs."""
    t = B()
    castle_keep(t, style, z_shift=-3)
    H = 4
    for (x, y, z), v in t.b.items():
        b.b[(x, y + H, z)] = v
    stone, mossy, wall_top = MAT[style]["stone"], MAT[style]["alt"], MAT[style]["top"]
    x0, z0, x1, z1 = -4, -18, 18, 3
    cx = 7
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            stairs = z == z1 and abs(x - cx) <= 2
            for y in range(0, H):
                if (x, y + 0, z) in b.b:
                    continue
                b.put(x, y, z, (stone if not (x * 7 + y * 3 + z) % 9 == 0 else mossy) if edge else ("grass_block" if y == H - 1 else "dirt"),
                      **({"snowy": "false"} if not edge and y == H - 1 else {}))
            if edge and not stairs and (x + z) % 2 == 0 and (x, H, z) not in b.b:
                b.put(x, H, z, wall_top, up="true", north="none", south="none", east="none", west="none", waterlogged="false")
    # grand staircase from the motte down to the square, lanterns on the newel posts
    for i in range(H):
        z = z1 + 1 + i
        y = H - 1 - i
        for x in range(cx - 2, cx + 3):
            b.put(x, y, z, stairs_of(stone), facing="north", **ST)
            for yy in range(0, y):
                b.put(x, yy, z, stone)
        for x in (cx - 3, cx + 3):
            for yy in range(0, y + 1):
                b.put(x, yy, z, stone)
    for x in (cx - 3, cx + 3):
        b.put(x, H, z1, stone)
        b.put(x, H + 1, z1, "lantern", hanging="false", waterlogged="false")
    for x in range(cx - 2, cx + 3):
        b.put(x, H, z1, "air")


def pyramid_roof(b, xa, za, size, y, block, stair, rise=1, corners_up=False, finial=None, solid=False):
    """A square pyramid roof from (xa, za), size x size, eave at height y: rings of stairs climbing inward, rise 1 or
    2 per ring (2 = a steep spire, full blocks under each stair). corners_up turns the eave corners up (the Asian
    way). Returns the height of its top."""
    k = 0
    h = y
    while True:
        lo_x, hi_x, lo_z, hi_z = xa + k, xa + size - 1 - k, za + k, za + size - 1 - k
        if lo_x > hi_x:
            break
        if lo_x == hi_x:
            for yy in range(h, h + rise + 1):
                b.put(lo_x, yy, lo_z, block)
            top = h + rise
            if finial:
                b.put(lo_x, top + 1, lo_z, *finial[:1], **finial[1])
                top += 1
            return top
        for x in range(lo_x, hi_x + 1):
            for z in range(lo_z, hi_z + 1):
                if x not in (lo_x, hi_x) and z not in (lo_z, hi_z):
                    continue
                f = "east" if x == lo_x else "west" if x == hi_x else "south" if z == lo_z else "north"
                for yy in range(h, h + rise - 1):
                    b.put(x, yy, z, block)
                b.put(x, h + rise - 1, z, stair, facing=f, **ST)
                if corners_up and k == 0 and x in (lo_x, hi_x) and z in (lo_z, hi_z):
                    b.put(x, h + rise, z, stair, facing={"east": "west", "west": "east"}[f], **ST)
        if solid:                               # no hollow attic nobody can reach
            for x in range(lo_x + 1, hi_x):
                for z in range(lo_z + 1, hi_z):
                    for yy in range(h, h + rise):
                        b.put(x, yy, z, block)
        h += rise
        k += 1
    return h


TURRET_ROOF = {
    # region -> (block, stair, rise per ring, corners up, finial); arid turrets keep their merlons
    "temperate": ("deepslate_tiles", "deepslate_tile_stairs", 2, False, ("lightning_rod", dict(facing="up", powered="false", waterlogged="false"))),
    "highland": ("deepslate_tiles", "deepslate_tile_stairs", 2, False, ("stone_brick_wall", dict(up="true", north="none", south="none", east="none", west="none", waterlogged="false"))),
    "frozen": ("dark_oak_planks", "dark_oak_stairs", 1, False, ("dark_oak_fence", {})),
    "wild": ("spruce_planks", "spruce_stairs", 1, True, ("spruce_fence", {})),
}


def keep_cap(b, style, cx, cz, H):
    """The keep's crown on its roof, 7x7 around (cx, cz), the place the citadel's donjon takes later: a timber-framed
    room under a slate spire (German), a harled caphouse under slate (Scottish), a log room under shingles (Nordic),
    an open pavilion under a two-tier roof with upturned corners (Southeast Asian), a dome on a drum with a zellige
    band (Moorish). Each room has a doorway on the south side onto the roof."""
    x0, x1, z0, z1 = cx - 3, cx + 3, cz - 3, cz + 3
    y0 = H + 1
    if style == "arid":
        for x in range(cx - 2, cx + 3):
            for z in range(cz - 2, cz + 3):
                edge = x in (cx - 2, cx + 2) or z in (cz - 2, cz + 2)
                for y in range(y0, y0 + 5):
                    if edge:
                        b.put(x, y, z, pick(ZELLIGE, x, y, z) if y == y0 + 4 else "smooth_sandstone",
                              **({"facing": pick(("north", "east", "south", "west"), z, x, y)} if y == y0 + 4 else {}))
        for y in (y0, y0 + 1):
            b.put(cx, y, cz + 2, "air")
        for y, r in ((y0 + 5, 2), (y0 + 6, 2), (y0 + 7, 1), (y0 + 8, 0)):     # the dome
            for x in range(cx - r, cx + r + 1):
                for z in range(cz - r, cz + r + 1):
                    if r == 2 and abs(x - cx) == 2 and abs(z - cz) == 2:
                        continue
                    if abs(x - cx) == r or abs(z - cz) == r or r == 0:
                        b.put(x, y, z, "smooth_sandstone")
        b.put(cx, y0 + 9, cz, "lightning_rod", facing="up", powered="false", waterlogged="false")
        return
    if style == "wild":                         # open pavilion: posts, a rail, two roofs
        for x, z in ((x0 + 1, z0 + 1), (x1 - 1, z0 + 1), (x0 + 1, z1 - 1), (x1 - 1, z1 - 1)):
            for y in range(y0, y0 + 5):
                b.put(x, y, z, "stripped_jungle_log", axis="y")
        for x in range(x0 + 2, x1 - 1):
            for z in (z0 + 1, z1 - 1):
                if x != cx:
                    b.put(x, y0, z, "bamboo_fence")
        pyramid_roof(b, x0, z0, 7, y0 + 5, "spruce_planks", "spruce_stairs", 1, True, ("spruce_fence", {}), solid=True)
        b.put(cx, y0 + 4, cz, "lantern", hanging="true", waterlogged="false")
        return
    wall = {"temperate": None, "highland": "harl", "frozen": "log"}[style]
    RH = 6                                      # tall enough to stand clear of the turrets
    for x in range(x0 + 1, x1):
        for z in range(z0 + 1, z1):
            edge = x in (x0 + 1, x1 - 1) or z in (z0 + 1, z1 - 1)
            corner = x in (x0 + 1, x1 - 1) and z in (z0 + 1, z1 - 1)
            for y in range(y0, y0 + RH):
                if not edge:
                    b.put(x, y, z, "air")
                elif wall == "harl":
                    b.put(x, y, z, QUOIN[y % 2] if corner else pick(("calcite", "diorite", "calcite", "calcite"), x, y, z))
                elif wall == "log":
                    b.put(x, y, z, "spruce_log" if y % 2 else "stripped_spruce_log",
                          axis="y" if corner else "x" if z in (z0 + 1, z1 - 1) else "z")
                else:                           # German framing: posts at corners and middles, white infill, a sill
                    post = corner or x == cx or z == cz
                    if post or y in (y0, y0 + RH - 1):
                        b.put(x, y, z, "stripped_dark_oak_log", axis="y" if post else "x" if z in (z0 + 1, z1 - 1) else "z")
                    else:
                        b.put(x, y, z, "calcite")
            if edge and not corner and (x == cx - 1 or z == cz - 1 or x == cx + 1 or z == cz + 1) and wall != "log":
                for y in (y0 + 2, y0 + 4):
                    b.put(x, y, z, "glass_pane", **(PANE_X if z in (z0 + 1, z1 - 1) else PANE_Z))
    for y in (y0, y0 + 1):
        b.put(cx, y, z1 - 1, "air")
    if wall == "log":
        for x in (cx - 1, cx + 1):
            b.put(x, y0 + 1, z1 - 1, "glass_pane", **PANE_X)
    for x in range(x0 + 2, x1 - 1):             # the room's ceiling
        for z in range(z0 + 2, z1 - 1):
            b.put(x, y0 + RH, z, "spruce_planks")
    b.put(cx, y0 + RH - 1, cz, "lantern", hanging="true", waterlogged="false")
    blk, st, rise, up, fin = TURRET_ROOF[style]
    pyramid_roof(b, x0, z0, 7, y0 + RH, blk, st, rise, up, fin, solid=True)


KEEP_TRIM = {"temperate": "polished_andesite", "frozen": "stone_bricks", "arid": "cut_sandstone", "highland": "polished_andesite",
             "wild": "mossy_stone_bricks"}


def castle_keep(b, style, z_shift=0):
    """Castle tier: a square stone keep replaces the town hall. Rough stone at the foot, a band at each floor,
    arrow loops, a wall-walk on corbels behind battlements, and four corner turrets. Inside: the great hall with a
    carpet to the throne and the lord's floor above. The turrets are the stairs: a door on every floor, a ladder
    from the hall to the roof and on to the turret's top."""
    k = KIT[style]
    stone, alt, wall_top = MAT[style]["stone"], MAT[style]["alt"], MAT[style]["top"]
    trim = KEEP_TRIM[style]
    wood = "spruce"
    x0, z0, x1, z1 = -1, -12 + z_shift, 15, 4 + z_shift
    cx = (x0 + x1) // 2
    H = 12
    POST = dict(up="true", north="none", south="none", east="none", west="none", waterlogged="false")

    def mat(x, y, z):
        if y <= 1:
            return pick(k["stone"], x, y, z)
        return alt if hsh(x, y, z) % 11 == 0 else stone

    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            b.put(x, 0, z, mat(x, 0, z) if edge else "polished_andesite" if (x + z) % 2 else "stone_bricks")
            for y in range(1, H):
                if edge:
                    loop = y in (3, 4, 8, 9) and ((x - x0) % 4 == 2 and z in (z0, z1) or (z - z0) % 4 == 2 and x in (x0, x1))
                    if loop:
                        framed = style in ("temperate", "frozen", "wild") and y in (8, 9)
                        b.put(x, y, z, "glass_pane" if framed else "iron_bars", **(PANE_X if z in (z0, z1) else PANE_Z))
                    else:
                        b.put(x, y, z, trim if y in (6, H - 1) else mat(x, y, z))
                        if style == "highland" and 1 < y < H - 1 and y != 6:
                            b.put(x, y, z, pick(("calcite", "diorite", "calcite", "calcite"), x, y, z))
                        if style in ("temperate", "frozen", "wild") and 6 < y < H - 1:   # the upper storey in wood
                            u = x - x0 if z in (z0, z1) else z - z0
                            along = "x" if z in (z0, z1) else "z"
                            if style == "frozen":
                                b.put(x, y, z, "spruce_log" if y % 2 else "stripped_spruce_log", axis=along)
                            elif u % 3 == 0:
                                b.put(x, y, z, "stripped_dark_oak_log" if style == "temperate" else "stripped_jungle_log", axis="y")
                            elif y == H - 2:
                                b.put(x, y, z, "stripped_dark_oak_log" if style == "temperate" else "mangrove_planks",
                                      **({"axis": along} if style == "temperate" else {}))
                            else:
                                b.put(x, y, z, "calcite" if style == "temperate" else pick(("bamboo_mosaic", "bamboo_planks"), x, y, z))
                        if style == "arid" and y in (6, H - 1):
                            b.put(x, y, z, pick(ZELLIGE, x, y, z), facing=pick(("north", "east", "south", "west"), z, x, y))
                else:
                    b.put(x, y, z, "air")
            b.put(x, H, z, stone)  # the roof and the wall-walk
            if not edge:
                b.put(x, 6, z, wood + "_planks")
    # the wall-walk juts out on corbels between the turrets and carries the battlements
    for i in range(x0 + 4, x1 - 3):
        for (x, z, f) in ((i, z0 - 1, "south"), (i, z1 + 1, "north")):
            b.put(x, H - 1, z, stairs_of(stone), facing=f, half="top", shape="straight", waterlogged="false")
            b.put(x, H, z, stone)
            b.put(x, H + 1, z, stone if i % 2 else wall_top, **({} if i % 2 else POST))
    for i in range(z0 + 4, z1 - 3):
        for (x, z, f) in ((x0 - 1, i, "east"), (x1 + 1, i, "west")):
            b.put(x, H - 1, z, stairs_of(stone), facing=f, half="top", shape="straight", waterlogged="false")
            b.put(x, H, z, stone)
            b.put(x, H + 1, z, stone if i % 2 else wall_top, **({} if i % 2 else POST))
    # corner turrets, 5x5, rising 6 above the roof
    T = H + 6
    for west, north in ((True, True), (False, True), (True, False), (False, False)):
        tx = x0 - 1 if west else x1 - 3
        tz = z0 - 1 if north else z1 - 3
        ladder = (tx + 3 if west else tx + 1, tz + 1 if north else tz + 3)   # leans on the turret's wall inside the keep
        door = (tx + 2, tz + 4 if north else tz)                             # doorway in the wall that faces down the hall
        for x in range(tx, tx + 5):
            for z in range(tz, tz + 5):
                edge = x in (tx, tx + 4) or z in (tz, tz + 4)
                for y in range(0, T):
                    if edge:
                        b.put(x, y, z, trim if y in (6, H - 1, T - 1) else mat(x, y, z))
                        corner = x in (tx, tx + 4) and z in (tz, tz + 4)
                        if style == "highland" and y > 1 and y not in (6, H - 1, T - 1):
                            b.put(x, y, z, QUOIN[y % 2] if corner else pick(("calcite", "diorite", "calcite", "calcite"), x, y, z))
                    elif y > H:
                        b.put(x, y, z, "air")
                if edge:
                    b.put(x, T, z, stone)
                    b.put(x, T + 1, z, stone)
                    if (x + z) % 2 == 0:
                        b.put(x, T + 2, z, wall_top, **POST)
                else:
                    for y in (6, H, T):
                        b.put(x, y, z, stone)  # landings
        for y in (1, 2, 7, 8, H + 1, H + 2):
            b.put(door[0], y, door[1], "air")
        for y in range(1, T + 1):
            b.put(ladder[0], y, ladder[1], "ladder", facing="west" if west else "east", waterlogged="false")
        # arrow loop high in each outer face, the kingdom's banner on a pole at the top
        ox, oz = (tx if west else tx + 4), (tz if north else tz + 4)
        b.put(ox, H + 3, tz + 2, "iron_bars", **PANE_Z)
        b.put(tx + 2, H + 3, oz, "iron_bars", **PANE_X)
        px, pz = (tx + 1 if west else tx + 3), (tz + 3 if north else tz + 1)
        if style in TURRET_ROOF:            # a roof over the turret top in the region's way
            blk, st, rise, up, fin = TURRET_ROOF[style]
            pyramid_roof(b, tx - 1, tz - 1, 7, T + 3, blk, st, rise, up, fin)
        else:
            b.put(px, T + 1, pz, wood + "_fence")
            b.put(px, T + 2, pz, wood + "_fence")
            b.put(px, T + 3, pz, "{color}_banner", rotation="0" if north else "8")
    keep_cap(b, style, cx, (z0 + z1) // 2, H)
    # entrance: an archway three wide with a portcullis drawn up into it, steps, banners and lanterns
    for x in (cx - 1, cx, cx + 1):
        for y in (1, 2, 3):
            b.put(x, y, z1, "air")
        b.put(x, 4, z1, "chiseled_stone_bricks" if style in ("temperate", "highland") else stone)
        b.put(x, 0, z1, "polished_andesite")
    b.put(cx - 1, 3, z1, stairs_of(stone), facing="west", half="top", shape="straight", waterlogged="false")
    b.put(cx + 1, 3, z1, stairs_of(stone), facing="east", half="top", shape="straight", waterlogged="false")
    b.put(cx, 3, z1, "iron_bars", **PANE_X)
    porch(b, cx, z1 + 1, wood, width=5)
    for x in (cx - 4, cx + 4):
        b.put(x, 5, z1 + 1, "{color}_wall_banner", facing="south")
    for x in (cx - 2, cx + 2):
        b.put(x, 3, z1 + 1, "lantern", hanging="true", waterlogged="false")
        b.put(x, 4, z1 + 1, stairs_of(stone), facing="north", half="top", shape="straight", waterlogged="false")
    # great hall: carpet runner to the throne on its dais, tables with benches, chandeliers
    for z in range(z0 + 4, z1):
        b.put(cx, 1, z, "{color}_carpet")
    for x in (cx - 1, cx, cx + 1):
        b.put(x, 1, z0 + 2, stone)
        b.put(x, 1, z0 + 3, stairs_of(stone), facing="north", **ST)
    b.put(cx, 2, z0 + 2, wood + "_stairs", facing="south", **ST)
    b.put(cx, 4, z0 + 1, "{color}_wall_banner", facing="south")
    for z in range(z0 + 5, z1 - 3, 3):
        for x in (cx - 4, cx + 4):
            b.put(x, 1, z, wood + "_fence")
            b.put(x, 2, z, wood + "_pressure_plate", powered="false")
            b.put(x - 1, 1, z, wood + "_stairs", facing="east", **ST)
            b.put(x + 1, 1, z, wood + "_stairs", facing="west", **ST)
    for x in (cx - 4, cx + 4):
        for z in (z0 + 5, z1 - 5):
            b.put(x, 5, z, "lantern", hanging="true", waterlogged="false")
    # the lord's floor: bed, chests, map table, a rug
    b.put(cx - 1, 7, z0 + 2, "{color}_bed", facing="north", part="foot", occupied="false")
    b.put(cx - 1, 7, z0 + 1, "{color}_bed", facing="north", part="head", occupied="false")
    b.put(cx + 1, 7, z0 + 1, "chest", facing="south", type="single", waterlogged="false")
    b.put(cx + 2, 7, z0 + 1, "chest", facing="south", type="single", waterlogged="false")
    b.put(cx, 7, z0 + 7, "cartography_table")
    b.put(cx - 4, 7, z0 + 7, "bookshelf")
    b.put(cx - 4, 7, z0 + 8, "lectern", facing="east", has_book="false", powered="false")
    for x in (cx - 3, cx + 3):
        for z in (z0 + 5, z1 - 5):
            b.put(x, H - 1, z, "lantern", hanging="true", waterlogged="false")


CELLAR = (3, -2, 11, 4)    # x0, z0, x1, z1 under the square side of the main building
CELLAR_STORE = (4, -5, -1)


def cellar(style, level):
    """Cellar track: a stone cellar under the main building. Its entrance is a low stone cellar door beside the
    building, as on an old farmhouse: steps lead down from the square to a doorway in the cellar's south wall.
    (It can't open from inside: the building above changes with every tier, the cellar stays.)
    1 storeroom (barrels, the cellar store); 2 treasury and armory (chests, more barrels, a rug and a banner)."""
    b = B()
    stone = MAT[style]["stone"]
    x0, z0, x1, z1 = CELLAR
    top, bottom = -2, -6
    for x in range(x0 - 1, x1 + 2):
        for z in range(z0 - 1, z1 + 2):
            edge = x in (x0 - 1, x1 + 1) or z in (z0 - 1, z1 + 1)
            for y in range(bottom, top + 1):
                b.put(x, y, z, stone if edge or y in (bottom, top) else "air")
    # the doorway is three high: coming up the first step you need the room above your head
    sx = x0
    for y in range(bottom + 1, bottom + 4):
        b.put(sx, y, z1 + 1, "air")
    for i in range(5):
        z = z1 + 2 + i
        step = bottom + 1 + i
        b.put(sx, step, z, stairs_of(stone), facing="south", **ST)
        b.put(sx, step - 1, z, stone)
        for y in range(step + 1, 1):
            b.put(sx, y, z, "air")
        for y in range(bottom, 1):
            b.put(sx - 1, y, z, stone)  # the stairwell's walls, one block above the ground
            b.put(sx + 1, y, z, stone)
        if i < 3:
            for x in (sx - 1, sx, sx + 1):
                b.put(x, 1, z, stone)   # roofed over; open above the top two steps, or you would hit your head
    b.put(sx, 0, z1 + 1, stone)
    b.put(sx, 1, z1 + 1, stone)
    b.put(sx - 1, 1, z1 + 6, "lantern", hanging="false", waterlogged="false")
    for x in range(x0 + 1, x1):
        b.put(x, bottom + 1, z0, "barrel", facing="up", open="false")
    b.put(CELLAR_STORE[0], CELLAR_STORE[1], CELLAR_STORE[2], "chest", facing="south", type="single", waterlogged="false")
    for x in (x0 + 2, x1 - 2):
        b.put(x, top - 1, (z0 + z1) // 2, "lantern", hanging="true", waterlogged="false")
    if level >= 2:
        for z in range(z0 + 1, z1):
            b.put(x1, bottom + 1, z, "chest", facing="west", type="single", waterlogged="false")
        for x in range(x0 + 3, x1 - 1):
            b.put(x, bottom + 1, z1, "barrel", facing="up", open="false")
        b.put((x0 + x1) // 2, bottom + 1, (z0 + z1) // 2, "{color}_carpet")
        b.put((x0 + x1) // 2, bottom + 3, z0, "{color}_wall_banner", facing="south")
    return b.b


BARRACKS = (11, 33, 21, 37)  # door north
BARRACKS_STORE = (12, 0, 36)


def barracks(style, level):
    """Barracks add-on by the gate: stone hall with bunks and weapon racks, a training yard with dummies;
    level 2 adds a second floor of bunks and an armory. The guards (iron golems) are spawned by the mod."""
    m = mats(style)
    b = B()
    x0, z0, x1, z1 = BARRACKS
    hall(b, style, x0, z0, x1, z1, 8 if level >= 3 else 4, "n", kind="stone", base_h=4 if level >= 3 else None)
    if level >= 3:  # bunk floor upstairs for the larger guard
        upper_floor(b, x0, z0, x1, z1, 5, x0 + 1, (z0 + z1) // 2)
        for x in range(x0 + 3, x1, 3):
            b.put(x, 6, z1 - 1, "{color}_bed", facing="south", part="head", occupied="false")
            b.put(x, 6, z1 - 2, "{color}_bed", facing="south", part="foot", occupied="false")
        b.put((x0 + x1) // 2, 7, (z0 + z1) // 2, "lantern", hanging="true", waterlogged="false")
        w = SHELF_WOOD[style]
        for x in range(x0 + 3, x1, 3):              # a shelf over each bunk's head for the guard's things
            b.put(x, 8, z1 - 1, f"{w}_shelf", facing="north")
        for z in (z0 + 2, z0 + 3):                  # the officers' table with the watch map
            b.put(x1 - 3, 6, z, f"{w}_slab", type="top", waterlogged="false")
        b.put(x1 - 3, 7, z0 + 2, "candle", candles="1", lit="true", waterlogged="false")
        b.put(x1 - 2, 6, z0 + 2, f"{w}_stairs", facing="west", half="bottom", shape="straight", waterlogged="false")
    for x in range(x0 + 2, x1 - 1, 3):
        b.put(x, 1, z1 - 1, "white_bed", facing="south", part="head", occupied="false")
        b.put(x, 1, z1 - 2, "white_bed", facing="south", part="foot", occupied="false")
    b.put(*BARRACKS_STORE, "barrel", facing="up", open="false")
    for x in (x0 + 1, x1 - 1):
        b.put(x, 1, z0 + 1, "grindstone", face="floor", facing="north")
    b.put((x0 + x1) // 2, 3, (z0 + z1) // 2, "lantern", hanging="true", waterlogged="false")
    b.put(x1 - 1, 1, z0 + 2, "smithing_table")
    if level >= 2:
        b.put(x1 - 1, 1, z0 + 3, "chest", facing="west", type="single", waterlogged="false")
        b.put(x0 + 1, 1, z0 + 2, "chest", facing="east", type="single", waterlogged="false")
        b.put(x0 + 1, 1, z0 + 3, "chest", facing="east", type="single", waterlogged="false")
        for x in (x0 + 2, x1 - 2):          # under the eave, clear of the lanterns
            wall_banner(b, x, 3, z0 - 1, "north")
    if level >= 4:  # the diamond guard's armoury: an anvil and a blast furnace by the smithing table
        b.put(x1 - 1, 1, z0 + 4, "anvil", facing="north")
        b.put(x1 - 2, 1, z0 + 1, "blast_furnace", facing="south", lit="false")
    furnish(b, style, "barracks", x0, z0, x1, z1)
    return b.b


GUILD = (-21, -17, -11, -9)  # door south
GUILD_STORE = (-19, 0, -16)


def guild_level(style, level):
    """Guild upgrades 4-6 (better gear for sword, archer, mage): the full hall plus a trophy of each upgrade by the door."""
    b = B()
    b.b = dict(guild_hall(style, 3))
    x0, z0, x1, z1 = GUILD
    cx = (x0 + x1) // 2
    marks = [("anvil", dict(facing="east")), ("fletching_table", {}), ("enchanting_table", {})]
    for i in range(level - 3):
        block, props = marks[i]
        b.put(x0 + 2 + i * 3, 1, z0 + 1, block, **props)
    wall_banner(b, cx, 3, z0 - 1, "north")
    return b.b


def guild_hall(style, level):
    """Guild hall of the three allies. 1 swordfighter: hall with a training yard of dummies;
    2 archer: shooting range with targets; 3 mage: a small tower room with a brewing stand and enchanting books."""
    m = mats(style)
    b = B()
    x0, z0, x1, z1 = GUILD
    hall(b, style, x0, z0, x1, z1, 4, "s", kind="stone")
    cx = (x0 + x1) // 2
    b.put(*GUILD_STORE, "barrel", facing="up", open="false")
    b.put(cx, 3, (z0 + z1) // 2, "lantern", hanging="true", waterlogged="false")
    for x in (x0 + 2, x1 - 2):
        wall_banner(b, x, 3, z1 + 1, "south")
    # training yard west of the hall: straw dummies (fence + hay + carved pumpkin)
    for i, z in enumerate((z0 + 1, z0 + 4, z0 + 7)):
        dx = x0 - 4
        b.put(dx, 0, z, STYLES[style]["wood"] + "_fence")
        b.put(dx, 1, z, "hay_block", axis="y")
        b.put(dx, 2, z, "carved_pumpkin", facing="east")
    if level >= 2:
        # shooting range east: targets on posts
        for z in (z0 + 1, z0 + 4, z0 + 7):
            b.put(x1 + 6, 0, z, "hay_block", axis="y")
            b.put(x1 + 6, 1, z, "target", power="0")
        b.put(x1 - 1, 1, z0 + 1, "fletching_table")
    if level >= 3:
        # mage room: brewing stand, enchanting books, amethyst
        b.put(x0 + 1, 1, z0 + 1, "brewing_stand", has_bottle_0="false", has_bottle_1="false", has_bottle_2="false")
        b.put(x0 + 2, 1, z0 + 1, "bookshelf")
        b.put(x0 + 3, 1, z0 + 1, "bookshelf")
        b.put(x0 + 1, 1, z0 + 2, "amethyst_cluster", facing="up", waterlogged="false")
        b.put(x0 + 1, 3, z0 + 3, "{color}_wall_banner", facing="east")
    furnish(b, style, "guild", x0, z0, x1, z1)
    return b.b


def lava_trap(style, level):
    """Gate level 5: a murder hole above the gate. Three pistons over a stone channel on the gatehouse roof and a
    lever beside them: pulled, the mod pours lava over the front of the gate for eight seconds."""
    b = B()
    g4 = gate(style, 4)
    b.b.update(g4)
    ANCHORS_OF[id(b.b)] = ANCHORS_OF.pop(id(g4), {})  # the moat keeps following the land (it used to lose its anchors here)
    SEGDEF_OF[id(b.b)] = SEGDEF_OF.pop(id(g4))
    SEGS_OF[id(b.b)] = SEGS_OF.pop(id(g4))
    x0, x1, z0, z1 = WALL
    gx = HEART[0]
    for x in range(gx - 1, gx + 2):
        b.put(x, 8, z1 + 1, "air")
        b.put(x, 9, z1 + 1, "piston", facing="down", extended="false")
        b.put(x, 10, z1 + 1, "stone_bricks" if style != "frozen" else "cobblestone")
    b.put(gx, 8, z1 - 1, "lever", face="floor", facing="south", powered="false")
    return b.b


def secret_vault(style, level):
    """Cellar level 3: a hidden vault behind the cellar's west wall. A button on the wall slides the 2x2 secret
    door open for five seconds (the mod moves it, with piston sounds)."""
    b = B()
    for k, v in cellar(style, 2).items():
        b.b[k] = v
    stone = MAT[style]["stone"]
    x0, z0, x1, z1 = CELLAR
    top, bottom = -2, -6
    vx0, vx1 = x0 - 7, x0 - 2
    for x in range(vx0 - 1, vx1 + 1):
        for z in range(z0 - 1, z1 + 2):
            edge = x == vx0 - 1 or z in (z0 - 1, z1 + 1)
            for y in range(bottom, top + 1):
                b.put(x, y, z, stone if edge or y in (bottom, top) else "air")
    for z in range(z0, z1 + 1, 2):
        b.put(vx0, bottom + 1, z, "chest", facing="east", type="single", waterlogged="false")
    b.put(vx0 + 2, bottom + 1, z1, "gold_block")
    b.put(vx0 + 3, bottom + 1, z1, "{color}_carpet")
    b.put((vx0 + vx1) // 2, top - 1, (z0 + z1) // 2, "lantern", hanging="true", waterlogged="false")
    # the secret door: two blocks wide, two high, part of the cellar wall (x0 - 1); the button sits next to it
    for z in (1, 2):
        for y in (bottom + 1, bottom + 2):
            b.put(x0 - 1, y, z, stone)
    b.put(x0, bottom + 2, 3, "stone_button", face="wall", facing="east", powered="false")
    return b.b


APIARY = (47, 2, 57, 10)
APIARY_STORE = (48, 0, 3)
KENNEL = (48, 14, 56, 20)
TROPHY = (-34, 8, -26, 16)  # door east
# pedestal tops (base frame); the mod puts a trophy block on each once its advancement is done
TROPHY_SPOTS = [(-33, 2, 9), (-31, 2, 9), (-29, 2, 9), (-27, 2, 9), (-33, 2, 15), (-31, 2, 15), (-29, 2, 15), (-27, 2, 15),
                (-33, 2, 12), (-30, 2, 12)]


def apiary(style, level):
    """Apiary add-on: a flower meadow behind a low fence with bee nests on posts; level 2 adds beehives and a
    campfire whose smoke keeps the bees calm when you harvest."""
    s = STYLES[style]
    b = B()
    w = s["wood"]
    x0, z0, x1, z1 = APIARY
    flowers = ["poppy", "dandelion", "cornflower", "oxeye_daisy", "allium", "azure_bluet", "lily_of_the_valley"]
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            if edge:
                if (x, z) == ((x0 + x1) // 2, z1):
                    b.put(x, 0, z, w + "_fence_gate", facing="south", in_wall="false", open="false", powered="false")
                else:
                    b.put(x, 0, z, w + "_fence")
            elif (x * 5 + z * 3) % 3 != 0:
                b.put(x, -1, z, "grass_block", snowy="false")  # the meadow's own soil: flowers can't stand on sand
                b.put(x, 0, z, flowers[(x * 7 + z) % len(flowers)])
    for x, z in ((x0 + 2, z0 + 2), (x1 - 2, z0 + 2)):
        b.put(x, 0, z, w + "_fence")
        b.put(x, 1, z, w + "_fence")
        b.put(x, 2, z, "bee_nest", facing="south", honey_level="0")
    b.put(*APIARY_STORE, "barrel", facing="up", open="false")
    b.put(x1 - 1, 0, z0 + 1, w + "_slab", type="top", waterlogged="false")   # the beekeeper's bench: honey and a candle
    b.put(x1 - 1, 1, z0 + 1, "honey_block")
    b.put(x1 - 2, 0, z0 + 1, w + "_slab", type="top", waterlogged="false")
    b.put(x1 - 2, 1, z0 + 1, "candle", candles="2", lit="true", waterlogged="false")
    if level >= 2:
        for x in (x0 + 3, x0 + 5, x0 + 7):
            b.put(x, 0, z1 - 2, "beehive", facing="south", honey_level="0")
            if x == x0 + 5:
                b.put(x, -1, z1 - 3, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
                b.b.pop((x, 0, z1 - 3), None)
    return b.b


def kennel(style, level):
    """Kennel add-on: a small timber shelter for the kingdom's pets (dog, then cat, then parrot) with a bowl,
    a bed and a perch. The pets themselves are spawned and tamed to the lord by the mod."""
    m = mats(style)
    s = STYLES[style]
    b = B()
    w = s["wood"]
    x0, z0, x1, z1 = KENNEL
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if (x + z) % 3 == 0:
                b.put(x, -1, z, "podzol", snowy="false")
            if x in (x0, x1) and z in (z0, z1):
                for y in range(0, 3):
                    b.put(x, y, z, m["corner"], axis="y")
    small_roof(b, style, x0 - 1, x1 + 1, z1 + 1, z0 - 1, 3)
    for x in range(x0 + 1, x1):             # the back wall reaches up to the roof
        for y in range(0, 8):
            if y > 1 and (x, y, z0) in b.b:
                break
            b.put(x, y, z0, w + "_planks")
    b.put(x0 + 2, 0, z0 + 2, "{color}_carpet")
    b.put(x0 + 3, 0, z0 + 2, "cauldron")
    b.put(x0 + 2, 2, z0 + 1, "lantern", hanging="true", waterlogged="false")
    if level >= 2:
        b.put(x1 - 2, 0, z0 + 2, "{color}_bed", facing="north", part="head", occupied="false")
        b.put(x1 - 2, 0, z0 + 3, "{color}_bed", facing="north", part="foot", occupied="false")
    if level >= 3:
        b.put(x1 - 1, 0, z1 - 1, w + "_fence")
        b.put(x1 - 1, 1, z1 - 1, w + "_fence")
        b.put(x1 - 1, 2, z1 - 1, w + "_fence")
    return b.b


def trophy_hall(style, level):
    """Trophy hall: a stone hall with pedestals along the walls. Each pedestal shows a trophy once the lord has
    reached its milestone (dragon head, wither skull, beacon, netherite, ...). Level 2 adds banners and lanterns."""
    m = mats(style)
    b = B()
    x0, z0, x1, z1 = TROPHY
    hall(b, style, x0, z0, x1, z1, 5, "s", kind="stone", floor="polished_andesite")
    for x, y, z in TROPHY_SPOTS:
        b.put(x, 0, z, "polished_deepslate")
        b.put(x, 1, z, "polished_deepslate_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
        b.put(x, y, z, "air")
    for x in range(x0 + 1, x1):
        if x % 2 == 0:
            b.put(x, 0, (z0 + z1) // 2 + 1, "{color}_carpet")
    b.put((x0 + x1) // 2, 4, (z0 + z1) // 2, "lantern", hanging="true", waterlogged="false")
    if level >= 2:
        for x in (x0 + 2, x1 - 2):
            b.put(x, 4, z0 + 1, "{color}_wall_banner", facing="south")
            b.put(x, 3, z1 - 1, "lantern", hanging="true", waterlogged="false")
    return b.b


JAIL = (27, 76, 37, 84)  # door north (user, 2026-11-25: there should be a jail)


def jail(style, level):
    """The jail: a stone hall by the barracks with a guard room at the door (a desk, the keys on a chain, a barrel)
    and three cells behind iron bars, each with a bunk of hay and a bucket. Level 2: stocks in front of the door."""
    b = B()
    x0, z0, x1, z1 = JAIL
    w = STYLES[style]["wood"]
    hall(b, style, x0, z0, x1, z1, 5, "n", kind="stone", floor="polished_andesite", sign=True)
    wall = WALLMAT[style]["main"]
    zb = z1 - 4                                   # the cells' fronts
    for x in range(x0 + 1, x1):
        for y in (1, 2):
            if x in (x0 + 4, x0 + 7):             # the walls between the cells
                for z in range(zb, z1):
                    b.put(x, y, z, wall)
            elif x in (x0 + 2, x0 + 5, x0 + 9) and y <= 2:
                b.put(x, y, zb, f"{w}_door", facing="north", half="lower" if y == 1 else "upper", hinge="left", open="false", powered="false")
            else:
                b.put(x, y, zb, "iron_bars", north="false", south="false", east="true", west="true", waterlogged="false")
    for cx in (x0 + 2, x0 + 5, x0 + 8):
        b.put(cx, 1, z1 - 1, "hay_block", axis="x")
        if cx + 1 not in (x0 + 4, x0 + 7):
            b.put(cx + 1, 1, z1 - 1, "cauldron")
    # the guard room
    b.put(x0 + 2, 1, z0 + 2, f"{w}_fence")
    b.put(x0 + 2, 2, z0 + 2, f"{w}_pressure_plate", powered="false")
    b.put(x0 + 3, 1, z0 + 2, f"{w}_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
    b.put(x1 - 1, 1, z0 + 1, "barrel", facing="up", open="false")
    b.put(x1 - 1, 2, z0 + 1, "lantern", hanging="false", waterlogged="false")
    b.put(x1 - 2, 3, z0 + 1, "iron_chain", axis="y", waterlogged="false")
    b.put((x0 + x1) // 2, 4, (z0 + zb) // 2, "lantern", hanging="true", waterlogged="false")
    if level >= 2:                                # the stocks by the door
        for x in (x0 - 3, x0 - 1):
            b.put(x, 0, z0 - 3, f"{w}_fence")
        b.put(x0 - 2, 0, z0 - 3, f"{w}_trapdoor", facing="north", half="top", open="false", powered="false", waterlogged="false")
        b.put(x0 - 3, 1, z0 - 3, f"{w}_slab", type="bottom", waterlogged="false")
        b.put(x0 - 2, 1, z0 - 3, f"{w}_slab", type="bottom", waterlogged="false")
        b.put(x0 - 1, 1, z0 - 3, f"{w}_slab", type="bottom", waterlogged="false")
    return b.b


# The tilting yard inside the walls (user, 2026-11-25: tournaments also inside the castle): a smaller list north of
# the keep, a tilt with a lane each side, a low fence round it, a stand on the south side and banners at the ends.
LISTS = (-30, -38, 3, -27)


def lists_yard(style, level):
    b = B()
    x0, z0, x1, z1 = LISTS
    w = STYLES[style]["wood"]
    log = MAT[style]["log"]
    tz = (z0 + z1) // 2 - 1
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            b.put(x, -1, z, "coarse_dirt" if abs(z - tz) <= 2 and x0 + 3 <= x <= x1 - 3 else "grass_block", snowy="false")
    for x in range(x0 + 4, x1 - 3):               # the tilt
        b.put(x, 0, tz, f"{w}_fence")
        if x % 4 == 0:
            b.put(x, 1, tz, f"{w}_fence")
    for x in range(x0 + 1, x1):                   # the fence round the lists, open at the ends
        for z in (z0 + 1, z1 - 3):
            if x not in (x0 + 1, x1 - 1):
                b.put(x, 0, z, f"{w}_fence")
    for x in range(x0 + 8, x1 - 7):               # the stand: two steps of benches facing the tilt
        b.put(x, 0, z1 - 1, f"{w}_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
        b.put(x, 0, z1, f"{w}_planks")
        b.put(x, 1, z1, f"{w}_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
    for x, z in ((x0 + 1, z0 + 1), (x1 - 1, z0 + 1), (x0 + 1, z1 - 3), (x1 - 1, z1 - 3)):
        for y in range(0, 4):
            b.put(x, y, z, log, axis="y")
        b.put(x, 4, z, "{color}_banner", rotation="0")
    return b.b


ROYAL = (22, -42, 38, -30)  # the lord's own house, north-east of the keep; door south


def royal_house(style, level):
    """The lord's own house: the biggest house of the settlement, two storeys of stone and timber. Downstairs a hall
    with a hearth, a long table and a library wall; a real staircase leads up to the bedchamber with a double bed,
    wardrobes and a writing desk. Level 2 furnishes it richly: carpets, more books, banners and gold."""
    b = B()
    w = STYLES[style]["wood"]
    x0, z0, x1, z1 = ROYAL
    cx = (x0 + x1) // 2
    hearth = (x1 - 1, z0 + 6)
    hall(b, style, x0, z0, x1, z1, 9, "s", kind="stone", base_h=4, chimney=hearth, windows_back=False)
    # the upper floor, open over the staircase along the west wall
    steps = [(x0 + 1, z1 - 2 - i) for i in range(5)]
    for x in range(x0 + 1, x1):
        for z in range(z0 + 1, z1):
            if (x, z) == hearth:
                continue
            b.put(x, 5, z, "air" if (x, z) in steps else w + "_planks")
    for i, (x, z) in enumerate(steps):
        b.put(x, 1 + i, z, w + "_stairs", facing="north", **ST)
        for y in range(1, 1 + i):
            b.put(x, y, z, w + "_planks")
    for z in range(z1 - 6, z1 - 1):  # a rail beside the stairwell upstairs
        b.put(x0 + 2, 6, z, w + "_fence")
    # downstairs: the hall
    b.put(hearth[0] - 1, 1, hearth[1], "campfire", facing="west", lit="true", signal_fire="false", waterlogged="false")
    for z in (hearth[1] - 1, hearth[1] + 1):
        b.put(hearth[0], 1, z, "stone_bricks")
    for z in range(z1 - 1, z0 + 3, -1):
        b.put(cx, 1, z, "{color}_carpet")
    for x in range(cx + 3, cx + 6):  # the long table with benches
        b.put(x, 1, z0 + 6, w + "_slab", type="top", waterlogged="false")
        b.put(x, 1, z0 + 5, w + "_stairs", facing="north", **ST)
        b.put(x, 1, z0 + 7, w + "_stairs", facing="south", **ST)
    for x in range(x0 + 2, cx - 1):  # the library wall
        b.put(x, 1, z0 + 1, "bookshelf")
        b.put(x, 2, z0 + 1, "bookshelf")
    b.put(cx - 1, 1, z0 + 1, "lectern", facing="south", has_book="false", powered="false")
    for x in (x1 - 1, x1 - 2):
        b.put(x, 1, z0 + 1, "chest", facing="south", type="single", waterlogged="false")
    b.put(x1 - 1, 1, z1 - 1, "barrel", facing="up", open="false")
    b.put(x1 - 2, 1, z1 - 1, "crafting_table")
    b.put(x1 - 3, 1, z1 - 1, "furnace", facing="north", lit="false")
    for x in (cx - 4, cx + 4):
        b.put(x, 4, (z0 + z1) // 2, "lantern", hanging="true", waterlogged="false")
    # upstairs: the bedchamber
    for x in (cx, cx + 1):
        b.put(x, 6, z0 + 1, "{color}_bed", facing="north", part="head", occupied="false")
        b.put(x, 6, z0 + 2, "{color}_bed", facing="north", part="foot", occupied="false")
    for x in (cx - 1, cx + 2):
        b.put(x, 6, z0 + 1, "bookshelf")
        b.put(x, 7, z0 + 1, "lantern", hanging="false", waterlogged="false")
    for x in range(cx - 1, cx + 3):
        for z in range(z0 + 3, z0 + 6):
            b.put(x, 6, z, "{color}_carpet")
    for z in (z1 - 2, z1 - 3):
        b.put(x1 - 1, 6, z, "chest", facing="west", type="single", waterlogged="false")
    b.put(x1 - 1, 6, z0 + 2, "lectern", facing="west", has_book="false", powered="false")
    b.put(x1 - 1, 6, z0 + 1, "bookshelf")
    for x in range(x0 + 1, x1):             # a collar beam under the roof carries the chamber's lanterns
        if (x, 10, (z0 + z1) // 2) not in b.b:
            b.put(x, 10, (z0 + z1) // 2, "dark_oak_log", axis="x")
    b.put(cx, 9, (z0 + z1) // 2, "lantern", hanging="true", waterlogged="false")
    if level >= 2:
        for x in range(x0 + 4, cx - 1):
            b.put(x, 6, z0 + 1, "bookshelf")
            b.put(x, 7, z0 + 1, "bookshelf")
        b.put(x0 + 3, 6, z0 + 1, "enchanting_table")
        for x in range(cx - 3, cx + 5):
            for z in range(z0 + 6, z0 + 9):
                if (x, 6, z) not in b.b and (x, z) != hearth:
                    b.put(x, 6, z, "{color}_carpet")
        for z in (z0 + 2, z1 - 2):
            b.put(x1 - 1, 1, z, "gold_block")
            b.put(x1 - 1, 2, z, "lantern", hanging="false", waterlogged="false")
        b.put(x0 + 3, 1, z1 - 1, "jukebox", has_record="false")
        b.put(x0 + 4, 1, z1 - 1, "anvil", facing="north")
        for x in (cx - 5, cx + 5):
            if (x, 6, z1 + 1) not in b.b:
                b.put(x, 6, z1 + 1, "{color}_wall_banner", facing="south")
        for x in (cx - 4, cx + 4):
            b.put(x, 9, (z0 + z1) // 2, "lantern", hanging="true", waterlogged="false")
    return b.b


# ---------------- the other vanilla systems: one building each, with a worker (spawned by the mod) ----------------
# rect = (x0, z0, x1, z1), door side 'n' or 's'; store = barrel position; worker stands at the centre
SHOPS = {
    "tavern": ((22, -24, 34, -14), "s"),
    "market": ((39, -24, 53, -16), "s"),
    "cartographer": ((58, -22, 66, -14), "s"),
    "music": ((-42, -28, -32, -20), "s"),
    "workshop": ((-46, 30, -38, 38), "n"),
    "armorer": ((-24, 38, -16, 44), "n"),
    "tannery": ((26, 38, 34, 44), "n"),
    "archaeology": ((58, 24, 68, 32), "n"),
    "mine": ((61, 2, 69, 10), "s"),
    "nether": ((-47, 4, -39, 12), "s"),
    # the production chains (wave 3): a craft row along the north of the town, the smelter and the saddler near the
    # square's east, the herb garden's shed in the south-west (garden around it), the windmill on the west side
    "bakery": ((-72, -84, -62, -76), "s"),
    "weaver": ((-55, -84, -45, -76), "s"),
    "dyehouse": ((-38, -84, -28, -76), "s"),
    "carpenter": ((-21, -84, -11, -76), "s"),
    "sawmill": ((21, -84, 31, -76), "s"),
    "smelter": ((87, 75, 97, 83), "n"),
    "saddler": ((31, 34, 41, 42), "n"),
    "herbs": ((-87, 80, -81, 84), "n"),
    "mill": ((-106, 36, -100, 42), "n"),
}
CHAINS = ("bakery", "weaver", "dyehouse", "carpenter", "sawmill", "smelter", "saddler", "herbs", "mill")


def shop_store(name):
    (x0, z0, x1, z1), door = SHOPS[name]
    return (x0 + 1, 0, z0 + 1 if door == "s" else z1 - 1)


def upper_floor(b, x0, z0, x1, z1, y, ladder_x, ladder_z):
    """A plank floor at height y inside the walls, with a ladder hole; the ladder leans on the inner wall to the west."""
    for x in range(x0 + 1, x1):
        for z in range(z0 + 1, z1):
            b.put(x, y, z, "spruce_planks")
    for yy in range(1, y + 1):
        b.put(ladder_x, yy, ladder_z, "ladder", facing="east", waterlogged="false")


def inn_inside(b, level, W):
    """Inside of the inn, shared by every style (W: the style's materials): the tap room with hearth, casks, bar,
    tables and shelves; from level 2 the cellar under it (hatch, casks, copper chest, shelves); from level 3 a
    real stair up to three guest rooms. Footprint, door, store and chimney position are the same in every style."""
    x0, z0, x1, z1 = 22, -24, 34, -14
    fz, cx, gh = -15, 28, 4
    chx, chz = 32, z0 + 1
    upper = level >= 3
    # ---- inside, ground floor: the tap room ----
    back = z0 + 1
    for x in range(x0 + 1, x1):            # floor: planks with a border of stripped logs
        for z in range(z0 + 1, fz):
            if x in (x0 + 1, x1 - 1) or z in (z0 + 1, fz - 1):
                b.put(x, 0, z, W["border"], axis="z" if x in (x0 + 1, x1 - 1) else "x")
    b.put(*shop_store("tavern"), "barrel", facing="up", open="false")
    # hearth: fire in the chimney's mouth, stone cheeks, a mantel with pots and candles, firewood stacked beside it
    b.put(chx, 1, chz, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    b.put(chx - 1, 1, chz, "smoker", facing="south", lit="true")
    b.put(chx + 1, 1, chz, W["hearth"])
    b.put(chx + 1, 2, chz, W["hearth"])
    b.put(chx - 1, 2, chz, W["hearth"])
    for x in (chx - 1, chx + 1):            # the mantel
        b.put(x, 3, chz, W["hearth_stairs"], facing="south", half="top", shape="straight", waterlogged="false")
    b.put(chx, 3, chz + 1, W["hearth_slab"], type="top", waterlogged="false")   # the hood over the fire
    b.put(chx - 1, 4, chz, "candle", candles="2", lit="true", waterlogged="false")
    b.put(chx + 1, 4, chz, "decorated_pot", facing="south", cracked="false", waterlogged="false")
    b.put(chx, 0, chz + 1, W["hearth"])
    for y in (1, 2):
        b.put(x1 - 1, y, back + 1, W["firewood"], axis="x")
    # casks on the back wall, the kingdom's banner over them
    for x in (24, 25, 26):
        b.put(x, 1, back, "barrel", facing="south", open="false")
        b.put(x, 2, back, "barrel", facing="south", open="false")
    b.put(25, 3, back, "{color}_wall_banner", facing="south")
    # the bar: a counter of casks and planks, and what an innkeeper keeps on it
    for x in range(23, 27):
        b.put(x, 1, back + 2, "barrel" if x < 26 else W["planks"], **(dict(facing="up", open="false") if x < 26 else {}))
    b.put(23, 2, back + 2, "brewing_stand", has_bottle_0="true", has_bottle_1="false", has_bottle_2="true")
    b.put(24, 2, back + 2, "candle", candles="3", lit="true", waterlogged="false")
    b.put(25, 2, back + 2, "decorated_pot", facing="south", cracked="false", waterlogged="false")
    b.put(26, 2, back + 2, W["pot"])
    # tables of casks with a candle each, benches on both sides
    for tx, tz in ((28, -18), (31, -18), (30, -21)):
        b.put(tx, 1, tz, "barrel", facing="up", open="false")
        b.put(tx, 2, tz, "candle", candles=str(1 + (tx + tz) % 3), lit="true", waterlogged="false")
        b.put(tx - 1, 1, tz, W["stairs"], facing="east", **ST)
        b.put(tx + 1, 1, tz, W["stairs"], facing="west", **ST)
    # shelves along the east wall (the 1.21.9 shelf block), a lectern with the bill of fare by the door
    for z in (-19, -18, -17):
        b.put(x1 - 1, 2, z, W["shelf"], facing="west")
    b.put(25, 1, fz - 1, "lectern", facing="south", has_book="false", powered="false")
    b.put(cx, 1, fz - 1, W["mat"])       # a mat inside the door
    for x in (26, 30):        # tie beams carry the lanterns
        for z in range(z0 + 1, fz):
            b.put(x, gh, z, W["beam"], axis="z")
        b.put(x, gh - 1, -19, W["lantern"], hanging="true", waterlogged="false")
    # ---- level 2: the cellar under the tap room, down through a hatch: casks, a copper chest, shelves ----
    if level >= 2:
        cy0, cy1 = -5, -1                    # floor and ceiling of the cellar
        for x in range(x0, x1 + 1):
            for z in range(z0, fz + 1):
                wall = x in (x0, x1) or z in (z0, fz)
                for y in range(cy0, cy1 + 1):
                    if wall or y == cy0:
                        b.put(x, y, z, pick(W["cellar"], x, y, z))
                    elif y == cy1:
                        b.put(x, y, z, W["border"] if x % 3 == 0 else W["planks"], **({"axis": "z"} if x % 3 == 0 else {}))
                    else:
                        b.put(x, y, z, "air")
        hx, hz_ = x1 - 1, fz - 1             # the hatch and its ladder in the front corner
        b.put(hx, 0, hz_, W["trapdoor"], facing="north", half="top", open="true", powered="false", waterlogged="false")
        b.put(hx, cy1, hz_, "air")
        for y in range(cy0 + 1, cy1 + 1):
            b.put(hx, y, hz_, "ladder", facing="north", waterlogged="false")
        for x in range(x0 + 2, x1 - 1):     # casks along the back, two high
            for y in (cy0 + 1, cy0 + 2):
                b.put(x, y, z0 + 1, "barrel", facing="south", open="false")
        for z in range(z0 + 2, fz - 2):      # and along the west wall
            b.put(x0 + 1, cy0 + 1, z, "barrel", facing="east", open="false")
        for z in range(z0 + 3, z0 + 7):      # shelves on the east wall
            b.put(x1 - 1, cy0 + 2, z, W["shelf"], facing="west")
        b.put(x0 + 1, cy0 + 1, fz - 1, "copper_chest", facing="east", type="single", waterlogged="false")
        b.put(x0 + 1, cy0 + 1, z0 + 1, "water_cauldron", level="3")
        b.put(x1 - 1, cy0 + 1, z0 + 1, "hay_block", axis="y")
        b.put(x1 - 1, cy0 + 1, z0 + 2, "copper_golem_statue")
        b.put(x0 + 1, cy1 - 1, z0 + 1, "cobweb")
        b.put(28, cy0 + 1, -19, "barrel", facing="up", open="false")    # a tasting table
        b.put(28, cy0 + 2, -19, "candle", candles="3", lit="true", waterlogged="false")
        for lx, lz in ((25, -20), (31, -20)):
            b.put(lx, cy1 - 1, lz, "copper_lantern", hanging="true", waterlogged="false")
        if W.get("still"):   # a copper pot still for the house whisky
            b.put(31, cy0 + 1, -18, "cut_copper")
            b.put(31, cy0 + 2, -18, "copper_bulb", lit="true", powered="false")
            b.put(30, cy0 + 1, -18, "cauldron")
            b.put(32, cy0 + 1, -18, "copper_grate", waterlogged="false")
    # ---- level 3: a stair and the guest rooms upstairs ----
    if upper:
        fy = gh + 2
        # a straight stair along the west wall, casks stored under it, a railing round the opening upstairs
        sx = x0 + 1
        for i, z in enumerate((-17, -18, -19, -20, -21)):   # five steps: the last one up to the guest floor
            b.put(sx, 1 + i, z, W["stairs"], facing="north", **ST)
            for y in range(1, 1 + i):
                if z != -21:
                    b.put(sx, y, z, "barrel", facing="east", open="false")
            for y in range(2 + i, 5 + i):        # head room: the opening in the floor above runs over the steps
                if y <= gh + 1:
                    b.put(sx, y, z, "air")
        for z in (-18, -19, -20, -21):
            b.put(sx + 1, fy, z, W["fence"])
        # three rooms along the back, divided by plank walls; each with a bed, a chest at its foot, a night stand
        for dxw in (27, 30):                  # partitions run up to the roof or ceiling
            for z in range(z0 + 1, z0 + 4):
                for y in range(fy, fy + 8):
                    if y >= fy + 3 and (dxw, y, z) in b.b:
                        break
                    b.put(dxw, y, z, W["planks"])
        for bx in (25, 28, 31):
            b.put(bx, fy, back, "{color}_bed", facing="north", part="head", occupied="false")
            b.put(bx, fy, back + 1, "{color}_bed", facing="north", part="foot", occupied="false")
            b.put(bx, fy, back + 2, "chest", facing="south", type="single", waterlogged="false")
            stand = bx + 1 if bx + 1 != chx else bx + 2
            b.put(stand, fy, back, "barrel", facing="up", open="false")
            b.put(stand, fy + 1, back, "candle", candles="1", lit="true", waterlogged="false")
            b.put(bx, fy, back + 3, "{color}_carpet")
            b.put(bx, fy + 2, back, W["shelf"], facing="south")
        # a seat in the oriel, a small table by the stair
        if W.get("oriel_seat"):
            b.put(cx, fy, z1, W["stairs"], facing="north", **ST)
        b.put(x0 + 2, fy, -17, "barrel", facing="up", open="false")
        b.put(x0 + 2, fy + 1, -17, W["pot"])
        b.put(x0 + 3, fy, -17, W["stairs"], facing="west", **ST)
        for z in range(z0 + 1, fz):           # a tie beam across the guest floor carries its lantern
            b.put(cx, gh + 6, z, W["beam"], axis="z")
        b.put(cx, gh + 5, -19, W["lantern"], hanging="true", waterlogged="false")


TEMPERATE_INN = dict(planks="spruce_planks", stairs="spruce_stairs", fence="spruce_fence", shelf="spruce_shelf", trapdoor="spruce_trapdoor",
                     border="stripped_spruce_log", firewood="spruce_log", beam="dark_oak_log", lantern="lantern", mat="brown_carpet",
                     pot="potted_fern", hearth="stone_bricks", hearth_stairs="stone_brick_stairs", hearth_slab="stone_brick_slab",
                     cellar=("cobblestone", "stone_bricks", "mossy_cobblestone", "andesite", "tuff_bricks"), oriel_seat=True)


# ---------------------------------------------------------------- the inn in the other regions' styles
# Same footprint, door, store, chimney and inside plan as the German inn (inn_inside); the shell follows the
# region's own building tradition (see each function).

FROZEN_INN = dict(planks="spruce_planks", stairs="spruce_stairs", fence="spruce_fence", shelf="spruce_shelf", trapdoor="spruce_trapdoor",
                  border="stripped_spruce_log", firewood="birch_log", beam="stripped_dark_oak_log", lantern="lantern", mat="white_carpet",
                  pot="potted_spruce_sapling", hearth="cobblestone", hearth_stairs="cobblestone_stairs", hearth_slab="cobblestone_slab",
                  cellar=("cobblestone", "mossy_cobblestone", "cobbled_deepslate", "andesite"))
ARID_INN = dict(planks="acacia_planks", stairs="acacia_stairs", fence="acacia_fence", shelf="acacia_shelf", trapdoor="acacia_trapdoor",
                border="stripped_acacia_log", firewood="acacia_log", beam="stripped_acacia_log", lantern="copper_lantern", mat="red_carpet",
                pot="potted_cactus", hearth="smooth_sandstone", hearth_stairs="smooth_sandstone_stairs", hearth_slab="smooth_sandstone_slab",
                cellar=("sandstone", "cut_sandstone", "smooth_sandstone", "sandstone"))
HIGHLAND_INN = dict(planks="dark_oak_planks", stairs="dark_oak_stairs", fence="dark_oak_fence", shelf="dark_oak_shelf", trapdoor="dark_oak_trapdoor",
                    border="stripped_dark_oak_log", firewood="spruce_log", beam="dark_oak_log", lantern="lantern", mat="red_carpet",
                    pot="potted_allium", hearth="stone_bricks", hearth_stairs="stone_brick_stairs", hearth_slab="stone_brick_slab",
                    cellar=("cobblestone", "stone", "andesite", "mossy_cobblestone", "stone_bricks"), still=True)
WILD_INN = dict(planks="jungle_planks", stairs="jungle_stairs", fence="bamboo_fence", shelf="jungle_shelf", trapdoor="bamboo_trapdoor",
                border="stripped_jungle_log", firewood="jungle_log", beam="stripped_jungle_log", lantern="lantern", mat="green_carpet",
                pot="potted_bamboo", hearth="mud_bricks", hearth_stairs="mud_brick_stairs", hearth_slab="mud_brick_slab",
                cellar=("mossy_cobblestone", "cobblestone", "mud_bricks", "packed_mud"))

INN = dict(x0=22, z0=-24, x1=34, z1=-14, fz=-15, cx=28, gh=4)


def gable_roof(b, x_lo, x_hi, front, back, base, rises, block, stair, ridge):
    """A gabled roof over x_lo..x_hi, ridge along x, from the front eave row to the back eave row. Row i (from each
    eave) has its stair at base + sum(rises[:i]), with full blocks under it down to the row before. block/stair are
    callables (x, y, z, i) -> block name, so rows can change material. Returns (top of each row, lowest block of
    each row, ridge row, ridge height)."""
    rows = front - back + 1
    half = rows // 2
    hz = {i: base + sum(rises[:i]) for i in range(half + 1)}
    top, low = {}, {}
    for x in range(x_lo, x_hi + 1):
        for i in range(half):
            for z, facing in ((front - i, "north"), (back + i, "south")):
                lo = hz[i - 1] + 1 if i else hz[i]
                for y in range(lo, hz[i]):
                    b.put(x, y, z, block(x, y, z, i))
                b.put(x, hz[i], z, stair(x, hz[i], z, i), facing=facing, **ST)
                top[z], low[z] = hz[i], lo
        zc = back + half
        for y in range(hz[half - 1] + 1, hz[half] + 1):
            b.put(x, y, zc, block(x, y, zc, half))
        b.put(x, hz[half] + 1, zc, ridge, type="bottom", waterlogged="false")
        top[zc], low[zc] = hz[half] + 1, hz[half - 1] + 1
    return top, low, back + half, hz[half] + 1


def nordic_inn(style, level):
    """The inn of the cold lands, after Norwegian log houses (laftehus), the stabbur storehouses with their upper
    gallery (svalgang) and the crossed carved bargeboards (vindskier) of old Nordic gables.
    Log walls of stripped and barked spruce in courses, their ends crossing out at the front corners; a boulder
    footing; a steep roof of spruce and dark oak shingles; vertical-board gables; a porch with carved posts.
    Level 3: an upper storey with a gallery along the front under the eaves."""
    b = B()
    I = INN
    x0, z0, x1, z1, fz, cx, gh = I["x0"], I["z0"], I["x1"], I["z1"], I["fz"], I["cx"], I["gh"]
    upper = level >= 3
    BOULDER = ("cobblestone", "mossy_cobblestone", "cobbled_deepslate", "andesite", "cobblestone")

    def logs(y0, y1):
        for y in range(y0, y1 + 1):
            bark = y % 2 == 0
            for x in range(x0, x1 + 1):
                for z in (z0, fz):
                    b.put(x, y, z, "spruce_log" if bark else "stripped_spruce_log", axis="z" if x in (x0, x1) and y % 2 else "x")
            for z in range(z0 + 1, fz):
                for x in (x0, x1):
                    b.put(x, y, z, "spruce_log" if bark else "stripped_spruce_log", axis="z")
            if y % 2:   # the log ends cross out at the front corners
                for x in (x0, x1):
                    b.put(x, y, z1, "stripped_spruce_log", axis="z")

    for x in range(x0, x1 + 1):
        for z in range(z0, fz + 1):
            edge = x in (x0, x1) or z in (z0, fz)
            b.put(x, 0, z, pick(BOULDER, x, 0, z) if edge else "spruce_planks")
    logs(1, gh)
    # windows: small, framed, with dark shutters; the door in a carved frame
    for wx in (24, 25, 31, 32):
        for y in (2, 3):
            b.put(wx, y, fz, "glass_pane", **PANE_X)
    for wx in (23, 26, 30, 33):
        b.put(wx, 2, z1, "dark_oak_trapdoor", facing="south", half="bottom", open="true", powered="false", waterlogged="false")
        b.put(wx, 3, z1, "dark_oak_trapdoor", facing="south", half="bottom", open="true", powered="false", waterlogged="false")
    for z in (-21, -18):
        for xx in (x0, x1):
            b.put(xx, 2, z, "glass_pane", **PANE_Z)
    for half, y in (("lower", 1), ("upper", 2)):
        b.put(cx, y, fz, "dark_oak_door", facing="south", half=half, hinge="left", open="false", powered="false")
    for xx in (cx - 1, cx + 1):
        for y in (1, 2, 3):
            b.put(xx, y, fz, "stripped_dark_oak_log", axis="y")
    b.put(cx, 3, fz, "dark_oak_planks")
    # porch: a plank deck, carved posts with brackets carrying the eaves
    for x in range(x0 + 1, x1):
        b.put(x, 0, z1, "spruce_planks")
    b.put(cx, 0, z1, "spruce_stairs", facing="north", **ST)
    for px in (x0 + 1, cx - 2, cx + 2, x1 - 1):
        for y in range(1, gh + 1):
            b.put(px, y, z1, "stripped_spruce_log", axis="y")
        b.put(px - 1, gh, z1, "spruce_stairs", facing="east", half="top", shape="straight", waterlogged="false")
        b.put(px + 1, gh, z1, "spruce_stairs", facing="west", half="top", shape="straight", waterlogged="false")
    if upper:
        floor_y = gh + 1
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if x0 < x < x1 and z0 < z < fz or z == z1:
                    b.put(x, floor_y, z, "spruce_planks")
                else:
                    b.put(x, floor_y, z, "spruce_log", axis="x")
        logs(floor_y + 1, floor_y + 4)
        for x in (x0, x1):      # no crossing ends up here: the gallery runs past
            for y in range(floor_y + 1, floor_y + 5):
                b.put(x, y, z1, "air")
        # the gallery: railing, posts, a door out from the guest floor
        for x in range(x0, x1 + 1):
            if x in (x0, cx, x1):
                for y in range(floor_y + 1, floor_y + 5):
                    b.put(x, y, z1, "stripped_spruce_log", axis="y")
            else:
                b.put(x, floor_y + 1, z1, "spruce_fence")
        for half, y in (("lower", floor_y + 1), ("upper", floor_y + 2)):
            b.put(cx - 2, y, fz, "spruce_door", facing="south", half=half, hinge="left", open="false", powered="false")
        for wx in (25, 31, 32):
            for y in (floor_y + 2, floor_y + 3):
                b.put(wx, y, fz, "glass_pane", **PANE_X)
        for wx in (24, 27, 29):
            for y in (floor_y + 2, floor_y + 3):
                b.put(wx, y, z0, "glass_pane", **PANE_X)
        wall_top = floor_y + 4
    else:
        wall_top = gh
    # roof: shingles, a course of spruce and one of dark oak; bargeboards crossing over the ridge
    base = wall_top + 1
    rises = [1, 2, 2, 1, 2, 1, 1, 1] if upper else [1] * 8
    shingle = lambda x, y, z, i: "spruce_stairs" if i % 2 == 0 else "dark_oak_stairs"
    board = lambda x, y, z, i: "spruce_planks" if i % 2 == 0 else "dark_oak_planks"
    top, low, zc, ridge = gable_roof(b, x0 - 1, x1 + 1, z1, z0 - 1, base, rises, board, shingle, "dark_oak_slab")
    for xv in (x0 - 1, x1 + 1):
        for z, y in top.items():
            if z != zc:
                b.put(xv, y, z, "dark_oak_stairs", facing="north" if z > zc else "south", **ST)
        for dz in (-1, 1):     # the crossed boards' ends rise over the ridge in a V (the vindskier)
            b.put(xv, ridge, zc + dz, "dark_oak_planks")
            b.put(xv, ridge + 1, zc + 2 * dz, "dark_oak_stairs", facing="north" if dz > 0 else "south", **ST)
    # gables of upright boards with a small window
    for xx in (x0, x1):
        for z in range(z0, fz + 1):
            for y in range(wall_top + 1, low.get(z, base)):
                b.put(xx, y, z, "stripped_spruce_log" if z % 2 else "spruce_planks", **({"axis": "y"} if z % 2 else {}))
        for y in (wall_top + 2, wall_top + 3):
            if low.get(-19, 0) > y:
                b.put(xx, y, -19, "glass_pane", **PANE_Z)
    # chimney of field stone
    for y in range(1, ridge + 2):
        b.put(32, y, z0 + 1, pick(BOULDER, 32, y, z0 + 1))
    b.put(32, ridge + 2, z0 + 1, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    if level >= 2:   # outside: a woodpile under the eaves, a bench, the sign on a post
        for x in (x1 - 2, x1 - 1):
            for y in (1, 2):
                b.put(x, y, z1, "birch_log", axis="z")
        b.put(x0 + 2, 1, z1, "spruce_stairs", facing="east", **ST)
        b.put(x0 + 3, 1, z1, "barrel", facing="up", open="false")
        b.put(x0 + 3, 2, z1, "potted_spruce_sapling")
        b.put(cx - 1, gh, z1, "lantern", hanging="true", waterlogged="false")
        b.put(cx + 1, gh, z1, "lantern", hanging="true", waterlogged="false")
        b.put(x1 - 2, 1, fz - 1, "{color}_banner", rotation="0")
    inn_inside(b, level, FROZEN_INN)
    return b.b


def moorish_inn(style, level):
    """The inn of the hot lands, after Moorish and Arab architecture: the Alhambra's horseshoe arches and tile dados
    (zellige), the wooden lattice screens of Cairo and Fez (mashrabiya), a portico of arches in front, a flat roof
    with stepped merlons. Level 3: an upper storey, a roof terrace with a shade awning, a white dome with a copper
    finial and a Persian wind tower (badgir)."""
    b = B()
    I = INN
    x0, z0, x1, z1, fz, cx, gh = I["x0"], I["z0"], I["x1"], I["z1"], I["fz"], I["cx"], I["gh"]
    upper = level >= 3
    PLASTER = ("smooth_sandstone", "smooth_sandstone", "smooth_sandstone", "sandstone")
    TILES = ("cyan_glazed_terracotta", "light_blue_glazed_terracotta", "white_glazed_terracotta", "cyan_glazed_terracotta")
    FACE = ("north", "east", "south", "west")

    def tile(x, y, z):
        b.put(x, y, z, pick(TILES, x // 2, y, z // 2), facing=FACE[(x + z) % 4])

    def walls(y0, y1, dado=False):
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                for z in range(z0, fz + 1):
                    if not (x in (x0, x1) or z in (z0, fz)):
                        continue
                    if dado and y == y0:
                        tile(x, y, z)
                    elif y == y1:
                        b.put(x, y, z, "chiseled_sandstone" if (x + z) % 4 == 0 else "cut_sandstone")
                    else:
                        b.put(x, y, z, pick(PLASTER, x, y, z))

    def lattice_window(x, y0, z, facing, pane):
        for y in (y0, y0 + 1):
            b.put(x, y, z, "acacia_trapdoor", facing=facing, half="bottom", open="true", powered="false", waterlogged="false")

    def merlons(y, cells):
        for i, (x, z) in enumerate(cells):
            b.put(x, y, z, "cut_sandstone")
            if i % 2 == 0:
                b.put(x, y + 1, z, "sandstone_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")

    ring = [(x, z0) for x in range(x0, x1 + 1)] + [(x1, z) for z in range(z0 + 1, fz + 1)] + \
           [(x, fz) for x in range(x1 - 1, x0 - 1, -1)] + [(x0, z) for z in range(fz - 1, z0, -1)]
    for x in range(x0, x1 + 1):
        for z in range(z0, fz + 1):
            b.put(x, 0, z, "cut_sandstone" if x in (x0, x1) or z in (z0, fz) else "acacia_planks")
    walls(1, gh, dado=True)
    # windows: mashrabiya screens in pointed arches
    for wx in (24, 25, 31, 32):
        lattice_window(wx, 2, fz, "south", PANE_X)
    b.put(24, 4, fz, "smooth_sandstone_stairs", facing="east", half="top", shape="straight", waterlogged="false")
    b.put(25, 4, fz, "smooth_sandstone_stairs", facing="west", half="top", shape="straight", waterlogged="false")
    b.put(31, 4, fz, "smooth_sandstone_stairs", facing="east", half="top", shape="straight", waterlogged="false")
    b.put(32, 4, fz, "smooth_sandstone_stairs", facing="west", half="top", shape="straight", waterlogged="false")
    for z in (-21, -18):
        for xx, f in ((x0, "west"), (x1, "east")):
            lattice_window(xx, 2, z, f, PANE_Z)
    # the door: a horseshoe arch framed in tiles
    for half, y in (("lower", 1), ("upper", 2)):
        b.put(cx, y, fz, "acacia_door", facing="south", half=half, hinge="left", open="false", powered="false")
    b.put(cx - 1, 3, fz, "smooth_sandstone_stairs", facing="east", half="top", shape="straight", waterlogged="false")
    b.put(cx + 1, 3, fz, "smooth_sandstone_stairs", facing="west", half="top", shape="straight", waterlogged="false")
    b.put(cx, 3, fz, "chiseled_sandstone")
    for xx in (cx - 2, cx + 2):
        for y in (1, 2, 3):
            tile(xx, y, fz)
    for xx in (cx - 1, cx + 1):
        for y in (1, 2):
            b.put(xx, y, fz, "cut_sandstone")
    # the portico: arches on slender columns in front, a flat roof over them
    cols = (x0, 25, 31, x1)
    for x in range(x0, x1 + 1):
        b.put(x, 0, z1, "smooth_sandstone")
        b.put(x, gh + 1, z1, "smooth_sandstone_slab", type="bottom", waterlogged="false")
        if x in cols:
            for y in range(1, gh + 1):
                b.put(x, y, z1, "sandstone_wall" if y < gh else "chiseled_sandstone", up="true", north="none", south="none",
                      east="none", west="none", waterlogged="false") if y < gh else b.put(x, y, z1, "chiseled_sandstone")
        else:
            b.put(x, gh, z1, "cut_sandstone")
    for a_, c_ in zip(cols, cols[1:]):
        b.put(a_ + 1, gh - 1, z1, "smooth_sandstone_stairs", facing="west", half="top", shape="straight", waterlogged="false")
        b.put(c_ - 1, gh - 1, z1, "smooth_sandstone_stairs", facing="east", half="top", shape="straight", waterlogged="false")
    b.put(cx, 0, z1, "smooth_sandstone_stairs", facing="north", **ST)
    # roof: flat, a ceiling of acacia beams under it, merlons round the edge
    roof_y = gh + 1
    if upper:
        for x in range(x0, x1 + 1):
            for z in range(z0, fz + 1):
                b.put(x, roof_y, z, "smooth_sandstone" if x in (x0, x1) or z in (z0, fz) else "acacia_planks")
        walls(roof_y + 1, roof_y + 4)
        for (x, z) in ring:
            tile(x, roof_y + 4, z)
        for wx in (24, 25, 31, 32):
            lattice_window(wx, roof_y + 2, fz, "south", PANE_X)
        for wx in (25, 31):
            lattice_window(wx, roof_y + 2, z0, "north", PANE_X)
        # a wooden mashrabiya oriel over the door
        for x in (cx - 1, cx, cx + 1):
            b.put(x, roof_y, z1, "acacia_slab", type="top", waterlogged="false")
            b.put(x, roof_y + 4, z1, "acacia_slab", type="bottom", waterlogged="false")
            for y in range(roof_y + 1, roof_y + 4):
                b.put(x, y, z1, "acacia_trapdoor", facing="south", half="bottom", open="true", powered="false", waterlogged="false")
            for y in range(roof_y + 1, roof_y + 4):
                b.put(x, y, fz, "air")
        roof_y += 5
    for x in range(x0, x1 + 1):
        for z in range(z0, fz + 1):
            b.put(x, roof_y, z, "smooth_sandstone")
    merlons(roof_y + 1, ring)
    if upper:   # roof terrace: a ladder up from the guest floor, an awning, a dome, a wind tower
        for y in range(roof_y - 4, roof_y + 1):
            b.put(x1 - 1, y, -17, "ladder", facing="west", waterlogged="false")
        for (px, pz) in ((24, -18), (27, -18), (24, -16), (27, -16)):
            for y in (roof_y + 1, roof_y + 2):
                b.put(px, y, pz, "acacia_fence")
        for x in range(24, 28):
            for z in range(-18, -15):
                b.put(x, roof_y + 3, z, "white_wool" if (x + z) % 2 else "light_blue_wool")
        dx, dz = 29, -20                     # the dome
        for y, r in ((roof_y + 1, 2), (roof_y + 2, 2), (roof_y + 3, 1), (roof_y + 4, 0)):
            for x in range(dx - r, dx + r + 1):
                for z in range(dz - r, dz + r + 1):
                    if r == 2 and abs(x - dx) == 2 and abs(z - dz) == 2:
                        continue
                    edge = abs(x - dx) == r or abs(z - dz) == r
                    if y == roof_y + 1:
                        b.put(x, y, z, "smooth_sandstone")
                    elif edge or r == 0:
                        if r == 0:
                            b.put(x, y, z, "smooth_sandstone")
                        else:
                            f = "north" if z - dz == -r else "south" if z - dz == r else "west" if x - dx == -r else "east"
                            inward = {"north": "south", "south": "north", "west": "east", "east": "west"}[f]
                            b.put(x, y, z, "smooth_sandstone_stairs", facing=inward, **ST)
        b.put(dx, roof_y + 5, dz, "lightning_rod", facing="up", powered="false", waterlogged="false")
        for y in range(roof_y + 1, roof_y + 7):   # the wind tower over the back-left corner
            for x in (x0 + 1, x0 + 2, x0 + 3):
                for z in (z0 + 1, z0 + 2, z0 + 3):
                    edge = x in (x0 + 1, x0 + 3) or z in (z0 + 1, z0 + 3)
                    if not edge:
                        continue
                    slot = y >= roof_y + 4 and y < roof_y + 6 and (x == x0 + 2 or z == z0 + 2)
                    b.put(x, y, z, "air" if slot else pick(PLASTER, x, y, z))
        for x in (x0 + 1, x0 + 2, x0 + 3):
            for z in (z0 + 1, z0 + 2, z0 + 3):
                b.put(x, roof_y + 7, z, "cut_sandstone")
        merlons(roof_y + 8, [(x0 + 1, z0 + 1), (x0 + 2, z0 + 1), (x0 + 3, z0 + 1), (x0 + 3, z0 + 2), (x0 + 3, z0 + 3),
                             (x0 + 2, z0 + 3), (x0 + 1, z0 + 3), (x0 + 1, z0 + 2)])
    # the chimney is a plain vent through the flat roof
    for y in range(1, roof_y + 3):
        b.put(32, y, z0 + 1, pick(PLASTER, 32, y, z0 + 1))
    b.put(32, roof_y + 3, z0 + 1, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    if level >= 2:   # under the portico: carpets, cushions, lanterns, plants
        for x in (x0 + 1, x0 + 2, x1 - 2, x1 - 1):
            b.put(x, 1, z1, "orange_carpet" if x % 2 else "red_carpet")
        for x in (cx - 2, cx + 2):
            b.put(x, gh - 1, z1, "copper_lantern", hanging="true", waterlogged="false")
        for x in (x0 + 2, x1 - 2):
            b.put(x, gh - 1, z1, "copper_lantern", hanging="true", waterlogged="false")
        b.put(x1 - 1, 1, z1, "decorated_pot", facing="south", cracked="false", waterlogged="false")
        b.put(x0 + 1, 1, z1, "potted_flowering_azalea_bush")
        b.put(x1 - 2, 1, fz - 1, "{color}_banner", rotation="0")
    inn_inside(b, level, ARID_INN)
    return b.b


def highland_inn(style, level):
    """The inn of the highlands, after Scottish tower houses and old coaching inns (Craigievar, Eilean Donan, the
    villages of the Highlands): rubble stone walls with dressed quoins and window margins, crow-stepped gables, a slate
    roof, chimney stacks on the gables. Level 3: a harled (lime-washed) upper storey with corbelled corner turrets
    (bartizans) under candle-snuffer roofs."""
    b = B()
    I = INN
    x0, z0, x1, z1, fz, cx, gh = I["x0"], I["z0"], I["x1"], I["z1"], I["fz"], I["cx"], I["gh"]
    upper = level >= 3
    RUBBLE = ("cobblestone", "stone", "andesite", "stone", "mossy_cobblestone", "tuff", "cobblestone")
    HARL = ("calcite", "calcite", "diorite", "calcite")

    def wall(y0, y1, fill, top_z):
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                for z in range(z0, top_z + 1):
                    if not (x in (x0, x1) or z in (z0, top_z)):
                        continue
                    corner = x in (x0, x1) and z in (z0, top_z)
                    b.put(x, y, z, ("stone_bricks" if (y // 1) % 2 else "polished_andesite") if corner else pick(fill, x, y, z))

    def window(x, y0, z, pane, h=2):
        for y in range(y0, y0 + h):
            b.put(x, y, z, "glass_pane", **pane)
        b.put(x, y0 - 1, z, "polished_andesite")
        b.put(x, y0 + h, z, "polished_andesite")

    for x in range(x0, x1 + 1):
        for z in range(z0, fz + 1):
            b.put(x, 0, z, pick(RUBBLE, x, 0, z) if x in (x0, x1) or z in (z0, fz) else "dark_oak_planks")
    wall(1, gh, RUBBLE, fz)
    for wx in (24, 25, 31, 32):
        window(wx, 2, fz, PANE_X)
    for z in (-21, -18):
        for xx in (x0, x1):
            window(xx, 2, z, PANE_Z)
    for half, y in (("lower", 1), ("upper", 2)):
        b.put(cx, y, fz, "dark_oak_door", facing="south", half=half, hinge="left", open="false", powered="false")
    for xx in (cx - 1, cx + 1):
        for y in (1, 2):
            b.put(xx, y, fz, "polished_andesite")
    b.put(cx - 1, 3, fz, "stone_brick_stairs", facing="east", half="top", shape="straight", waterlogged="false")
    b.put(cx + 1, 3, fz, "stone_brick_stairs", facing="west", half="top", shape="straight", waterlogged="false")
    b.put(cx, 3, fz, "chiseled_stone_bricks")
    for x in range(x0, x1 + 1):     # a cobbled forecourt under the eaves
        b.put(x, 0, z1, pick(("cobblestone", "stone_bricks", "andesite"), x, 0, z1))
    b.put(cx, 0, z1, "stone_brick_stairs", facing="north", **ST)
    wall_top = gh
    if upper:
        floor_y = gh + 1
        for x in range(x0 + 1, x1):
            for z in range(z0 + 1, fz):
                b.put(x, floor_y, z, "dark_oak_planks")
        for x in range(x0, x1 + 1):   # a string course between the storeys
            for z in (z0, fz):
                b.put(x, floor_y, z, "stone_bricks")
        for z in range(z0, fz + 1):
            for x in (x0, x1):
                b.put(x, floor_y, z, "stone_bricks")
        wall(floor_y + 1, floor_y + 4, HARL, fz)
        for wx in (25, 31):
            window(wx, floor_y + 2, fz, PANE_X)
            window(wx, floor_y + 2, z0, PANE_X)
        for z in (-20,):
            for xx in (x0, x1):
                window(xx, floor_y + 2, z, PANE_Z)
        # bartizans: round turrets corbelled out from the front corners, candle-snuffer roofs
        for tx in (x0, x1):
            ring = [(tx + dx, fz + dz) for dx in (-1, 0, 1) for dz in (-1, 0, 1) if (dx, dz) != (0, 0)]
            ring = [(rx, rz) for (rx, rz) in ring if not (x0 < rx < x1 and z0 < rz < fz)]   # not into the room
            for (rx, rz) in ring:
                b.put(rx, floor_y, rz, "stone_brick_stairs", facing="north" if rz > fz else "south" if rz < fz else
                      ("east" if rx < tx else "west"), half="top", shape="straight", waterlogged="false")
                for y in range(floor_y + 1, floor_y + 5):
                    b.put(rx, y, rz, pick(HARL, rx, y, rz))
            b.put(tx, floor_y + 2, fz + 1, "glass_pane", **PANE_X)
            b.put(tx, floor_y + 3, fz + 1, "glass_pane", **PANE_X)
            for (rx, rz) in ring:
                f = "north" if rz > fz else "south" if rz < fz else ("east" if rx < tx else "west")
                b.put(rx, floor_y + 5, rz, "deepslate_tile_stairs", facing=f, **ST)
            b.put(tx, floor_y + 5, fz, "deepslate_tiles")
            b.put(tx, floor_y + 6, fz, "deepslate_tiles")
            b.put(tx, floor_y + 7, fz, "deepslate_tile_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
            b.put(tx, floor_y + 8, fz, "lightning_rod", facing="up", powered="false", waterlogged="false")
        wall_top = floor_y + 4
    # roof between crow-stepped gables
    base = wall_top + 1
    rises = [1, 2, 2, 1, 2, 1, 1, 1] if upper else [1] * 8
    slate = lambda x, y, z, i: "deepslate_tiles"
    slate_st = lambda x, y, z, i: "deepslate_tile_stairs"
    top, low, zc, ridge = gable_roof(b, x0 + 1, x1 - 1, fz + 1, z0 - 1, base, rises, slate, slate_st, "deepslate_tile_slab")
    for xx in (x0, x1):    # the gable walls rise through the roof in steps, each capped with a slab
        for z in range(z0, fz + 1):
            t = top.get(z, base)
            for y in range(wall_top + 1, t + 1):
                b.put(xx, y, z, pick(HARL if upper else RUBBLE, xx, y, z))
            b.put(xx, t + 1, z, "stone_brick_slab", type="bottom", waterlogged="false")
        for z in (zc - 1, zc, zc + 1):                 # a chimney stack on each gable
            for y in range(top[z] + 1, top[zc] + 4):
                b.put(xx, y, z, pick(RUBBLE, xx, y, z))
        b.put(xx, top[zc] + 4, zc - 1, "decorated_pot", facing="south", cracked="false", waterlogged="false")
        b.put(xx, top[zc] + 4, zc + 1, "decorated_pot", facing="south", cracked="false", waterlogged="false")
        if low.get(-21, 0) > wall_top + 2:
            window(xx, wall_top + 2, -21, PANE_Z, 1)
    for y in range(1, ridge + 3):
        b.put(32, y, z0 + 1, pick(RUBBLE, 32, y, z0 + 1))
    b.put(32, ridge + 3, z0 + 1, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    if level >= 2:   # whisky casks and a bench by the door, the arms of the house above it
        b.put(x0 + 1, 1, z1, "barrel", facing="south", open="false")
        b.put(x0 + 2, 1, z1, "barrel", facing="up", open="false")
        b.put(x0 + 2, 2, z1, "potted_allium")
        b.put(x1 - 2, 1, z1, "dark_oak_stairs", facing="west", **ST)
        b.put(x1 - 1, 1, z1, "dark_oak_stairs", facing="west", **ST)
        b.put(cx, 4, z1, "{color}_wall_banner", facing="south")
        b.put(x1 - 2, 1, fz - 1, "{color}_banner", rotation="0")
    inn_inside(b, level, HIGHLAND_INN)
    return b.b


def wild_inn(style, level):
    """The inn of the jungle, after the houses of Southeast Asia: Malay and Thai houses with woven bamboo walls between
    timber posts, a veranda with a railing, a steep thatched roof that flares out at the eaves (steeper above, flatter
    below), and ridge ends that sweep up like the horns of a Minangkabau rumah gadang."""
    b = B()
    I = INN
    x0, z0, x1, z1, fz, cx, gh = I["x0"], I["z0"], I["x1"], I["z1"], I["fz"], I["cx"], I["gh"]
    upper = level >= 3

    def woven(y0, y1):
        posts = {x0, 25, 28, 31, x1}
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                for z in range(z0, fz + 1):
                    if not (x in (x0, x1) or z in (z0, fz)):
                        continue
                    if (x in posts and z in (z0, fz)) or (z in (z0, -20, fz) and x in (x0, x1)):
                        b.put(x, y, z, "jungle_log", axis="y")
                    elif y == y1:
                        b.put(x, y, z, "stripped_jungle_log", axis="x" if z in (z0, fz) else "z")
                    else:
                        b.put(x, y, z, "bamboo_planks" if (x + y + z) % 3 else "bamboo_mosaic")

    def blind(x, y0, z, facing):
        for y in (y0, y0 + 1):
            b.put(x, y, z, "bamboo_trapdoor", facing=facing, half="bottom", open="true", powered="false", waterlogged="false")

    for x in range(x0, x1 + 1):
        for z in range(z0, fz + 1):
            b.put(x, 0, z, "jungle_log" if x in (x0, x1) or z in (z0, fz) else "jungle_planks", **({"axis": "x"} if z in (z0, fz) else {"axis": "z"} if x in (x0, x1) else {}))
    woven(1, gh)
    for wx in (24, 26, 30, 32):
        blind(wx, 2, fz, "south")
    for z in (-22, -18):
        for xx, f in ((x0, "west"), (x1, "east")):
            blind(xx, 2, z, f)
    for half, y in (("lower", 1), ("upper", 2)):
        b.put(cx, y, fz, "jungle_door", facing="south", half=half, hinge="left", open="false", powered="false")
    # veranda: a deck with a bamboo railing and posts
    for x in range(x0, x1 + 1):
        b.put(x, 0, z1, "jungle_planks")
        if x in (x0, 25, 31, x1):
            for y in range(1, gh + 1):
                b.put(x, y, z1, "jungle_log", axis="y")
        elif abs(x - cx) > 1:
            b.put(x, 1, z1, "bamboo_fence")
    b.put(cx, 0, z1, "jungle_stairs", facing="north", **ST)
    wall_top = gh
    if upper:
        floor_y = gh + 1
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if x0 < x < x1 and z0 < z < fz:
                    b.put(x, floor_y, z, "jungle_planks")
                else:
                    b.put(x, floor_y, z, "stripped_jungle_log", axis="x")
        woven(floor_y + 1, floor_y + 4)
        for wx in (24, 26, 30, 32):
            blind(wx, floor_y + 2, fz, "south")
            blind(wx, floor_y + 2, z0, "north")
        for x in range(x0, x1 + 1):     # an upper veranda over the lower one
            if x in (x0, 25, 31, x1):
                for y in range(floor_y + 1, floor_y + 5):
                    b.put(x, y, z1, "jungle_log", axis="y")
            else:
                b.put(x, floor_y + 1, z1, "bamboo_fence")
        for half, y in (("lower", floor_y + 1), ("upper", floor_y + 2)):
            b.put(cx, y, fz, "bamboo_door", facing="south", half=half, hinge="left", open="false", powered="false")
        wall_top = floor_y + 4
    # the thatched roof: flat at the eaves, steep above, ridge ends sweeping up
    base = wall_top + 1
    rises = [1, 1, 2, 2, 2, 2, 2, 2] if upper else [1, 1, 1, 2, 2, 2, 2]
    top, low, zc, ridge = gable_roof(b, x0 - 1, x1 + 1, z1 + 1, z0 - 1, base, rises, lambda x, y, z, i: "spruce_planks",
                                     lambda x, y, z, i: "spruce_stairs", "spruce_slab")
    for xv, out in ((x0 - 1, -1), (x1 + 1, 1)):    # the horns
        b.put(xv, ridge, zc, "jungle_planks")
        b.put(xv + out, ridge + 1, zc, "jungle_stairs", facing="east" if out < 0 else "west", **ST)
        b.put(xv + out, ridge + 2, zc, "jungle_fence")
        b.put(xv + 2 * out, ridge + 3, zc, "jungle_stairs", facing="east" if out < 0 else "west", half="top", shape="straight", waterlogged="false")
    # carved gables: jungle boards with a pattern of trapdoors
    for xx, f in ((x0, "west"), (x1, "east")):
        for z in range(z0, fz + 1):
            for y in range(wall_top + 1, low.get(z, base)):
                b.put(xx, y, z, "jungle_planks" if (y + z) % 2 else "stripped_jungle_log", **({} if (y + z) % 2 else {"axis": "y"}))
        for y in (wall_top + 2, wall_top + 3):
            if low.get(-19, 0) > y + 1:
                b.put(xx, y, -19, "glass_pane", **PANE_Z)
    for y in range(1, ridge + 2):
        b.put(32, y, z0 + 1, pick(("mud_bricks", "packed_mud"), 32, y, z0 + 1))
    b.put(32, ridge + 2, z0 + 1, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    if level >= 2:   # plants on the veranda, lanterns on the posts, a low table with cushions
        for x in (x0 + 1, x1 - 1):
            b.put(x, 1, z1, "potted_bamboo" if x < cx else "potted_fern")
        b.put(26, 1, z1, "barrel", facing="up", open="false")
        b.put(26, 2, z1, "red_candle", candles="3", lit="true", waterlogged="false")
        b.put(27, 1, z1, "green_carpet")
        b.put(cx - 2, gh - 1, z1, "lantern", hanging="true", waterlogged="false")
        b.put(cx + 2, gh - 1, z1, "lantern", hanging="true", waterlogged="false")
        b.put(x1 - 2, 1, fz - 1, "{color}_banner", rotation="0")
    inn_inside(b, level, WILD_INN)
    return b.b



def gasthaus(style, level):
    """The tavern as a German inn ("Gasthaus"), after the half-timbered houses of Burg Eltz and the old towns on the
    German Timber-Frame Road (pilot of the detailed building style, 2026-11-18).

    Level 1: a rubble-stone ground floor (stone bricks, cobblestone, andesite and tuff mixed, quoins at the corners),
    arched door, windows with stone sills and shutters, a slate roof (deepslate tiles) with timber-framed gables.
    Level 2: outdoor seating under the eaves, the inn's hanging sign on an iron bracket, banner, lanterns.
    Level 3: a timber-framed upper storey that juts out over the street on brackets (a jetty), with braces beside
    every window, an oriel over the door, a steep slate roof with two dormers, and guest rooms.
    Footprint (22, -24)..(34, -14), door south at x 28 like the old tavern: storage, innkeeper and roads unchanged."""
    b = B()
    x0, z0, x1, z1 = 22, -24, 34, -14
    fz = -15                    # the ground floor's front wall; the strip in front of it lies under the eaves / jetty
    cx = 28
    upper = level >= 3
    STONE = ("stone_bricks", "stone_bricks", "cobblestone", "andesite", "tuff_bricks", "mossy_stone_bricks", "stone_bricks", "cobblestone")
    BEAM, BEAM_ST = "dark_oak_log", "dark_oak_stairs"
    FILL = ("calcite", "calcite", "calcite", "polished_diorite")
    SLATE = ("deepslate_tiles",)
    SLATE_ST = ("deepslate_tile_stairs",)

    def stone(x, y, z):
        b.put(x, y, z, pick(STONE, x, y, z))

    def beam(x, y, z, axis="y"):
        b.put(x, y, z, BEAM, axis=axis)

    def plaster(x, y, z):
        b.put(x, y, z, pick(FILL, x, y, z))

    # ---- ground floor: stone, 4 high, floor of spruce planks on a stone course ----
    gh = 4
    for x in range(x0, x1 + 1):
        for z in range(z0, fz + 1):
            edge = x in (x0, x1) or z in (z0, fz)
            b.put(x, 0, z, pick(("cobblestone", "stone_bricks", "mossy_cobblestone"), x, 0, z) if edge else "spruce_planks")
            if not edge:
                continue
            for y in range(1, gh + 1):
                corner = x in (x0, x1) and z in (z0, fz)
                if corner:  # quoins: dressed stone alternating at the corners
                    b.put(x, y, z, "polished_andesite" if y % 2 else "stone_bricks")
                else:
                    stone(x, y, z)
    # the strip under the eaves in front: a raised stone terrace, one step up from the street
    for x in range(x0, x1 + 1):
        b.put(x, 0, z1, pick(("stone_bricks", "cobblestone", "andesite"), x, 0, z1))
    b.put(cx, 0, z1, "stone_brick_stairs", facing="north", **ST)
    # windows: pairs in the front, singles on the sides; stone sills outside in front, shutters
    front_windows = (24, 25, 31, 32)
    for x in front_windows:
        for y in (2, 3):
            b.put(x, y, fz, "glass_pane", **PANE_X)
        if level >= 2:
            b.put(x, 1, z1, "stone_brick_slab", type="top", waterlogged="false")
        b.put(x, 4, fz, "stone_brick_stairs", facing="north", half="top", shape="straight", waterlogged="false")
    for x in (23, 26, 30, 33):
        b.put(x, 2, z1, "spruce_trapdoor", facing="south", half="bottom", open="true", powered="false", waterlogged="false")
    for z in (-21, -18):
        for xx in (x0, x1):
            for y in (2, 3):
                b.put(xx, y, z, "glass_pane", **PANE_Z)
    for x in (25, 31):
        for y in (2, 3):
            b.put(x, y, z0, "glass_pane", **PANE_X)
    # arched door with a keystone
    for half, y in (("lower", 1), ("upper", 2)):
        b.put(cx, y, fz, "spruce_door", facing="south", half=half, hinge="left", open="false", powered="false")
    b.put(cx - 1, 3, fz, "stone_brick_stairs", facing="east", half="top", shape="straight", waterlogged="false")
    b.put(cx + 1, 3, fz, "stone_brick_stairs", facing="west", half="top", shape="straight", waterlogged="false")
    b.put(cx, 3, fz, "chiseled_stone_bricks")
    for x in (cx - 1, cx + 1):
        b.put(x, 1, fz, "polished_andesite")
        b.put(x, 2, fz, "polished_andesite")

    # ---- upper storey (level 3): timber frame, jutting one block out over the front ----
    if upper:
        floor_y, top_y = gh + 1, gh + 6          # floor/jetty beam at 5, panels 6..9, top plate 10
        for x in range(x0 + 1, x1):
            for z in range(z0 + 1, fz + 1):
                b.put(x, floor_y, z, "spruce_planks")
        for x in range(x0, x1 + 1):              # jetty sill over the street, joists' ends below it
            beam(x, floor_y, z1, "x")
            beam(x, floor_y, z0, "x")
            if x % 2 == 0:
                b.put(x, floor_y - 1, z1, BEAM_ST, facing="north", half="top", shape="straight", waterlogged="false")
        for z in range(z0, z1 + 1):
            beam(x0, floor_y, z, "z")
            beam(x1, floor_y, z, "z")

        def frame(cells, posts, along, windows):
            """One timber-framed wall, mostly white: posts every 3, sill and plate, windows in the bays listed, and
            only at the two ends a head and a foot brace beside the corner post (the 'Mann' figure of German
            framing). Heavy bracing everywhere read as a dark wall in the renders."""
            lo_dir, hi_dir = ("west", "east") if along == "x" else ("north", "south")
            pane = PANE_X if along == "x" else PANE_Z
            at = {u: (x, z) for u, x, z in cells}
            for u, x, z in cells:
                for y in range(floor_y + 1, top_y + 1):
                    if u in posts:
                        beam(x, y, z)
                    elif y == top_y:
                        beam(x, y, z, along)
                    else:
                        plaster(x, y, z)
            bays = [[u for u in at if a < u < c] for a, c in zip(posts, posts[1:])]
            for i, bay in enumerate(bays):
                if i in windows:
                    for u in bay:
                        for y in (floor_y + 2, floor_y + 3):
                            b.put(at[u][0], y, at[u][1], "glass_pane", **pane)
                elif i in (0, len(bays) - 1) and bay:
                    u = bay[0] if i == 0 else bay[-1]
                    toward = lo_dir if i == 0 else hi_dir
                    b.put(at[u][0], top_y - 1, at[u][1], BEAM_ST, facing=toward, half="top", shape="straight", waterlogged="false")
                    b.put(at[u][0], floor_y + 1, at[u][1], BEAM_ST, facing=toward, **ST)

        posts_x = [22, 25, 28, 31, 34]
        frame([(x, x, z1) for x in range(x0, x1 + 1)], posts_x, "x", {0, 3})
        for wx in (23, 24, 32, 33):        # window boxes: a slatted box with flowers under each upper window
            b.put(wx, floor_y + 1, z1 + 1, "spruce_trapdoor", facing="south", half="top", open="false", powered="false", waterlogged="false")
            b.put(wx, floor_y + 2, z1 + 1, pick(("potted_red_tulip", "potted_azure_bluet", "potted_poppy", "potted_cornflower"), wx, 0, 0))
        for wx in (22, 25, 31, 34):        # shutters
            b.put(wx, floor_y + 3, z1 + 1, "spruce_trapdoor", facing="south", half="bottom", open="true", powered="false", waterlogged="false")
        frame([(x, x, z0) for x in range(x0, x1 + 1)], posts_x, "x", {1, 2})
        posts_z = [-24, -21, -18, -15, -14]
        frame([(z, x0, z) for z in range(z0, z1 + 1)], posts_z, "z", {1})
        frame([(z, x1, z) for z in range(z0, z1 + 1)], posts_z, "z", {1})
        # oriel (Erker) over the door, on stone corbels, under the eaves
        for x in (cx - 1, cx, cx + 1):
            b.put(x, floor_y, z1 + 1, "stone_brick_stairs", facing="north", half="top", shape="straight", waterlogged="false")
            for y in range(floor_y + 1, top_y + 1):
                if x != cx or y == top_y:
                    beam(x, y, z1 + 1)
                elif y == floor_y + 1:
                    plaster(x, y, z1 + 1)
                else:
                    b.put(x, y, z1 + 1, "glass_pane", **PANE_X)
            for y in range(floor_y + 1, top_y):
                b.put(x, y, z1, "air")       # the oriel opens into the room
        b.put(cx, floor_y - 1, z1 + 1, "stone_brick_stairs", facing="north", half="top", shape="straight", waterlogged="false")
        wall_top = top_y
    else:
        wall_top = gh
        for x in range(x0, x1 + 1):          # timber wall plate on the stone
            beam(x, gh + 1, z0, "x")
            beam(x, gh + 1, fz, "x")
        for z in range(z0, fz + 1):
            beam(x0, gh + 1, z, "z")
            beam(x1, gh + 1, z, "z")
        wall_top = gh + 1

    # ---- slate roof, ridge along x; steep (2 up per row near the eaves) on the storeyed inn ----
    front_eave = z1 + (1 if upper else 0)
    back_eave = z0 - 1
    rows = front_eave - back_eave + 1
    half_rows = rows // 2
    rises = [2, 2, 2, 2, 1, 1, 1, 1] if upper else [1] * 8
    base = wall_top + 1
    hz = {}
    for i in range(half_rows + 1):
        hz[i] = base + sum(rises[:i])
    roof_y = {}
    roof_lo = {}   # lowest roof block of each row: the gable stops below it
    for x in range(x0 - 1, x1 + 2):
        for i in range(half_rows):
            for z, facing in ((front_eave - i, "north"), (back_eave + i, "south")):
                lo = hz[i - 1] + 1 if i else hz[i]
                for y in range(lo, hz[i]):
                    b.put(x, y, z, pick(SLATE, x, y, z))
                b.put(x, hz[i], z, pick(SLATE_ST, x, hz[i], z), facing=facing, **ST)
                roof_y[z] = hz[i]
                roof_lo[z] = lo
        if rows % 2 == 1:
            zc = back_eave + half_rows
            for y in range(hz[half_rows - 1] + 1, hz[half_rows] + 1):
                b.put(x, y, zc, pick(SLATE, x, y, zc))
            b.put(x, hz[half_rows] + 1, zc, "deepslate_tile_slab", type="bottom", waterlogged="false")
            roof_y[zc] = hz[half_rows] + 1
            roof_lo[zc] = hz[half_rows - 1] + 1
    # gables: timber-framed triangles with a small window
    for xx in (x0, x1):
        for z in range(z0, (z1 if upper else fz) + 1):
            top_here = roof_lo.get(z, base) - 1
            for y in range(wall_top + 1, top_here + 1):
                if z in (z0, z1 if upper else fz, -19) or (y - wall_top) % 3 == 0:
                    beam(xx, y, z, "y" if z in (z0, z1 if upper else fz, -19) else "z")
                else:
                    plaster(xx, y, z)
        for y in (wall_top + 2, wall_top + 3):
            for z in (-21, -17):
                if roof_y.get(z, 0) - 1 > y:
                    b.put(xx, y, z, "glass_pane", **PANE_Z)
    # chimney of rough stone through the back slope, with a cap
    chx, chz = 32, z0 + 1
    peak = max(roof_y.values())
    for y in range(1, peak + 3):
        stone(chx, y, chz)
    b.put(chx, peak + 3, chz, "campfire", facing="south", lit="true", signal_fire="false", waterlogged="false")
    zc = back_eave + half_rows
    # weathervanes on both ends of the ridge, a hoist beam with its chain under the east gable (old German inns
    # hauled their casks into the loft through the gable)
    for xx in (x0, x1):
        b.put(xx, roof_y[zc] + 1, zc, "lightning_rod", facing="up", powered="false", waterlogged="false")
    hoist = roof_lo[zc] - 2
    b.put(x1 + 1, hoist, zc, BEAM, axis="x")
    b.put(x1, hoist, zc, BEAM, axis="x")
    b.put(x1 + 1, hoist - 1, zc, "iron_chain", axis="y", waterlogged="false")
    b.put(x1 + 1, hoist - 2, zc, "lantern", hanging="true", waterlogged="false")
    # ivy on the back wall's stone
    for vx in (24, 25, 29, 33):
        for vy in range(1, 3 + (vx % 3)):
            b.put(vx, vy, z0 - 1, "vine", north="true", south="false", east="false", west="false", up="false")

    # ---- level 2: outdoor seating, the inn's sign on an iron bracket, banner ----
    if level >= 2:
        for x in (23, 33):
            b.put(x, 1, z1, "barrel", facing="up", open="false")
            b.put(x, 2, z1, "potted_red_tulip" if x == 23 else "potted_cornflower")
        for x in (24, 32):
            b.put(x, 1, z1, "spruce_stairs", facing="west" if x == 24 else "east", **ST)
        b.put(26, gh, z1, "iron_bars", east="true", west="true", north="true", south="false", waterlogged="false")
        b.put(26, gh - 1, z1, "dark_oak_hanging_sign", rotation="4", attached="false", waterlogged="false")
        b.put(cx + 2, gh, z1, "lantern", hanging="true", waterlogged="false")
        b.put(cx - 2, gh, z1, "lantern", hanging="true", waterlogged="false")
        b.put(x1 - 2, 1, fz - 1, "{color}_banner", rotation="0")
    inn_inside(b, level, TEMPERATE_INN)
    return b.b



def shop_interior(b, style, name, level, x0, z0, x1, z1, door, h, base_h):
    """The trade's room as such a shop would look in a real town, laid out from the back wall (v = 0) toward the door,
    u from the west wall; level 2 adds to it, level 3 puts the shopkeeper's home on the upper floor. Keeps clear: the
    door's line, the ladder's column (x0 + 1, middle) and the store barrel in the floor."""
    w = SHELF_WOOD[style]
    W, D = x1 - x0 - 1, z1 - z0 - 1
    cz = (z0 + z1) // 2
    back_z = z0 + 1 if door == "s" else z1 - 1
    sgn = 1 if door == "s" else -1
    FACE = {"f": "south" if door == "s" else "north", "b": "north" if door == "s" else "south", "l": "west", "r": "east"}
    ladder = (x0 + 1, cz)
    door_u = (x0 + x1) // 2 - x0 - 1
    BL = {"barrel", "decorated_pot", "hay_block"}

    def at(u, v):
        return x0 + 1 + u, back_z + sgn * v

    def put(u, v, y, block, **p):
        x, z = at(u, v)
        if not (0 <= u < W and 0 <= v < D) or (x, z) == ladder and y < (base_h or h) + 3:
            return
        if v >= D - 2 and abs(u - door_u) <= 1 and y <= 2:
            return                                  # the way in stays open
        p = {k: FACE.get(v_, v_) if k == "facing" else v_ for k, v_ in p.items()}
        if block == "barrel":
            p.setdefault("facing", "up"); p.setdefault("open", "false")
        if block == "hay_block":
            p.setdefault("axis", "y")
        if block == "decorated_pot":
            p.setdefault("facing", "south"); p.setdefault("cracked", "false"); p.setdefault("waterlogged", "false")
        if block in ("chest", "trapped_chest"):
            p.setdefault("type", "single"); p.setdefault("waterlogged", "false")
        if block == "candle":
            p = dict(candles="2", lit="true", waterlogged="false")
        if block.endswith("_slab"):
            p.setdefault("type", "top"); p.setdefault("waterlogged", "false")
        if block.endswith("_stairs"):
            p = dict(dict(half="bottom", shape="straight", waterlogged="false"), **p)
        if block.endswith("lantern"):
            p.setdefault("hanging", "true"); p.setdefault("waterlogged", "false")
        b.put(x, y, z, block, **p)

    def table(u, v, top=None):
        """A table: a fence leg under a top slab, something on it."""
        put(u, v, 1, f"{w}_fence")
        put(u, v, 2, f"{w}_pressure_plate", powered="false") if top is None else put(u, v, 2, top)

    def counter(u0, u1, v, goods=()):
        """A shop counter of upside-down slabs on a plank front, the wares on top."""
        for i, u in enumerate(range(u0, u1 + 1)):
            put(u, v, 1, f"{w}_slab", type="top")
            if goods:
                g = goods[i % len(goods)]
                if g:
                    put(u, v, 2, g)

    rack = lambda u, v, y=2: put(u, v, y, f"{w}_shelf", facing="f")
    # ---- the trades
    if name == "market":
        # a covered market: crates and sacks along the back, two stalls with produce, a weighing bench, a cart corner
        for u in range(1, W - 1):
            put(u, 0, 1, ("barrel", "hay_block", "barrel", "decorated_pot", "barrel", "composter")[u % 6])
            rack(u, 0)
        counter(1, 4, 3, ("candle", None, "flower_pot", None))
        counter(W - 5, W - 2, 3, ("flower_pot", None, "candle", None))
        for u, crate in ((1, "pumpkin"), (2, "melon"), (3, "hay_block"), (W - 4, "beehive"), (W - 3, "barrel")):
            put(u, 2, 1, crate)                         # the produce in crates behind the stalls
        put(0, 2, 1, "loom", facing="r")
        put(W - 1, 1, 1, "cartography_table")
        put(W - 1, 2, 1, "smithing_table")
        put(W - 1, D - 2, 1, "barrel"); put(W - 1, D - 2, 2, "barrel")
        if level >= 2:
            put(0, D - 2, 1, "barrel", open="true"); put(1, D - 2, 1, "hay_block")
            put(4, 3, 2, "cake"); put(W - 2, 3, 2, "candle")
    elif name == "cartographer":
        # the map maker's study: a drafting table under the window, chart chests, bookcases, a big map table
        put(1, 0, 1, "cartography_table"); put(1, 1, 1, f"{w}_stairs", facing="f")
        put(2, 0, 1, "chest", facing="f"); put(3, 0, 1, "chest", facing="f")
        for u in (4, 5):
            put(u, 0, 1, "bookshelf"); put(u, 0, 2, "bookshelf")
        put(W - 1, 0, 1, "lectern", facing="f", has_book="false", powered="false")
        for u in range(2, 5):                       # the big table with charts held down by candles
            put(u, 3, 1, f"{w}_slab", type="top")
        put(2, 3, 2, "candle"); put(4, 3, 2, "candle")
        put(W - 1, 2, 1, "barrel"); put(W - 1, 2, 2, "barrel")      # rolled charts
        rack(W - 1, 3)
        if level >= 2:
            put(W - 1, 4, 1, "chiseled_bookshelf", facing="l")
            put(1, 4, 1, f"{w}_stairs", facing="r")
    elif name == "music":
        # the bard's hall: a raised stage at the back with the jukebox and note blocks, benches for listeners
        for u in range(1, W - 1):
            put(u, 0, 1, f"{w}_slab", type="bottom") if u not in (door_u,) else None
            put(u, 1, 1, f"{w}_slab", type="bottom")
        put(door_u, 0, 1, "jukebox", has_record="false")
        put(1, 0, 2, "note_block", instrument="harp", note="0", powered="false")
        put(W - 2, 0, 2, "note_block", instrument="bell", note="12", powered="false")
        put(2, 0, 2, "note_block", instrument="flute", note="5", powered="false")
        for u in range(1, W - 1):                   # listeners' benches
            if abs(u - door_u) > 0:
                put(u, 3, 1, f"{w}_stairs", facing="f")
        put(0, 1, 1, "white_wool"); put(W - 1, 1, 1, "white_wool")
        if level >= 2:
            put(W - 1, 3, 1, "bell", attachment="floor", facing="r", powered="false")
            rack(0, 3)
            for u in range(1, W - 1):
                if abs(u - door_u) > 0:
                    put(u, 4, 1, f"{w}_stairs", facing="f")
    elif name == "workshop":
        # the tinkerer's workshop: a long workbench with tools, the crafter, copper parts, a test bench for redstone
        put(1, 0, 1, "crafting_table"); put(2, 0, 1, "crafter", orientation="north_up", crafting="false", triggered="false")
        put(3, 0, 1, "grindstone", face="floor", facing="f")
        for u in (1, 2, 3, 4):
            rack(u, 0)
        put(W - 1, 0, 1, "copper_chest", facing="l"); put(W - 1, 1, 1, "copper_block")
        put(W - 1, 2, 1, "barrel"); put(W - 1, 2, 2, "copper_bulb", lit="true", powered="false")
        counter(2, 4, 3, ("lightning_rod", "redstone_lamp", "copper_grate"))
        put(0, 3, 1, "piston", facing="r", extended="false"); put(0, 4, 1, "observer", facing="up", powered="false")
        if level >= 2:
            put(W - 1, 4, 1, "copper_golem_statue")
            put(W - 2, 0, 1, "redstone_lamp", lit="false")
    elif name == "armorer":
        # the armorer's forge: blast furnace and quench tub at the back, anvil in the middle, armour racks on the walls
        put(1, 0, 1, "blast_furnace", facing="f", lit="true"); put(2, 0, 1, "water_cauldron", level="3")
        put(3, 0, 1, "coal_block")
        put(W - 2, 0, 1, "smithing_table"); put(W - 1, 0, 1, "barrel")
        put(door_u, 2, 1, "anvil", facing="r")
        put(0, 2, 1, "grindstone", face="floor", facing="r")
        for u in (W - 1,):
            for v in (1, 2):
                put(u, v, 2, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
                put(u, v, 1, "chest", facing="l")
        rack(1, 0, 2); rack(2, 0, 2)
        if level >= 2:
            put(door_u + 1, 2, 1, "chipped_anvil", facing="r")
            put(0, 3, 1, "barrel"); put(0, 3, 2, "lantern", hanging="false")
    elif name == "tannery":
        # the tanner's yard under a roof: soaking vats, hides drying on frames, the scraping bench
        put(1, 0, 1, "water_cauldron", level="3"); put(2, 0, 1, "water_cauldron", level="2"); put(3, 0, 1, "cauldron")
        put(W - 2, 0, 1, "smoker", facing="f", lit="false"); put(W - 1, 0, 1, "barrel")
        for u in (1, 2, 3):                         # drying frame with hides
            put(u, 2, 1, f"{w}_fence"); put(u, 2, 2, "brown_carpet")
        put(W - 1, 2, 1, f"{w}_stairs", facing="l"); put(W - 2, 2, 1, f"{w}_slab", type="top")
        put(W - 1, 1, 1, "composter", level="3")
        if level >= 2:
            for u in (W - 3, W - 2):
                put(u, 3, 1, f"{w}_fence"); put(u, 3, 2, "white_carpet")
            put(0, 3, 1, "barrel")
    elif name == "bakery":
        # the bakehouse: ovens along the back wall, the kneading trough, flour sacks, loaves cooling on the counter
        put(1, 0, 1, "smoker", facing="f", lit="true"); put(2, 0, 1, "furnace", facing="f", lit="true"); put(3, 0, 1, "smoker", facing="f", lit="false")
        for u in (1, 2, 3):
            for y in range(2, h):
                put(u, 0, y, "bricks")
        put(W - 1, 0, 1, "barrel"); put(W - 2, 0, 1, "barrel"); put(W - 1, 0, 2, "white_wool")
        counter(1, 3, 3, ("cake", None, "cake"))
        table(W - 2, 3, "candle")
        if level >= 2:
            put(4, 0, 1, "smoker", facing="f", lit="true")
            for y in range(2, h):
                put(4, 0, y, "bricks")
            put(W - 1, 2, 1, "hay_block")
    elif name == "weaver":
        # the weaving room: looms in a row under the window light, bales of wool, cloth hung to air
        for u in range(1, min(W - 1, 5)):
            put(u, 0, 1, "loom", facing="f")
        put(W - 1, 0, 1, "white_wool"); put(W - 1, 0, 2, "white_wool"); put(W - 1, 1, 1, "light_gray_wool")
        for u in (1, 2):
            put(u, 2, 1, f"{w}_fence"); put(u, 2, 2, "white_carpet")
        table(W - 3, 3, "candle")
        if level >= 2:
            put(W - 3, 0, 1, "loom", facing="f")
            put(W - 2, 0, 1, "brown_wool")
    elif name == "dyehouse":
        # the dyer's vats: cauldrons of dye water, coloured bales, dyed cloth drying on rails
        put(1, 0, 1, "water_cauldron", level="3"); put(2, 0, 1, "water_cauldron", level="2"); put(3, 0, 1, "water_cauldron", level="3")
        put(W - 1, 0, 1, "red_wool"); put(W - 2, 0, 1, "blue_wool"); put(W - 1, 0, 2, "yellow_wool")
        for u, c in ((1, "red"), (2, "blue"), (3, "yellow")):
            if style == "arid":
                put(u, 2, 1, f"{c}_wool")                   # Fes: the dyed hides and cloth stacked by the pits
            else:
                put(u, 2, 1, f"{w}_fence"); put(u, 2, 2, f"{c}_carpet")
        put(W - 2, 2, 1, "barrel")
        if level >= 2:
            put(4, 0, 1, "water_cauldron", level="1"); put(W - 3, 0, 1, "green_wool")
            for u, c in ((W - 2, "green"), (W - 3, "purple")):
                put(u, 2, 1, f"{w}_fence"); put(u, 2, 2, f"{c}_carpet")
    elif name == "carpenter":
        # the joiner's shop: benches, timber stacked by the wall, a chest and a door half made
        put(1, 0, 1, "crafting_table"); put(2, 0, 1, "fletching_table"); put(3, 0, 1, "crafting_table")
        for u in (W - 1, W - 2):
            put(u, 0, 1, f"stripped_{w}_log", axis="x"); put(u, 1, 1, f"stripped_{w}_log", axis="x")
        put(W - 1, 0, 2, f"{w}_planks")
        table(2, 3, f"{w}_pressure_plate")
        put(1, 3, 1, "chest", facing="f")
        if level >= 2:
            put(4, 0, 1, "grindstone", face="floor", facing="f"); put(W - 3, 0, 1, "barrel")
    elif name == "sawmill":
        # the saw shed: the saws, logs waiting on the left, planks stacked on the right
        put(2, 0, 2, "stonecutter", facing="f"); put(3, 0, 2, "stonecutter", facing="f")
        for v in (0, 1):
            put(0, v, 1, f"{w}_log", axis="z"); put(0, v, 2, f"{w}_log", axis="z")
        put(W - 1, 0, 1, f"{w}_planks"); put(W - 1, 0, 2, f"{w}_planks"); put(W - 1, 1, 1, f"{w}_planks")
        put(W - 2, 0, 1, f"{w}_slab", type="bottom")
        if level >= 2:
            put(4, 0, 2, "stonecutter", facing="f"); put(1, 0, 1, f"{w}_log", axis="z")
    elif name == "smelter":
        # the smelting house: blast furnaces under the chimney, the lava pot, coal heaps, the anvil
        put(1, 0, 1, "blast_furnace", facing="f", lit="true"); put(2, 0, 1, "blast_furnace", facing="f", lit="false")
        put(3, 0, 1, "lava_cauldron"); put(W - 1, 0, 1, "coal_block"); put(W - 1, 0, 2, "coal_block")
        put(W - 2, 0, 1, "barrel"); put(2, 3, 1, "anvil", facing="l")
        if level >= 2:
            put(4, 0, 1, "blast_furnace", facing="f", lit="true"); put(W - 1, 1, 1, "raw_iron_block"); put(W - 3, 0, 1, "raw_copper_block")
    elif name == "saddler":
        # the saddlery: hides on the rail, the stitching bench, harness pegs, hay for the trial horse
        for u in (1, 2):
            put(u, 2, 1, f"{w}_fence"); put(u, 2, 2, "brown_carpet")
        put(W - 1, 0, 1, "grindstone", face="floor", facing="f"); put(W - 2, 0, 1, "barrel")
        table(W - 3, 3, "candle")
        put(1, 0, 1, "chest", facing="f")
        if level >= 2:
            put(W - 1, 0, 2, "hay_block"); put(W - 3, 0, 1, "barrel")
    elif name == "herbs":
        # the herbalist's shed: drying bunches, the brewing bench, jars
        put(1, 0, 1, "brewing_stand", has_bottle_0="false", has_bottle_1="false", has_bottle_2="false")
        put(2, 0, 1, "cauldron"); put(W - 1, 0, 1, "decorated_pot")
        put(1, 3, 1, f"{w}_fence"); put(1, 3, 2, "green_carpet")
        if level >= 2:
            put(W - 2, 0, 1, "barrel")
    elif name == "archaeology":
        # the finds room: trays of sand being brushed, shelves of pots, a desk with notes, bones of the old world
        put(1, 0, 1, "chiseled_bookshelf", facing="f"); put(2, 0, 1, "lectern", facing="f", has_book="false", powered="false")
        for u in range(3, W - 1):
            put(u, 0, 1, "decorated_pot" if u % 2 else "barrel")
            rack(u, 0)
        for u in (1, 2):                             # brushing trays
            put(u, 3, 0, "suspicious_sand" if u == 1 else "suspicious_gravel", dusted="0")
        put(W - 1, 2, 1, "bone_block", axis="y"); put(W - 1, 3, 1, "decorated_pot")
        table(W - 3, 3, "candle")
        if level >= 2:
            put(W - 1, 1, 1, "chiseled_bookshelf", facing="l")
            put(0, 4, 1, "decorated_pot", cracked="true")
    elif name == "mine":
        # the mine office: ore samples on a bench, tools on the wall, a chest of the day's haul, rails to the shaft
        for u, ore in zip((W - 4, W - 3, W - 2), ("iron_ore", "coal_ore", "copper_ore")):   # ore samples, tools racked over them
            put(u, 0, 1, ore)
            rack(u, 0)
        put(W - 1, 0, 1, "chest", facing="f"); put(W - 1, 1, 1, "barrel"); put(W - 1, 1, 2, "lantern", hanging="false")
        put(W - 1, 3, 1, "grindstone", face="floor", facing="l")
        if level >= 2:
            put(W - 1, 4, 1, "barrel"); put(W - 1, 4, 2, "barrel")
            put(W - 2, 2, 1, "rail", shape="east_west", waterlogged="false")
    elif name == "nether":
        # the nether trader's post: gold on the counter, blackstone shelves, soul light
        counter(2, 4, 1, ("gilded_blackstone", "gold_block", "crying_obsidian"))
        put(W - 1, 0, 1, "chest", facing="f"); put(W - 1, 1, 1, "chest", facing="l")
        put(0, 2, 1, "chiseled_polished_blackstone"); put(0, 2, 2, "soul_lantern", hanging="false")
        if level >= 2:
            put(W - 1, 3, 1, "polished_blackstone_bricks"); put(W - 1, 3, 2, "soul_lantern", hanging="false")
    # ---- level 3: the shopkeeper's home upstairs, the rest is the store room
    if level >= 3 and base_h is not None:
        fy = base_h + 1
        y = fy + 1
        put(W - 1, 0, y, "{color}_bed", facing="b", part="head", occupied="false")
        put(W - 1, 1, y, "{color}_bed", facing="b", part="foot", occupied="false")
        put(W - 2, 0, y, "barrel"); put(W - 2, 0, y + 1, "candle")              # night stand
        put(W - 1, 3, y, "chest", facing="l"); put(W - 1, 3, y + 1, "barrel")   # wardrobe
        put(W - 1, 2, y, "water_cauldron", level="2")                            # wash basin
        rack(W - 2, 0, y + 2)
        table(W - 3, 3)
        put(W - 3, 2, y, f"{w}_stairs", facing="b")
        for u in range(W - 4, W - 1):
            put(u, 4, y, "{color}_carpet") if D > 5 else None
        for u in range(1, max(2, W - 5)):                                       # the store room on the other side
            put(u, 0, y, "barrel"); put(u, 0, y + 1, "barrel" if u % 2 else "hay_block")
            if u % 3 == 0:
                put(u, 2, y, "chest", facing="f")
        put(door_u, 2, base_h + 4, "lantern") if base_h + 4 < h else None


def windmill(style, level):
    """The windmill (grain chain): a stone base, a timbered body and a pointed cap, four sails turned to the street.
    Inside: the millstones (grindstones), sacks and a ladder to the loft. Level 2 sets canvas on all four sails."""
    m = MAT[style]
    b = B()
    (x0, z0, x1, z1), door = SHOPS["mill"]
    cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
    H = 12
    log, stone = m["log"], m["stone"]
    wood = STYLES[style]["wood"]
    wall = MAT[style]["wall"]
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            corner = x in (x0, x1) and z in (z0, z1)
            b.put(x, -1, z, stone)
            for y in range(0, H):
                if corner:
                    b.put(x, y, z, log if y >= 4 else stone, **({"axis": "y"} if y >= 4 else {}))
                elif edge:
                    b.put(x, y, z, stone if y < 4 else wall)
                else:
                    b.put(x, y, z, "air")
            b.put(x, 4, z, f"{wood}_planks") if not edge else None
    # door, windows
    b.put(cx, 0, z0, f"{wood}_door", facing="north", half="lower", hinge="left", open="false", powered="false")
    b.put(cx, 1, z0, f"{wood}_door", facing="north", half="upper", hinge="left", open="false", powered="false")
    for x, z in ((x0, cz), (x1, cz), (cx, z1)):
        b.put(x, 2, z, "glass_pane", **(PANE_Z if x in (x0, x1) else PANE_X))
        b.put(x, 7, z, "glass_pane", **(PANE_Z if x in (x0, x1) else PANE_X))
    # the cap: a pyramid of the roof stairs
    roof_st = MAT[style]["roof"]
    for k in range(0, 5):
        lo_x, hi_x, lo_z, hi_z = x0 - 1 + k, x1 + 1 - k, z0 - 1 + k, z1 + 1 - k
        if lo_x > hi_x:
            break
        for x in range(lo_x, hi_x + 1):
            for z in range(lo_z, hi_z + 1):
                if x in (lo_x, hi_x) or z in (lo_z, hi_z):
                    f = "south" if z == lo_z else "north" if z == hi_z else "east" if x == lo_x else "west"
                    if lo_x == hi_x or lo_z == hi_z:
                        b.put(x, H + k, z, MAT[style]["roof_slab"], type="bottom", waterlogged="false")
                    else:
                        b.put(x, H + k, z, roof_st, facing=f, half="bottom", shape="straight", waterlogged="false")
                else:
                    b.put(x, H + k, z, f"{wood}_planks")     # the cap is solid: no hollow under the roof
    # the sails: a hub on the street side, four arms of fence with canvas
    hy, hz = 9, z0 - 1
    b.put(cx, hy, hz, f"{wood}_planks")
    b.put(cx, hy, z0 - 2, log, axis="z")
    for i in range(1, 6):
        for dx, dy in ((i, 0), (-i, 0), (0, i), (0, -i)):
            x, y = cx + dx, hy + dy
            b.put(x, y, z0 - 2, f"{wood}_fence")
            canvas = level >= 2 or (dx > 0 or dy > 0)
            if i >= 2 and canvas:
                sx, sy = (x, y + (1 if dx > 0 else -1)) if dx else (x + (-1 if dy > 0 else 1), y)
                b.put(sx, sy, z0 - 2, "white_wool")
    # inside: the millstones, sacks, a ladder to the loft
    b.put(cx, 0, cz, "grindstone", face="floor", facing="north")
    b.put(cx + 1, 0, cz + 2, "barrel", facing="up", open="false")
    b.put(cx - 1, 0, cz + 2, "white_wool")
    b.put(x0 + 1, 0, z1 - 1, "hay_block", axis="y")
    for y in range(0, 5):                                    # beside the window: the ladder needs the wall behind it
        b.put(x1 - 1, y, cz + 1, "ladder", facing="west", waterlogged="false")
    b.put(cx, H - 1, cz, "lantern", hanging="true", waterlogged="false")
    b.put(cx, 3, cz, "lantern", hanging="true", waterlogged="false")
    b.put(*shop_store("mill"), "barrel", facing="up", open="false")
    return b.b


def herb_beds(b, style, level):
    """The herb garden around the herbalist's shed: raised beds of herbs and vegetables with a water channel, berry
    bushes, flowers, a low fence with a gate to the street; level 2 adds a cold frame and more beds."""
    (x0, z0, x1, z1), door = SHOPS["herbs"]
    wood = STYLES[style]["wood"]
    gx0, gz0, gx1, gz1 = x0 - 3, z0 - 7, x1 + 3, z1 + 1      # the garden: x -90..-78, z 73..85
    for x in range(gx0, gx1 + 1):
        for z in range(gz0, gz1 + 1):
            if x in (gx0, gx1) or z in (gz0, gz1):
                if not (z == gz0 and abs(x - (gx0 + gx1) // 2) <= 1):
                    b.put(x, 0, z, f"{wood}_fence")
    crops = ("carrots", "potatoes", "beetroots", "wheat")
    for i, z in enumerate((gz0 + 2, gz0 + 4)):
        for x in range(gx0 + 2, gx1 - 1):
            if abs(x - (gx0 + gx1) // 2) <= 1:
                continue                                    # the path to the shed
            b.put(x, -1, z, "farmland", moisture="7")
            crop = crops[(x + i) % 4]
            b.put(x, 0, z, crop, age="3" if crop == "beetroots" else "5")
    for x in range(gx0 + 2, gx1 - 1):                     # the water channel between the beds
        if abs(x - (gx0 + gx1) // 2) > 1:
            b.put(x, -1, gz0 + 3, "water", level="0")
    for x in (gx0 + 1, gx1 - 1):
        for z in range(gz0 + 1, gz1):
            if z in (gz0 + 1, gz0 + 5, gz0 + 6):
                b.put(x, -1, z, "grass_block", snowy="false")     # bushes and flowers need soil, also in the desert
            if z in (gz0 + 1, gz0 + 5):
                b.put(x, 0, z, "sweet_berry_bush", age="3")
            elif z == gz0 + 6:
                b.put(x, 0, z, "rose_bush" if x == gx0 + 1 else "peony", half="lower")
                b.put(x, 1, z, "rose_bush" if x == gx0 + 1 else "peony", half="upper")
    for x in range(gx0 + 2, gx1 - 1, 2):
        if abs(x - (gx0 + gx1) // 2) > 1:
            b.put(x, 0, gz0 + 6, "flower_pot" if level < 2 else "potted_fern")
    b.put(gx0 + 1, 0, gz0 + 3, "composter", level="4")


def shop(style, name, level):
    """A small building in the village style with the furniture of its trade; level 2 adds more of it."""
    if name == "tavern":  # the detailed inns, one per region (see gasthaus and the regional inns)
        return {"temperate": gasthaus, "frozen": nordic_inn, "arid": moorish_inn, "highland": highland_inn, "wild": wild_inn}[style](style, level)
    m = mats(style)
    b = B()
    (x0, z0, x1, z1), door = SHOPS[name]
    h = 5 if name in ("tavern", "market", "music") else 4
    base_h = h
    if level >= 3:
        h += 4  # upper floor
    if name == "mill":
        return windmill(style, level)
    kind = "nether" if name == "nether" else "stone" if name in ("mine", "armorer", "workshop", "smelter") else "timber"
    hall(b, style, x0, z0, x1, z1, h, door, kind=kind, base_h=base_h if level >= 3 else None, sign=True,
         chimney=(x1 - 1, z0 if door == "s" else z1) if name in ("tavern", "armorer", "tannery", "bakery", "smelter", "dyehouse") else None)
    if name == "herbs":
        herb_beds(b, style, level)
    back = z0 + 1 if door == "s" else z1 - 1
    front = z1 - 1 if door == "s" else z0 + 1
    cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
    b.put(*shop_store(name), "barrel", facing="up", open="false")
    b.put(cx, h - 1, cz, "lantern", hanging="true", waterlogged="false")
    if name == "mine":
        # shaft with a ladder down to a lit gallery
        sx, sz = x0 + 2, cz
        b.put(sx, 0, sz, "spruce_trapdoor", facing="north", half="top", open="true", powered="false", waterlogged="false")
        for x in range(sx, sx + 7):
            for y in (-20, -19):
                b.put(x, y, sz, "air")
            if (x - sx) % 3 == 0:
                for y in (-20, -19):
                    b.put(x, y, sz + 1, "spruce_fence")
                if x != sx:
                    b.put(x, -18, sz, "spruce_planks")
                b.put(x, -19, sz - 1, "wall_torch", facing="south")
        b.put(sx + 6, -20, sz, "chest", facing="west", type="single", waterlogged="false")
        for y in range(-1, -21, -1):
            b.put(sx - 1, y, sz, "stone" if y < -3 else "cobblestone")      # the shaft's wall: the ladder hangs on it
            b.put(sx, y, sz, "ladder", facing="east", waterlogged="false")
    if level >= 2:
        b.put(x1 - 1, h - 1, front, "lantern", hanging="true", waterlogged="false")
    if level >= 3:
        upper_floor(b, x0, z0, x1, z1, base_h + 1, x0 + 1, cz)
        b.put(cx, base_h, cz, "lantern", hanging="true", waterlogged="false")
    shop_interior(b, style, name, level, x0, z0, x1, z1, door, h, base_h if level >= 3 else None)
    furnish(b, style, name, x0, z0, x1, z1)
    return b.b


# ---- storehouse -------------------------------------------------------------------------------------------------
# THE STOREHOUSE PLOT: x0, z0, x1, z1 of the hall, door in the middle of the north wall. This is the only place its
# position is set: the mod finds the ledger, the chests, the storekeeper's post and the growing stock from the
# template, so moving the hall means changing this line and running the generator.
STOREHOUSE = (-34, 66, -18, 74)  # south-west of the main street, on the street of the southern quarter (2x layout)
FILL_OF = {}  # blocks dict id -> [(x, y, z, name, props, stage)]: goods the mod shows as the stock grows (stage 1-8)


def storehouse_ledger():
    """The ledger on its lectern just inside the door (the template's "storage" point: right-click opens the stores)."""
    x0, z0, x1, z1 = STOREHOUSE
    return ((x0 + x1) // 2 - 2, 1, z0 + 2)


# ---- the church (Town) and the cathedral (Citadel) ----
# Style targets (user's picks, 2026-11-24): a stone village church with buttresses, tall lancet windows and a west tower
# with a spire; each region in its own historical form: a Romanesque-Gothic stone church (temperate), a Norse stave
# church with stacked steep roofs (frozen), a plain Scottish kirk with a squat tower (highland), a Mozarabic church
# with horseshoe arches and a flat-topped tower (arid), and a tiered-roof hall (wild).
CHURCH = {
    "temperate": dict(wall=("stone_bricks", "stone_bricks", "andesite", "mossy_stone_bricks"), trim="polished_andesite",
                      roof=("deepslate_tiles", "deepslate_tile_stairs", "deepslate_tile_slab"), spire=3, glass=("yellow_stained_glass_pane", "blue_stained_glass_pane"),
                      door="dark_oak", floor=("polished_andesite", "stone_bricks"), pew="spruce", form="gothic"),
    "highland": dict(wall=("cobblestone", "stone", "andesite", "mossy_cobblestone"), trim="stone_bricks",
                     roof=("deepslate_tiles", "deepslate_tile_stairs", "deepslate_tile_slab"), spire=1, glass=("glass_pane", "light_gray_stained_glass_pane"),
                     door="spruce", floor=("stone", "cobblestone"), pew="spruce", form="gothic"),
    "frozen": dict(wall=("dark_oak_planks", "dark_oak_planks", "spruce_planks", "dark_oak_planks"), trim="stripped_dark_oak_log",
                   roof=("dark_oak_planks", "dark_oak_stairs", "dark_oak_slab"), spire=3, glass=("glass_pane", "orange_stained_glass_pane"),
                   door="spruce", floor=("spruce_planks", "dark_oak_planks"), pew="spruce", form="stave"),
    "arid": dict(wall=("smooth_sandstone", "smooth_sandstone", "sandstone", "cut_sandstone"), trim="cut_sandstone",
                 roof=("terracotta", "granite_stairs", "granite_slab"), spire=0, glass=("orange_stained_glass_pane", "yellow_stained_glass_pane"),
                 door="acacia", floor=("smooth_sandstone", "terracotta"), pew="acacia", form="mozarabic"),
    "wild": dict(wall=("bamboo_planks", "bamboo_planks", "stripped_bamboo_block", "bamboo_planks"), trim="stripped_jungle_log",
                 roof=("spruce_planks", "spruce_stairs", "spruce_slab"), spire=0, glass=("glass_pane", "green_stained_glass_pane"),
                 door="jungle", floor=("jungle_planks", "bamboo_mosaic"), pew="bamboo", form="tiered"),
}
CHURCH_FRONT = -66     # the church's door faces east, toward the west street (x -60..-56), past its clear strip
CHURCH_AXIS = -48      # (room north of the churchyard for the way to the bard's house)


def church_body(b, style, W, L, H, tower, towers=1):
    """A church in the local frame: the nave x 0..W-1, z 0..L-1, the entrance and tower(s) at the south end (z >= L),
    the apse at the north end. H: wall height. tower: the tower's side. Returns the local z of the front step."""
    P = CHURCH[style]
    wall = lambda x, y, z: pick(P["wall"], x, y, z)
    roof, rstair, rslab = P["roof"]
    cx = (W - 1) // 2
    form = P["form"]
    # plinth and floor
    for x in range(-1, W + 1):
        for z in range(-1, L + 1):
            b.put(x, -1, z, P["trim"] if x in (-1, W) or z in (-1, L) else "stone")
            if 0 <= x < W and 0 <= z < L:
                b.put(x, 0, z, pick(P["floor"], x, 0, z) if (x + z) % 2 else P["floor"][0])
    # walls, buttresses and lancet windows on the long sides
    for z in range(0, L):
        for x in (0, W - 1):
            for y in range(1, H + 1):
                win = z % 4 == 2 and 2 <= z <= L - 3 and 2 <= y <= H - 2 and form != "tiered"
                if win:
                    b.put(x, y, z, P["glass"][(y + z // 4) % 2] if form == "gothic" else "glass_pane", **PANE_Z)
                else:
                    b.put(x, y, z, P["trim"] if y == H or form == "stave" and y in (1, H) else wall(x, y, z))
            if form == "mozarabic" and z % 4 == 2 and 2 <= z <= L - 3:
                b.put(x, H - 1, z, "smooth_sandstone_stairs", facing="south", half="top", shape="straight", waterlogged="false")
        if z % 4 == 0 and 0 < z < L - 1 and form in ("gothic", "mozarabic"):
            for x, f in ((-1, "west"), (W, "east")):
                for y in range(0, H - 2):
                    b.put(x, y, z, P["trim"])
                b.put(x, H - 2, z, P["trim"].replace("polished_", "polished_") + "_stairs" if P["trim"].startswith("polished") else
                      ("stone_brick_stairs" if "stone" in P["trim"] else "sandstone_stairs"), facing={"west": "east", "east": "west"}[f], **ST)
    # the back wall and its gable, the apse beyond it
    for x in range(0, W):
        for y in range(1, H + 1):
            b.put(x, y, 0, wall(x, y, 0) if not (x == cx and 3 <= y <= H - 2) else P["glass"][0], **(PANE_X if x == cx and 3 <= y <= H - 2 else {}))
    apse = [(x, z) for z in range(-4, 0) for x in range(cx - 3 + max(0, -z - 2), cx + 4 - max(0, -z - 2))]
    for x, z in apse:
        b.put(x, -1, z, P["trim"])
        b.put(x, 0, z, P["floor"][0])
        edge = (x - 1, z) not in apse or (x + 1, z) not in apse or (x, z - 1) not in apse
        for y in range(1, H - 1):
            if edge:
                b.put(x, y, z, P["glass"][1] if y in (3, 4, 5) and x == cx and z == -4 else wall(x, y, z),
                      **(PANE_X if y in (3, 4, 5) and x == cx and z == -4 else {}))
            elif (x, y, z) in b.b:
                del b.b[(x, y, z)]
        b.put(x, H - 1, z, rslab, type="bottom", waterlogged="false")
    for x in range(cx - 3, cx + 4):
        if (x, 0, -1) in b.b:
            for y in range(1, H):
                b.b.pop((x, y, 0), None) if x != cx else None
    # the roof over the nave
    if form == "tiered":
        steps = (1,) * ((W + 2) // 2)
    elif form == "mozarabic":
        steps = (1, 0, 1, 0, 1, 0, 1, 0, 1)[: (W + 2) // 2]
        steps = tuple(max(1, s) if i % 2 == 0 else 0 for i, s in enumerate(steps)) or (1,)
        steps = (1,) * ((W + 2) // 2)
    else:
        steps = (1, 1, 2, 2, 2, 2, 2, 2, 2)[: (W + 2) // 2]
    top, low = zroof(b, -1, W, -1, L - 1, H + 1, steps, lambda x, y, z: roof, lambda x, y, z: rstair, rslab)
    for x in range(0, W):                  # the front wall (behind the tower) and both gables up to the roof
        for y in range(1, H + 1):
            b.put(x, y, L - 1, P["trim"] if y == H else wall(x, y, L - 1))
        for z in (0, L - 1):
            for y in range(H + 1, low.get(x, H + 1)):
                b.put(x, y, z, wall(x, y, z))
    if form == "stave":
        # the stave church's skirt: a low roof round the nave, under the windows
        for z in range(-1, L):
            for x, f in ((-2, "east"), (W + 1, "west")):
                b.put(x, 4, z, rstair, facing=f, **ST)
                b.put(x, 0, z, P["trim"]) if z % 3 == 0 else None
                for y in (1, 2, 3):
                    b.put(x, y, z, "dark_oak_fence") if z % 3 == 0 else None
    # interior: pews either side of the aisle, the altar under the east window, lanterns
    for z in range(5, L - 3, 2):
        for x in range(1, W - 1):
            if abs(x - cx) >= 1:
                b.put(x, 1, z, f"{P['pew']}_stairs", facing="south", **ST)
    for z in range(2, L - 1):
        b.put(cx, 1, z, "{color}_carpet")
    b.put(cx, 1, 2, "chiseled_stone_bricks" if form != "arid" else "chiseled_sandstone")
    b.put(cx, 2, 2, "candle", candles="3", lit="true", waterlogged="false")
    b.put(cx - 1, 1, 2, f"{P['pew']}_slab", type="top", waterlogged="false")
    b.put(cx + 1, 1, 2, f"{P['pew']}_slab", type="top", waterlogged="false")
    b.put(cx - 1, 2, 2, "candle", candles="2", lit="true", waterlogged="false")
    b.put(cx + 1, 2, 2, "candle", candles="2", lit="true", waterlogged="false")
    b.put(cx + 2, 1, 3, "lectern", facing="south", has_book="false", powered="false")
    for z in range(4, L - 2, 6):              # lanterns on chains from the ridge
        for y in range(H - 1, low.get(cx, H + 1)):
            b.put(cx, y, z, "iron_chain", axis="y", waterlogged="false")
        b.put(cx, H - 2, z, "lantern", hanging="true", waterlogged="false")
    for x in (1, W - 2):
        wall_banner(b, x, H - 2, 1, "south")
    # the tower(s) at the front
    fronts = []
    tx_list = [cx - (tower - 1) // 2] if towers == 1 else [0, W - tower]
    zf = L
    for tx in tx_list:
        TH = H + 12 if towers == 1 else H + 19   # twin towers rise well over the nave's ridge
        for x in range(tx, tx + tower):
            for z in range(zf, zf + tower):
                edge = x in (tx, tx + tower - 1) or z in (zf, zf + tower - 1)
                b.put(x, -1, z, P["trim"])
                if not edge:
                    b.put(x, 0, z, P["floor"][0])
                    continue
                for y in range(0, TH + 1):
                    corner = x in (tx, tx + tower - 1) and z in (zf, zf + tower - 1)
                    belfry = not corner and TH - 4 <= y <= TH - 2 and (x - tx) % (tower - 1) != 0 or not corner and TH - 4 <= y <= TH - 2 and (z - zf) % (tower - 1) != 0
                    if belfry and form != "stave":
                        # louvres in the belfry's openings (the bell is heard, nobody climbs in)
                        b.put(x, y, z, "iron_bars" if form in ("gothic", "mozarabic") else f"{P['door']}_fence",
                              **({"north": "false", "south": "false", "east": "false", "west": "false", "waterlogged": "false"}))
                        if y == TH - 2 and form == "mozarabic":
                            b.put(x, y, z, "smooth_sandstone_stairs", facing="north" if z == zf + tower - 1 else "south" if z == zf else "east" if x == tx else "west", half="top", shape="straight", waterlogged="false")
                    else:
                        b.put(x, y, z, P["trim"] if corner or y in (0, TH) else wall(x, y, z))
        # the bell
        bx, bz = tx + tower // 2, zf + tower // 2
        b.put(bx, TH - 1, bz, "bell", attachment="ceiling", facing="north", powered="false")
        for x in range(tx + 1, tx + tower - 1):
            for z in range(zf + 1, zf + tower - 1):
                b.put(x, TH, z, roof if form != "mozarabic" else P["trim"])
        # spire / cap
        if form == "mozarabic":
            for x in range(tx, tx + tower):
                for z in range(zf, zf + tower):
                    if (x in (tx, tx + tower - 1) or z in (zf, zf + tower - 1)) and (x + z) % 2 == 0:
                        b.put(x, TH + 1, z, P["trim"])
            b.put(bx, TH + 1, bz, "lantern", hanging="false", waterlogged="false")
        elif form == "tiered":
            # stacked roofs, each on a short drum standing on the solid roof below (a pagoda's tiers)
            y0, x0, z0, sz = TH + 1, tx - 1, zf - 1, tower + 2
            while sz >= 3:
                pyramid_roof(b, x0, z0, sz, y0, roof, rstair, 1, True, None, solid=True)
                x0, z0, sz = x0 + 2, z0 + 2, sz - 4
                if sz < 3:
                    break
                for x in range(x0, x0 + sz):          # (solid: no hollow nobody can reach)
                    for z in range(z0, z0 + sz):
                        for y in range(y0 + 1, y0 + 8):   # tall enough that the tier above doesn't roof the one below
                            b.put(x, y, z, P["trim"] if x in (x0, x0 + sz - 1) and z in (z0, z0 + sz - 1) else wall(x, y, z))
                x0, z0, sz, y0 = x0 - 1, z0 - 1, sz + 2, y0 + 8
            top = max(y for (x, y, z) in b.b if (x, z) == (bx, bz))
            b.put(bx, top + 1, bz, "lightning_rod", facing="up", powered="false", waterlogged="false")
        else:
            rise = P["spire"]
            o = 1 if towers == 1 else 0           # twin spires stand on their towers' walls (no overhang to clash)
            pyramid_roof(b, tx - o, zf - o, tower + 2 * o, TH + 1, roof, rstair, rise, form == "stave",
                         ("lightning_rod", dict(facing="up", powered="false", waterlogged="false")), solid=True)
        fronts.append((tx, tx + tower - 1))
    # the door: through the tower (one tower) or between the towers
    dz = zf + tower - 1 if towers == 1 else L - 1
    if towers == 2:
        # the porch between the towers: its front flush with theirs, roofed, open to the nave behind
        front = zf + tower - 1
        for x in range(tower, W - tower):
            for z in range(L, front + 1):
                b.put(x, -1, z, P["trim"])
                b.put(x, 0, z, P["floor"][0])
                b.put(x, H + 3, z, P["trim"])
            for y in range(1, H + 3):
                b.put(x, y, front, P["trim"] if y in (H + 2,) else wall(x, y, front))
            for y in range(H + 4, H + 7):
                if abs(x - cx) <= (H + 6 - y):
                    b.put(x, y, front, wall(x, y, front))
        b.put(cx, 6, front, P["glass"][0], **PANE_X)
        b.put(cx, 7, front, P["glass"][1], **PANE_X)
        for y in range(1, 4):
            for x in (cx - 1, cx, cx + 1):
                b.b.pop((x, y, L - 1), None)
        dz = front
    for y in range(1, 4):
        for x in (cx - 1, cx, cx + 1) if towers == 2 else (cx,):
            b.b.pop((x, y, dz), None)
    b.put(cx, 1, dz, f"{P['door']}_door", facing="south", half="lower", hinge="left", open="false", powered="false")
    b.put(cx, 2, dz, f"{P['door']}_door", facing="south", half="upper", hinge="left", open="false", powered="false")
    if towers == 2:
        for x in (cx - 1, cx + 1):
            b.put(x, 1, dz, f"{P['door']}_door", facing="south", half="lower", hinge="right" if x < cx else "left", open="false", powered="false")
            b.put(x, 2, dz, f"{P['door']}_door", facing="south", half="upper", hinge="right" if x < cx else "left", open="false", powered="false")
    # the opening through the tower into the nave
    if towers == 1:
        for z in range(L - 1, dz):
            for y in range(1, 4):
                b.b.pop((cx, y, z), None)
    arch = f"{'stone_brick' if form in ('gothic',) else 'sandstone' if form == 'mozarabic' else P['door']}_stairs"
    b.put(cx - 1, 3, dz + 1, arch, facing="east", half="top", shape="straight", waterlogged="false") if towers == 1 else None
    b.put(cx + 1, 3, dz + 1, arch, facing="west", half="top", shape="straight", waterlogged="false") if towers == 1 else None
    for x in range(cx - 2, cx + 3):
        b.put(x, 0, dz + 1, f"{'stone_brick' if form != 'mozarabic' else 'sandstone'}_slab", type="bottom", waterlogged="false")
    return dz + 1


def church(style, level):
    """The church (level 1, Town) and the cathedral (level 2, Citadel) on the reserved plot: door east to the street."""
    loc = B()
    if level == 1:
        front = church_body(loc, style, 11, 21, 9, 7)
    else:
        front = church_body(loc, style, 15, 25, 12, 6, towers=2)
        # the transept: arms east and west of the crossing (local x), as high as the nave
        P = CHURCH[style]
        for z in range(8, 15):
            for x in list(range(-6, 0)) + list(range(15, 21)):
                loc.put(x, -1, z, P["trim"])
                loc.put(x, 0, z, P["floor"][0])
                edge = x in (-6, 20) or z in (8, 14)
                for y in range(1, 13):
                    if edge:
                        win = x in (-6, 20) and z == 11 and 3 <= y <= 10
                        loc.put(x, y, z, P["glass"][y % 2] if win else pick(P["wall"], x, y, z), **(PANE_Z if win else {}))
            for x in (0, 14):
                for y in range(1, 12):
                    loc.b.pop((x, y, z), None) if 9 <= z <= 13 else None
        roof, rstair, rslab = P["roof"]
        # the transept roof: the nave's pitch, its ridge across the nave (lower than the nave's)
        steps = (1, 1, 2, 2)
        under = {}
        for x in list(range(-7, 1)) + list(range(14, 22)):
            h = 12
            for k, st_ in enumerate(steps):
                lo, h = h + 1, h + st_
                under[7 + k] = under[15 - k] = h
                for z, f in ((7 + k, "south"), (15 - k, "north")):
                    for y in range(lo, h):
                        loc.put(x, y, z, roof)
                    loc.put(x, h, z, rstair, facing=f, **ST)
            for y in range(13, h + 2):
                loc.put(x, y, 11, roof)
            loc.put(x, h + 2, 11, rslab, type="bottom", waterlogged="false")
            if x in (-6, 20):                 # the gable ends: wall up under the roof
                for z in range(8, 15):
                    for y in range(13, under.get(z, h + 2)):
                        if (x, y, z) not in loc.b:
                            loc.put(x, y, z, pick(P["wall"], x, y, z))
    # into the site frame: turned so the door faces east, the axis on CHURCH_AXIS
    W = 11 if level == 1 else 15
    turned_ = turned(loc.b, False)          # local south -> east
    dx = CHURCH_FRONT - max(z for _x, _y, z in loc.b)    # the frontmost block (step or tower) on CHURCH_FRONT
    dz = CHURCH_AXIS + (W - 1) // 2
    b = B()
    for (x, y, z), v in turned_.items():
        b.b[(x + dx, y, z + dz)] = v
    # the churchyard: a low wall with a gate to the street, a path, headstones and a tree
    wallb = {"temperate": "cobblestone_wall", "highland": "cobblestone_wall", "frozen": "spruce_fence", "arid": "sandstone_wall",
             "wild": "bamboo_fence"}[style]
    xs = [x for x, y, z in b.b]
    zs = [z for x, y, z in b.b]
    x0, x1, z0, z1 = min(xs) - 3, CHURCH_FRONT + 1, min(zs) - 4, max(zs) + 4
    gate_z = CHURCH_AXIS
    for x in range(x0, x1 + 1):
        for z in (z0, z1):
            b.put(x, 0, z, wallb, **({"up": "true", "north": "none", "south": "none", "east": "low", "west": "low", "waterlogged": "false"} if wallb.endswith("_wall") else {"north": "false", "south": "false", "east": "true", "west": "true", "waterlogged": "false"}))
    for z in range(z0, z1 + 1):
        for x in (x0, x1):
            if x == x1 and abs(z - gate_z) <= 1:
                continue
            b.put(x, 0, z, wallb, **({"up": "true", "north": "low", "south": "low", "east": "none", "west": "none", "waterlogged": "false"} if wallb.endswith("_wall") else {"north": "true", "south": "true", "east": "false", "west": "false", "waterlogged": "false"}))
    for x in range(CHURCH_FRONT - 1, x1 + 1):
        for z in range(gate_z - 1, gate_z + 2):
            if (x, 0, z) not in b.b or x >= CHURCH_FRONT:
                b.put(x, -1, z, "gravel" if style != "arid" else "smooth_sandstone")
    if style in ("temperate", "highland", "frozen"):
        stones = [(x, z) for x in range(x0 + 3, CHURCH_FRONT - 4, 4) for z in (z0 + 2, z1 - 2)]
        for i, (x, z) in enumerate(stones):
            if (x, 0, z) not in b.b and (x, 1, z) not in b.b:
                b.put(x, 0, z, "mossy_stone_brick_wall" if i % 2 else "stone_brick_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
                b.put(x + 1, 0, z, pick(("poppy", "cornflower", "lily_of_the_valley", "oxeye_daisy"), x, 0, z))
    tree = (x0 + 2, z1 - 2) if style != "arid" else None
    return b.b


# ---- the town hall with its clock tower (Town) ----
# Style target (user's pick, 2026-11-24): a medieval clock tower on a civic hall. A German Rathaus: gable to the street,
# an open arcade on the ground floor (the market hall under the council), the council chamber above, a clock tower
# over the front with a belfry and a spire. Each region in its own materials and roof form.
TOWNHALL = {
    "temperate": dict(base=("stone_bricks", "andesite", "stone_bricks", "mossy_stone_bricks"), frame="stripped_dark_oak_log", fill="calcite",
                      roof=("deepslate_tiles", "deepslate_tile_stairs", "deepslate_tile_slab"), door="dark_oak", floor="spruce_planks", flat=False),
    "frozen": dict(base=("cobblestone", "stone", "cobblestone", "mossy_cobblestone"), frame="stripped_spruce_log", fill="spruce_planks",
                   roof=("dark_oak_planks", "dark_oak_stairs", "dark_oak_slab"), door="spruce", floor="spruce_planks", flat=False),
    "highland": dict(base=("stone_bricks", "cobblestone", "stone", "stone_bricks"), frame="stone_bricks", fill="cobblestone",
                     roof=("deepslate_tiles", "deepslate_tile_stairs", "deepslate_tile_slab"), door="spruce", floor="spruce_planks", flat=False),
    "arid": dict(base=("cut_sandstone", "sandstone", "cut_sandstone", "smooth_sandstone"), frame="cut_sandstone", fill="smooth_sandstone",
                 roof=("terracotta", "granite_stairs", "granite_slab"), door="acacia", floor="acacia_planks", flat=True),
    "wild": dict(base=("mossy_cobblestone", "cobblestone", "mossy_cobblestone", "stone"), frame="stripped_jungle_log", fill="bamboo_planks",
                 roof=("spruce_planks", "spruce_stairs", "spruce_slab"), door="jungle", floor="bamboo_planks", flat=False),
}
TOWNHALL_AT = (48, -7)   # the hall's local origin in the site: east of the square, front (south) on the east side street


def townhall(style, level):
    P = TOWNHALL[style]
    roof, rstair, rslab = P["roof"]
    b = B()
    W, L = 11, 17                               # x 0..10, z 0..16; the front (south) is the gable to the street
    cx = W // 2
    base = lambda x, y, z: pick(P["base"], x, y, z)
    for x in range(-1, W + 1):
        for z in range(-1, L + 1):
            b.put(x, -1, z, "stone_bricks" if style != "arid" else "cut_sandstone")
            if 0 <= x < W and 0 <= z < L:
                b.put(x, 0, z, "polished_andesite" if (x + z) % 2 and style != "arid" else "smooth_stone" if style != "arid" else "smooth_sandstone")
    # ground floor (y 1..4): stone walls, an open arcade at the front: three bays under arches
    cols = (0, 4, 6, 10)
    for z in range(0, L):
        for x in range(0, W):
            edge = x in (0, W - 1) or z in (0, L - 1)
            if not edge:
                continue
            for y in range(1, 5):
                if z == L - 1 and x not in cols:     # the arcade's openings
                    if y == 4:
                        b.put(x, y, z, base(x, y, z))
                    elif y == 3 and x in (1, 3, 7, 9):
                        b.put(x, y, z, "stone_brick_stairs" if style != "arid" else "sandstone_stairs",
                              facing="east" if x in (1, 7) else "west", half="top", shape="straight", waterlogged="false")
                    continue
                win = x in (0, W - 1) and z % 4 == 2 and 2 <= y <= 3
                b.put(x, y, z, "glass_pane" if win else base(x, y, z), **(PANE_Z if win else {}))
    # the inner wall behind the arcade with the hall's door
    for x in range(1, W - 1):
        for y in range(1, 5):
            b.put(x, y, L - 4, base(x, y, L - 4))
    for z in range(L - 4, L):
        for x in (0, W - 1):
            for y in range(1, 5):
                b.put(x, y, z, base(x, y, z))
    for y in (1, 2):
        b.b.pop((cx, y, L - 4), None)
    b.put(cx, 1, L - 4, f"{P['door']}_door", facing="south", half="lower", hinge="left", open="false", powered="false")
    b.put(cx, 2, L - 4, f"{P['door']}_door", facing="south", half="upper", hinge="left", open="false", powered="false")
    b.put(cx, 3, L - 3, "lantern", hanging="true", waterlogged="false")
    b.put(cx, 4, L - 3, P["frame"] if "log" in P["frame"] else base(cx, 4, L - 3), **({"axis": "x"} if "log" in P["frame"] else {}))
    # the upper floor (y 5..9): timber frame (or stone), the council chamber
    for x in range(0, W):
        for z in range(0, L):
            b.put(x, 5, z, P["floor"] if 0 < x < W - 1 and 0 < z < L - 1 else (P["frame"] if "log" in P["frame"] else base(x, 5, z)),
                  **({"axis": "z" if x in (0, W - 1) else "x"} if "log" in P["frame"] and not (0 < x < W - 1 and 0 < z < L - 1) else {}))
    for z in range(0, L):
        for x in range(0, W):
            if not (x in (0, W - 1) or z in (0, L - 1)):
                continue
            along_x = z in (0, L - 1)
            u = x if along_x else z
            post = u % 4 == 0 or (along_x and x in (0, W - 1)) or (not along_x and z in (0, L - 1))
            for y in range(6, 10):
                if post:
                    b.put(x, y, z, P["frame"], **({"axis": "y"} if "log" in P["frame"] else {}))
                elif y == 9:
                    b.put(x, y, z, P["frame"], **({"axis": "x" if along_x else "z"} if "log" in P["frame"] else {}))
                elif y in (7, 8) and u % 4 in (1, 2, 3) and u % 4 != 0 and (u % 4 == 2 or along_x):
                    b.put(x, y, z, "glass_pane", **(PANE_X if along_x else PANE_Z))
                else:
                    b.put(x, y, z, P["fill"])
    # stairs up inside (along the west wall), the council table, the steward's desk
    for i, z in enumerate(range(2, 7)):
        b.put(1, 1 + i, z, f"{P['door']}_stairs", facing="south", **ST)
        for y in range(2 + i, 6):
            b.b.pop((1, y, z), None)
        b.b.pop((1, 5, z), None)
    for z in range(4, 12):
        b.put(cx, 6, z, f"{P['door']}_slab", type="top", waterlogged="false")
        for x, f in ((cx - 1, "east"), (cx + 1, "west")):
            if z % 2 == 0:
                b.put(x, 6, z, f"{P['door']}_stairs", facing=f, **ST)
    b.put(cx, 1, 2, "lectern", facing="south", has_book="false", powered="false")     # the steward's desk, in the hall
    b.put(cx, 2, 1, "{color}_wall_banner", facing="south")
    b.put(cx, 7, 1, "{color}_wall_banner", facing="south")
    for x in (2, W - 3):
        b.put(x, 6, 1, "bookshelf")
        b.put(x, 7, 1, "bookshelf")
    b.put(cx, 8, 8, "lantern", hanging="true", waterlogged="false")
    b.put(cx, 9, 8, P["frame"] if "log" in P["frame"] else base(cx, 9, 8), **({"axis": "x"} if "log" in P["frame"] else {}))
    for x in range(1, W - 1):
        b.put(x, 9, 8, P["frame"] if "log" in P["frame"] else base(x, 9, 8), **({"axis": "x"} if "log" in P["frame"] else {}))
    # benches and barrels in the arcade
    for x in (2, 8):
        b.put(x, 1, L - 3, f"{P['door']}_stairs", facing="south", **ST)
    b.put(1, 1, L - 2, "barrel", facing="up", open="false")
    b.put(W - 2, 1, L - 2, "barrel", facing="up", open="false")
    # the roof
    if P["flat"]:
        for x in range(-1, W + 1):
            for z in range(-1, L + 1):
                b.put(x, 10, z, roof if 0 <= x < W and 0 <= z < L else rslab, **({} if 0 <= x < W and 0 <= z < L else {"type": "bottom", "waterlogged": "false"}))
                if x in (-1, W) or z in (-1, L):
                    if (x + z) % 2 == 0:
                        b.put(x, 11, z, P["frame"])
        low = {x: 11 for x in range(W)}
    else:
        top, low = zroof(b, -1, W, -1, L - 1, 10, (1, 1, 2, 2, 2, 2), lambda x, y, z: roof, lambda x, y, z: rstair, rslab)
        for z in (0, L - 1):
            for x in range(0, W):
                for y in range(10, low.get(x, 10)):
                    b.put(x, y, z, P["fill"] if "log" in P["frame"] else base(x, y, z))
            for y in range(11, 14):
                b.put(cx, y, z, "glass_pane", **PANE_X) if y == 12 else None
        # dormers on both roof sides
        for z in (5, 11):
            for x, f in ((0, "west"), (W - 1, "east")):
                pass
    # the clock tower over the front: 5 x 5, clock faces, a belfry with louvres, a spire
    tx, tz, T = cx - 2, L - 3, 5
    top_y = 21
    for x in range(tx, tx + T):
        for z in range(tz, tz + T):
            edge = x in (tx, tx + T - 1) or z in (tz, tz + T - 1)
            corner = x in (tx, tx + T - 1) and z in (tz, tz + T - 1)
            for y in range(10, top_y + 1):
                if not edge:
                    b.b.pop((x, y, z), None)
                    continue
                if 18 <= y <= 19 and not corner:
                    b.put(x, y, z, "iron_bars" if style != "frozen" and style != "wild" else f"{P['door']}_fence",
                          north="false", south="false", east="false", west="false", waterlogged="false")
                else:
                    b.put(x, y, z, P["frame"] if corner or y in (17, top_y) else base(x, y, z),
                          **({"axis": "y"} if "log" in P["frame"] and (corner or y in (17, top_y)) else {}))
    for x in range(tx + 1, tx + T - 1):
        for z in range(tz + 1, tz + T - 1):
            b.put(x, top_y, z, base(x, top_y, z))
            b.put(x, 10, z, P["floor"])
    b.put(cx, top_y - 1, tz + 2, "bell", attachment="ceiling", facing="south", powered="false")
    # clock faces on the three sides you see from the street (14..16): a pale disc, the hands a dark button
    for face, (fx, fz, d) in {"south": (cx, tz + T - 1, (1, 0)), "east": (tx + T - 1, tz + 2, (0, 1)), "west": (tx, tz + 2, (0, 1))}.items():
        for k in (-1, 0, 1):
            for y in (14, 15, 16):
                b.put(fx + d[0] * k, y, fz + d[1] * k, "calcite" if (k, y) != (0, 15) else "smooth_quartz")
        ox, oz = {"south": (0, 1), "east": (1, 0), "west": (-1, 0)}[face]
        b.put(fx + ox, 15, fz + oz, "polished_blackstone_button", face="wall", facing=face, powered="false")
        b.put(fx + ox, 16, fz + oz, "polished_blackstone_button", face="wall", facing=face, powered="false")
    if P["flat"]:
        for x in range(tx - 1, tx + T + 1):
            for z in range(tz - 1, tz + T + 1):
                if (x in (tx - 1, tx + T) or z in (tz - 1, tz + T)) and (x + z) % 2 == 0:
                    b.put(x, top_y + 1, z, P["frame"])
        b.put(cx, top_y + 1, tz + 2, "lantern", hanging="false", waterlogged="false")
    else:
        pyramid_roof(b, tx - 1, tz - 1, T + 2, top_y + 1, roof, rstair, 2 if style in ("temperate", "highland") else 1,
                     style in ("wild", "frozen"), ("lightning_rod", dict(facing="up", powered="false", waterlogged="false")), solid=True)
    # the forecourt: paving in front of the arcade to the street, a step up along its whole front
    for x in range(-1, W + 1):
        for z in (L, L + 1):
            if (x, 0, z) not in b.b:
                b.put(x, -1, z, "stone_bricks" if style != "arid" else "cut_sandstone")
    for x in range(0, W):
        b.put(x, 0, L, "stone_brick_slab" if style != "arid" else "cut_sandstone_slab", type="bottom", waterlogged="false")
    wall_banner(b, 0 - 1, 7, L - 1, "west") if False else None
    out = B()
    ox, oz = TOWNHALL_AT
    for (x, y, z), v in b.b.items():
        out.b[(x + ox, y, z + oz)] = v
    return out.b


# ---- the palace garden (Castle), beside the lord's house ----
# A formal garden in each region's own tradition: a parterre with box hedges and a fountain (temperate), a walled rose
# garden (highland), a winter garden of spruce and berries (frozen), a Moorish four-part garden with water channels
# (arid), a pond garden with bamboo and stepping stones (wild).
GARDEN_AT = (66, -94, 92, -77)     # x0, z0, x1, z1 in the site, east of the lord's house
GARDEN = {
    "temperate": dict(hedge="oak_leaves", path="gravel", edge="stone_brick_wall", basin="stone_bricks", trim="polished_andesite",
                      flowers=("red_tulip", "white_tulip", "allium", "cornflower", "oxeye_daisy"), tall=("rose_bush", "peony", "lilac"), bench="spruce"),
    "highland": dict(hedge="spruce_leaves", path="gravel", edge="cobblestone_wall", basin="cobblestone", trim="stone_bricks",
                     flowers=("poppy", "azure_bluet", "blue_orchid"), tall=("rose_bush", "rose_bush", "peony"), bench="spruce"),
    "frozen": dict(hedge="spruce_leaves", path="packed_ice", edge="spruce_fence", basin="cobblestone", trim="stripped_spruce_log",
                   flowers=("lily_of_the_valley", "white_tulip"), tall=("sweet_berry_bush",), bench="spruce"),
    "arid": dict(hedge="acacia_leaves", path="smooth_sandstone", edge="sandstone_wall", basin="cut_sandstone", trim="chiseled_sandstone",
                 flowers=("orange_tulip", "red_tulip", "dandelion"), tall=("rose_bush",), bench="acacia"),
    "wild": dict(hedge="jungle_leaves", path="mossy_cobblestone", edge="bamboo_fence", basin="mossy_stone_bricks", trim="mossy_stone_bricks",
                 flowers=("pink_tulip", "blue_orchid", "allium"), tall=("large_fern", "large_fern", "peony"), bench="bamboo"),
}


def wall_props(name, ns, ew):
    if name.endswith("_wall"):
        return dict(up="true", north="low" if ns else "none", south="low" if ns else "none", east="low" if ew else "none",
                    west="low" if ew else "none", waterlogged="false")
    return dict(north=str(ns).lower(), south=str(ns).lower(), east=str(ew).lower(), west=str(ew).lower(), waterlogged="false")


def garden(style, level):
    P = GARDEN[style]
    b = B()
    x0, z0, x1, z1 = GARDEN_AT
    cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
    gate_x = cx
    # border: a low wall or fence all round, a gate in the south side
    for x in range(x0, x1 + 1):
        for z in (z0, z1):
            if z == z1 and abs(x - gate_x) <= 1:
                continue
            b.put(x, 0, z, P["edge"], **wall_props(P["edge"], False, True))
    for z in range(z0, z1 + 1):
        for x in (x0, x1):
            b.put(x, 0, z, P["edge"], **wall_props(P["edge"], True, False))
    for x in (gate_x - 1, gate_x + 1):
        b.put(x, 0, z1, P["trim"])
        b.put(x, 1, z1, "lantern", hanging="false", waterlogged="false")
    # paths: a cross through the middle and a ring inside the border
    path = set()
    for x in range(x0 + 1, x1):
        for z in range(z0 + 1, z1):
            if x in (x0 + 2, x1 - 2) or z in (z0 + 2, z1 - 2) or abs(x - cx) <= 1 or abs(z - cz) <= 1:
                path.add((x, z))
    for x in range(gate_x - 1, gate_x + 2):
        for z in range(z1 - 2, z1 + 1):
            path.add((x, z))
    for (x, z) in path:
        b.put(x, -1, z, P["path"] if style != "frozen" else pick(("packed_ice", "snow_block", "packed_ice"), x, 0, z))
    # the beds between the paths: a hedge rim, flowers inside, a topiary at the inner corner
    for qx in ((x0 + 3, cx - 2), (cx + 2, x1 - 3)):
        for qz in ((z0 + 3, cz - 2), (cz + 2, z1 - 3)):
            for x in range(qx[0], qx[1] + 1):
                for z in range(qz[0], qz[1] + 1):
                    rim = x in qx or z in qz
                    b.put(x, -1, z, "grass_block" if style != "arid" else "coarse_dirt", snowy="false") if style != "arid" else b.put(x, -1, z, "coarse_dirt")
                    if style == "arid" and (x == (qx[0] + qx[1]) // 2 or z == (qz[0] + qz[1]) // 2):
                        b.put(x, -1, z, "water", level="0")         # the four-part garden's channels
                        b.put(x, -2, z, P["basin"])
                        continue
                    if rim:
                        b.put(x, 0, z, P["hedge"], distance="7", persistent="true", waterlogged="false")
                    else:
                        f = pick(P["flowers"] + P["tall"], x, 0, z)
                        if f in ("rose_bush", "peony", "lilac", "large_fern"):
                            b.put(x, 0, z, f, half="lower")
                            b.put(x, 1, z, f, half="upper")
                        elif f == "sweet_berry_bush":
                            b.put(x, 0, z, f, age="3")
                        else:
                            b.put(x, 0, z, f)
            tx = qx[1] if qx[0] < cx else qx[0]
            tz = qz[1] if qz[0] < cz else qz[0]
            for y in (0, 1, 2):
                b.put(tx, y, tz, P["hedge"], distance="7", persistent="true", waterlogged="false")
    # the fountain in the middle: a basin, a column with water falling from it
    for x in range(cx - 3, cx + 4):
        for z in range(cz - 3, cz + 4):
            d = max(abs(x - cx), abs(z - cz))
            for y in (0, 1, 2):
                b.b.pop((x, y, z), None)         # (the beds' corners give way to the fountain)
            if d == 3:
                b.put(x, 0, z, P["basin"] if style != "wild" else "mossy_stone_brick_slab", **({} if style != "wild" else {"type": "bottom", "waterlogged": "false"}))
                b.put(x, -1, z, P["basin"])
            elif d <= 2:
                b.put(x, -1, z, "water", level="0")
                b.put(x, -2, z, P["basin"])
    for y in range(-2, 3):                    # the column stands on the basin's floor
        b.put(cx, y, cz, P["trim"])
    b.put(cx, 3, cz, "water", level="0") if style != "frozen" else b.put(cx, 3, cz, "lantern", hanging="false", waterlogged="false")
    # benches facing the fountain, lanterns on posts at the path crossings
    for (x, z, f) in ((cx - 5, cz, "east"), (cx + 5, cz, "west"), (cx, cz - 5, "south")):
        b.put(x, 0, z, f"{P['bench']}_stairs", facing={"east": "west", "west": "east", "south": "north"}[f], **ST)
    for (x, z) in ((x0 + 2, z0 + 2), (x1 - 2, z0 + 2), (x0 + 2, z1 - 2), (x1 - 2, z1 - 2)):
        b.put(x, 0, z, P["edge"] if P["edge"].endswith("_wall") else f"{P['bench']}_fence", **wall_props(P["edge"] if P["edge"].endswith("_wall") else "x_fence", False, False))
        b.put(x, 1, z, "lantern", hanging="false", waterlogged="false")
    return b.b


# ---- the covered market hall (Town) and the belfry (Castle) ----
# Picks (user, 2026-11-24): a medieval trading hall / marketplace. An open hall: a great roof on heavy posts over a stone
# floor, stalls under it, open on every side; market day fills it (see 19.11). The belfry: a free-standing bell tower by
# the square, its bells ring when the signal fires are lit.
MARKETHALL_AT = (-19, -16)     # x0, z0 of the 13 x 17 plot west of the keep, its long side to the square
BELFRY_AT = (21, -3)           # x0, z0 of the 9 x 9 plot at the square's north-east corner


def markethall(style, level):
    P = TOWNHALL[style]
    roof, rstair, rslab = P["roof"]
    b = B()
    W, L = 13, 17
    x0, z0 = MARKETHALL_AT
    post = P["frame"] if "log" in P["frame"] else P["base"][0]
    for x in range(W):
        for z in range(L):
            b.put(x0 + x, -1, z0 + z, "stone_bricks" if style != "arid" else "cut_sandstone")
            b.put(x0 + x, 0, z0 + z, pick(("polished_andesite", "stone_bricks", "andesite") if style != "arid" else ("smooth_sandstone", "cut_sandstone"), x, 0, z)
                  if 0 < x < W - 1 and 0 < z < L - 1 else ("stone_brick_slab" if style != "arid" else "cut_sandstone_slab"),
                  **({} if 0 < x < W - 1 and 0 < z < L - 1 else {"type": "bottom", "waterlogged": "false"}))
    # posts on a stone foot, braces under the plate
    for x in (1, W // 2, W - 2):
        for z in range(1, L - 1, 4):
            if x == W // 2 and z not in (1, L - 2 - (L - 3) % 4):
                continue
            b.put(x0 + x, 1, z0 + z, P["base"][0])
            for y in range(2, 6):
                b.put(x0 + x, y, z0 + z, post, **({"axis": "y"} if "log" in post else {}))
    for z in range(1, L - 1):
        for x in (1, W - 2):
            b.put(x0 + x, 6, z0 + z, post, **({"axis": "z"} if "log" in post else {}))
    for x in range(1, W - 1):
        for z in (1, L - 2):
            b.put(x0 + x, 6, z0 + z, post, **({"axis": "x"} if "log" in post else {}))
    for z in range(1, L - 1, 4):
        for x, f in ((2, "west"), (W - 3, "east")):
            b.put(x0 + x, 5, z0 + z, f"{P['door']}_stairs", facing=f, half="top", shape="straight", waterlogged="false")
    # the great roof, ridge along the hall
    if P["flat"]:
        for x in range(0, W):
            for z in range(0, L):
                b.put(x0 + x, 7, z0 + z, roof if 1 <= x <= W - 2 and 1 <= z <= L - 2 else rslab,
                      **({} if 1 <= x <= W - 2 and 1 <= z <= L - 2 else {"type": "bottom", "waterlogged": "false"}))
        for x in range(0, W, 2):
            for z in (0, L - 1):
                b.put(x0 + x, 8, z0 + z, P["frame"])
    else:
        t = B()
        _, low = zroof(t, -1, W, -1, L, 7, (1, 1, 2, 2, 2, 2, 2), lambda x, y, z: roof, lambda x, y, z: rstair, rslab)
        for (x, y, z), v in t.b.items():
            b.b[(x0 + x, y, z0 + z)] = v
        for x in (1, W - 2):                     # knee walls on the wall plates, up to the roof
            for z in range(1, L - 1):
                for y in range(7, low.get(x, 7)):
                    b.put(x0 + x, y, z0 + z, P["fill"])
        for z in (1, L - 2):                      # the gables over the ends: boarded, a round window
            for x in range(2, W - 2):
                for y in range(7, 7 + min(x - 1, W - 2 - x) * 2):
                    if (x0 + x, y, z0 + z) not in b.b:
                        b.put(x0 + x, y, z0 + z, P["fill"])
            b.put(x0 + W // 2, 9, z0 + z, "glass_pane", **PANE_X)
    # stalls in two rows: counters with goods, awnings in the kingdom colour on one
    goods = ("barrel", "hay_block", "pumpkin", "melon", "barrel", "composter")
    for i, z in enumerate(range(3, L - 3, 3)):
        for x, f in ((3, "east"), (W - 4, "west")):
            b.put(x0 + x, 1, z0 + z, f"{P['door']}_slab", type="top", waterlogged="false")
            b.put(x0 + x, 1, z0 + z + 1, f"{P['door']}_slab", type="top", waterlogged="false")
            g = goods[(i + x) % len(goods)]
            b.put(x0 + x - (1 if f == "east" else -1), 1, z0 + z, g, **({"axis": "y"} if g == "hay_block" else {"facing": "up", "open": "false"} if g == "barrel" else {"level": "0"} if g == "composter" else {}))
            b.put(x0 + x, 2, z0 + z + 1, "candle", candles="1", lit="false", waterlogged="false") if i % 2 else None
    for z in range(2, L - 2, 4):
        b.put(x0 + W // 2, 5, z0 + z, "lantern", hanging="true", waterlogged="false")
        for y in (6,):
            b.put(x0 + W // 2, y, z0 + z, post, **({"axis": "x"} if "log" in post else {}))
        for x in range(1, W - 1):
            b.put(x0 + x, 6, z0 + z, post, **({"axis": "x"} if "log" in post else {}))
    return b.b


def belfry(style, level):
    P = TOWNHALL[style]
    roof, rstair, rslab = P["roof"]
    b = B()
    x0, z0 = BELFRY_AT
    T, H = 7, 24
    ox, oz = x0 + 1, z0 + 1
    base = lambda x, y, z: pick(P["base"], x, y, z)
    for x in range(x0, x0 + 9):
        for z in range(z0, z0 + 9):
            b.put(x, -1, z, "stone_bricks" if style != "arid" else "cut_sandstone")
    for x in range(ox, ox + T):
        for z in range(oz, oz + T):
            edge = x in (ox, ox + T - 1) or z in (oz, oz + T - 1)
            corner = x in (ox, ox + T - 1) and z in (oz, oz + T - 1)
            if not edge:
                b.put(x, 0, z, P["floor"])
                continue
            for y in range(0, H + 1):
                opening = not corner and H - 5 <= y <= H - 2
                slit = not corner and y in (7, 8, 13, 14) and (x - ox == 3 or z - oz == 3) and (x, z) != (ox + 3, oz)
                if opening:
                    b.put(x, y, z, "iron_bars" if style not in ("frozen", "wild") else f"{P['door']}_fence",
                          north="false", south="false", east="false", west="false", waterlogged="false")
                elif slit:
                    b.put(x, y, z, "glass_pane", **(PANE_X if z in (oz, oz + T - 1) else PANE_Z))
                else:
                    b.put(x, y, z, P["frame"] if corner and "log" in P["frame"] else base(x, y, z) if not corner else P["base"][0],
                          **({"axis": "y"} if corner and "log" in P["frame"] else {}))
    # a ladder up the inside of the north wall to the bell floor
    cx, cz = ox + 3, oz + 3
    for x in range(ox + 1, ox + T - 1):
        for z in range(oz + 1, oz + T - 1):
            b.put(x, H - 6, z, P["floor"])
    for y in range(1, H - 5):
        b.put(cx, y, oz + 1, "ladder", facing="south", waterlogged="false")
    b.b[(cx, H - 6, oz + 1)] = ("minecraft:ladder", {"facing": "south", "waterlogged": "false"})
    for x in range(ox + 1, ox + T - 1):
        for z in range(oz + 1, oz + T - 1):
            b.put(x, H, z, base(x, H, z))
    b.put(cx, H - 1, cz, "bell", attachment="ceiling", facing="south", powered="false")
    # the door (south), a clock over it, the spire
    for yy in (1, 2):
        b.b.pop((cx, yy, oz + T - 1), None)
    b.put(cx, 1, oz + T - 1, f"{P['door']}_door", facing="south", half="lower", hinge="left", open="false", powered="false")
    b.put(cx, 2, oz + T - 1, f"{P['door']}_door", facing="south", half="upper", hinge="left", open="false", powered="false")
    b.put(cx, 0, oz + T, "stone_brick_slab" if style != "arid" else "cut_sandstone_slab", type="bottom", waterlogged="false")
    for k_ in (-1, 0, 1):
        for yy in (H - 9, H - 8, H - 7):
            b.put(cx + k_, yy, oz + T - 1, "calcite" if (k_, yy) != (0, H - 8) else "smooth_quartz")
    b.put(cx, H - 8, oz + T, "polished_blackstone_button", face="wall", facing="south", powered="false")
    b.put(cx, H - 7, oz + T, "polished_blackstone_button", face="wall", facing="south", powered="false")
    if P["flat"]:
        for x in range(ox - 1, ox + T + 1):
            for z in range(oz - 1, oz + T + 1):
                if x in (ox - 1, ox + T) or z in (oz - 1, oz + T):
                    b.put(x, H, z, "cut_sandstone_slab", type="top", waterlogged="false")
                    if (x + z) % 2 == 0:
                        b.put(x, H + 1, z, P["frame"])
        b.put(cx, H + 1, cz, "lantern", hanging="false", waterlogged="false")
    else:
        pyramid_roof(b, ox - 1, oz - 1, T + 2, H + 1, roof, rstair, 2 if style in ("temperate", "highland") else 1,
                     style in ("wild", "frozen"), ("lightning_rod", dict(facing="up", powered="false", waterlogged="false")), solid=True)
    return b.b


# ---- the monastery (Castle) at the town's north-east edge ----
# Four ranges round a cloister garden: the gate and the scriptorium (north, to the street), the chapel with its bell
# tower (east), refectory and dormitory (south), stores and kitchen (west); an arcaded walk round the garth, a well
# and herb beds in the middle. Every region in its own materials (TOWNHALL palettes).
MONASTERY_AT = (98, -53)      # x0, z0 of the 25 x 25 plot


def monastery(style, level):
    P = TOWNHALL[style]
    roof, rstair, rslab = P["roof"]
    b = B()
    x0, z0 = MONASTERY_AT
    N, D, H = 25, 7, 5           # the plot, the ranges' depth, their wall height
    base = lambda x, y, z: pick(P["base"], x, y, z)
    wall = base
    stone = "stone_bricks" if style != "arid" else "cut_sandstone"
    for x in range(N):
        for z in range(N):
            b.put(x0 + x, -1, z0 + z, stone)
    inner = (D, N - D - 1)       # the cloister walk and garth lie between these
    def in_range(x, z):
        return x < D or x >= N - D or z < D or z >= N - D
    # the ranges: outer and inner walls, floors, a roof over each
    for x in range(N):
        for z in range(N):
            if not in_range(x, z):
                continue
            outer = x in (0, N - 1) or z in (0, N - 1)
            innerw = (x in (D - 1, N - D) and D - 1 <= z <= N - D) or (z in (D - 1, N - D) and D - 1 <= x <= N - D)
            b.put(x0 + x, 0, z0 + z, P["floor"])
            if outer or innerw:
                for y in range(1, H + 1):
                    win = y in (2, 3) and ((x % 4 == 2 and z in (0, N - 1)) or (z % 4 == 2 and x in (0, N - 1)))
                    b.put(x0 + x, y, z0 + z, "glass_pane" if win else (P["frame"] if y == H and "log" in P["frame"] else wall(x, y, z)),
                          **((PANE_X if z in (0, N - 1) else PANE_Z) if win else ({"axis": "x" if z in (0, N - 1, D - 1, N - D) else "z"} if y == H and "log" in P["frame"] else {})))
    # roofs: four ranges, each a gable along its length
    if P["flat"]:
        for x in range(N):
            for z in range(N):
                if in_range(x, z):
                    b.put(x0 + x, H + 1, z0 + z, roof)
                    if (x in (0, N - 1) or z in (0, N - 1)) and (x + z) % 2 == 0:
                        b.put(x0 + x, H + 2, z0 + z, P["frame"])
    else:
        # one hipped roof round the whole square: each cell rises with its distance from the nearer eave
        for x in range(-1, N + 1):
            for z in range(-1, N + 1):
                do = min(x, z, N - 1 - x, N - 1 - z) + 1              # from the outer eave (overhang 1)
                if do < 0 or do > D:
                    continue
                h = min(do, D - do)                                    # 0 at the eaves, highest mid-range
                if h < 0:
                    continue
                y = H + 1 + h // 1
                for yy in range(H + 1, y):
                    b.put(x0 + x, yy, z0 + z, roof)
                # the stair faces the ridge: the way the height grows
                ups = []
                for dx, dz, f in ((1, 0, "east"), (-1, 0, "west"), (0, 1, "south"), (0, -1, "north")):
                    o = min(x + dx, z + dz, N - 1 - x - dx, N - 1 - z - dz) + 1
                    if 0 <= o <= D and min(o, D - o) > h:
                        ups.append(f)
                if ups:
                    b.put(x0 + x, y, z0 + z, rstair, facing=ups[0], **ST)
                else:
                    b.put(x0 + x, y, z0 + z, rslab, type="bottom", waterlogged="false")
    # the cloister walk: an arcade of columns facing the garth, a lean-to roof
    g0, g1 = D, N - D - 1
    for x in range(g0, g1 + 1):
        for z in range(g0, g1 + 1):
            b.put(x0 + x, 0, z0 + z, P["floor"] if (x in (g0, g1) or z in (g0, g1) or x in (g0 + 1, g1 - 1) or z in (g0 + 1, g1 - 1)) else "grass_block",
                  **({} if (x in (g0, g1) or z in (g0, g1) or x in (g0 + 1, g1 - 1) or z in (g0 + 1, g1 - 1)) else {"snowy": "false"}))
            edge = x in (g0 + 2, g1 - 2) or z in (g0 + 2, g1 - 2)
            if edge and g0 + 2 <= x <= g1 - 2 and g0 + 2 <= z <= g1 - 2:
                col = (x - g0) % 3 == 2 if z in (g0 + 2, g1 - 2) else (z - g0) % 3 == 2
                corner = x in (g0 + 2, g1 - 2) and z in (g0 + 2, g1 - 2)
                if col or corner:
                    for y in (1, 2, 3):
                        b.put(x0 + x, y, z0 + z, P["frame"] if "log" in P["frame"] else "stone_brick_wall" if stone == "stone_bricks" else "sandstone_wall",
                              **({"axis": "y"} if "log" in P["frame"] else wall_props("x_wall", True, True)))
                b.put(x0 + x, 4, z0 + z, rslab, type="bottom", waterlogged="false")
            if not edge and (x in (g0, g1, g0 + 1, g1 - 1) or z in (g0, g1, g0 + 1, g1 - 1)) and g0 <= x <= g1 and g0 <= z <= g1:
                b.put(x0 + x, 4, z0 + z, rslab, type="bottom", waterlogged="false")
    # the garth: herb beds, a well in the middle
    c = N // 2
    for x in range(g0 + 3, g1 - 2):
        for z in range(g0 + 3, g1 - 2):
            if abs(x - c) <= 1 and abs(z - c) <= 1:
                continue
            if (x + z) % 2 == 0 and abs(x - c) > 2 or abs(z - c) > 2 and (x + z) % 3 == 0:
                f = pick(("fern", "lily_of_the_valley", "azure_bluet", "sweet_berry_bush" if style == "frozen" else "oxeye_daisy"), x, 0, z)
                b.put(x0 + x, 1, z0 + z, f, **({"age": "3"} if f == "sweet_berry_bush" else {}))
    for x in range(c - 1, c + 2):
        for z in range(c - 1, c + 2):
            if (x, z) == (c, c):
                b.put(x0 + x, 0, z0 + z, "water", level="0")
                b.put(x0 + x, -1, z0 + z, stone)
            else:
                b.put(x0 + x, 1, z0 + z, "stone_brick_wall" if stone == "stone_bricks" else "sandstone_wall", **wall_props("x_wall", False, False))
                b.put(x0 + x, 0, z0 + z, stone)
    # doors: the gate in the north range (to the street), doors from each range into the walk
    gate = c
    for y in (1, 2, 3):
        b.b.pop((x0 + gate, y, z0), None)
        b.b.pop((x0 + gate, y, z0 + D - 1), None)
    b.put(x0 + gate, 1, z0, f"{P['door']}_door", facing="north", half="lower", hinge="left", open="false", powered="false")
    b.put(x0 + gate, 2, z0, f"{P['door']}_door", facing="north", half="upper", hinge="left", open="false", powered="false")
    b.put(x0 + gate, 3, z0, wall(gate, 3, 0))
    b.put(x0 + gate, 0, z0 - 1, "stone_brick_slab" if stone == "stone_bricks" else "cut_sandstone_slab", type="bottom", waterlogged="false")
    for (x, z) in ((D - 1, c), (N - D, c), (c, N - D)):
        for y in (1, 2):
            b.b.pop((x0 + x, y, z0 + z), None)
    # the scriptorium (north range): desks with lecterns, bookshelves, candles
    for x in range(2, N - 2, 3):
        if abs(x - gate) <= 1:
            continue
        b.put(x0 + x, 1, z0 + 2, "lectern", facing="south", has_book="false", powered="false")
        b.put(x0 + x, 1, z0 + 1, "bookshelf")
        b.put(x0 + x, 2, z0 + 1, "bookshelf")
        b.put(x0 + x, 2, z0 + 4, "candle", candles="2", lit="true", waterlogged="false")
        b.put(x0 + x, 1, z0 + 4, f"{P['door']}_slab", type="top", waterlogged="false")
    # the chapel (east range): altar at the east wall, benches, a bell tower over its north end
    for z in range(D + 1, N - D - 1, 2):
        for x in (N - D + 1, N - D + 2, N - 3):
            b.put(x0 + x, 1, z0 + z, f"{P['door']}_stairs", facing="west", **ST)
    b.put(x0 + N - 2, 1, z0 + c, "chiseled_stone_bricks" if style != "arid" else "chiseled_sandstone")
    b.put(x0 + N - 2, 2, z0 + c, "candle", candles="3", lit="true", waterlogged="false")
    tx, tz, T = N - 6, 0, 5
    for x in range(tx, tx + T):
        for z in range(tz, tz + T):
            if x in (tx, tx + T - 1) or z in (tz, tz + T - 1):
                corner = x in (tx, tx + T - 1) and z in (tz, tz + T - 1)
                for y in range(H + 1, H + 10):
                    if not corner and H + 6 <= y <= H + 8:
                        b.put(x0 + x, y, z0 + z, "iron_bars" if style not in ("frozen", "wild") else f"{P['door']}_fence",
                              north="false", south="false", east="false", west="false", waterlogged="false")
                    else:
                        b.put(x0 + x, y, z0 + z, wall(x, y, z))
            else:                                  # solid up to just under the bell (no room nobody can reach)
                b.put(x0 + x, H + 9, z0 + z, wall(x, H + 9, z))
                for y in range(H + 1, H + 8):
                    b.put(x0 + x, y, z0 + z, wall(x, y, z))
    b.put(x0 + tx + 2, H + 8, z0 + tz + 2, "bell", attachment="ceiling", facing="south", powered="false")
    if P["flat"]:
        b.put(x0 + tx + 2, H + 10, z0 + tz + 2, "lantern", hanging="false", waterlogged="false")
    else:
        pyramid_roof(b, x0 + tx - 1, z0 + tz - 1, T + 2, H + 10, roof, rstair, 2 if style in ("temperate", "highland") else 1,
                     style in ("wild", "frozen"), ("lightning_rod", dict(facing="up", powered="false", waterlogged="false")), solid=True)
    # refectory (south): a long table; stores (west): barrels and a hearth
    for x in range(D + 1, N - D - 1):
        b.put(x0 + x, 1, z0 + N - 4, f"{P['door']}_slab", type="top", waterlogged="false")
        if x % 2:
            b.put(x0 + x, 1, z0 + N - 3, f"{P['door']}_stairs", facing="south", **ST)
    for z in range(D + 1, N - D - 1, 2):
        b.put(x0 + 1, 1, z0 + z, "barrel", facing="up", open="false")
    for z in range(2, D - 1):
        b.put(x0 + 1, 1, z0 + N - 1 - z, "barrel", facing="up", open="false")
    for z in range(2, N - 2, 5):
        b.put(x0 + c, H, z0 + z, "lantern", hanging="true", waterlogged="false") if False else None
    return b.b


def postern_deck(n):
    """{(x, z)} of postern n's bridge, from the wall outward over the ditch to the far bank."""
    cx, cz = postern_cells()[n]
    out, across = POSTERN_DIRS[n]
    return {(cx + out[0] * i + across[0] * k, cz + out[1] * i + across[1] * k): (i, k) for i in range(1, 12) for k in (-1, 0, 1)}


def postern(style, level):
    """The side gates up to this level: a door through the wall and a small fixed drawbridge outside, over the
    ditch, with rails, and posts with lanterns by the wall. It follows the land at the door: the whole bridge is
    level with the door's sill, so the way out is always walkable (over a dug ditch it spans it; where a steep side
    got no ditch it runs out level)."""
    wood = STYLES[style]["wood"]
    b = B()
    FOLLOW.add(id(b.b))
    ANCHORS_OF[id(b.b)] = b.anchors
    SEGDEF_OF[id(b.b)] = [(f"postern_{n}", [("postern", n)]) for n, _ in POSTERNS]
    SEGS_OF[id(b.b)] = segs = {}
    for n, side in POSTERNS[:level]:
        cx, cz = postern_cells()[n]
        out, across = POSTERN_DIRS[n]
        b.anchor = (cx, cz)
        before = set(b.b)
        inward = {"w": "east", "e": "west", "n": "south"}[side]
        b.put(cx, 0, cz, f"{wood}_door", facing=inward, half="lower", hinge="left", open="false", powered="false")
        b.put(cx, 1, cz, f"{wood}_door", facing=inward, half="upper", hinge="left", open="false", powered="false")
        for (x, z), (i, k) in postern_deck(n).items():
            if k == 0 or i % 2:
                b.put(x, -1, z, f"{wood}_planks")
            else:
                b.put(x, -1, z, f"{wood}_slab", type="top", waterlogged="false")
            if k and 2 <= i <= 10:
                b.put(x, 0, z, f"{wood}_fence")
            if i == 3:                            # a pier on the ditch's inner edge: no hollow left under the bridge
                for y in (-3, -2):
                    b.put(x, y, z, WALLMAT[style]["main"])
        for k in (-1, 1):                         # posts either side of the bridge's foot, lanterns on top
            px, pz = cx + out[0] + across[0] * k * 2, cz + out[1] + across[1] * k * 2
            for y in range(-1, 3):
                b.put(px, y, pz, MAT[style]["log"], axis="y")
            b.put(px, 3, pz, "lantern", hanging="false", waterlogged="false")
        segs.update({q: [n - 1] for q in set(b.b) - before})
    b.anchor = None
    return b.b


# Tram (19.11): rails laid in the street, from the gate up the main street to the square and the castle, with a
# branch along the south cross street to the storehouse. The mod lays them on the street plan's heights and keeps only
# the part it can reach from the gate (a step of more than one block or a half step ends the line); stops past the end
# are left out. Kept in step with Tram.java (MAIN_X, MAIN_Z, BRANCH_Z, BRANCH_X, STOPS).
# The tram runs around the town just inside the wall (user, 2026-11-25: the line straight up the main street through
# the city looked bad): a closed loop TRAM_INSET in from the wall, with stops by the gate and in the middle of the
# west, north and east sides. The loop lies on the plateau's flat band along the wall (hills never climb there).
TRAM_INSET = {"square": 5, "round": 7}
TRAM_STOP_NAMES = ("gate", "west", "north", "east")


def tram_loop():
    """(ordered closed loop of cells, [(stop name, index in the loop, along (dx, dz), inward (dx, dz))])."""
    import math
    x0, x1, z0, z1 = WALL
    k = TRAM_INSET[SHAPE[0]]
    if not round_shape():
        a0, a1, b0, b1 = x0 + k, x1 - k, z0 + k, z1 - k
        path = [(x, b0) for x in range(a0, a1 + 1)] + [(a1, z) for z in range(b0 + 1, b1 + 1)]
        path += [(x, b1) for x in range(a1 - 1, a0 - 1, -1)] + [(a0, z) for z in range(b1 - 1, b0, -1)]
    else:
        cx, cz, a, bb = ROUND
        a, bb = a - k, bb - k
        path = []
        for i in range(12000):
            t = 2 * math.pi * i / 12000
            c = (round(cx + a * math.cos(t)), round(cz + bb * math.sin(t)))
            if path and c == path[-1]:
                continue
            if path and c[0] != path[-1][0] and c[1] != path[-1][1]:
                path.append((c[0], path[-1][1]))     # rails join only side by side: a step, never a corner touch
            if not path or c != path[0]:
                path.append(c)
        if path[-1][0] != path[0][0] and path[-1][1] != path[0][1]:
            path.append((path[0][0], path[-1][1]))
        seen, out = set(), []
        for c in path:
            if c in seen:
                while out and out[-1] != c:
                    seen.discard(out.pop())
                continue
            out.append(c)
            seen.add(c)
        path = out
    n = len(path)
    targets = {"gate": (HEART[0] + 16, z1), "west": (x0, 38), "north": (HEART[0] + 30, z0), "east": (x1, 38)}
    towers = tower_spots(4)
    stops = []
    for name in TRAM_STOP_NAMES:
        tx, tz = targets[name]
        best = None
        for i, (x, z) in enumerate(path):
            # a stop needs a straight stretch of 9 rails (its platform and powered rails)
            half = 3 if round_shape() else 4
            run = [path[(i + d) % n] for d in range(-half, half + 1)]
            if not (all(c[0] == x for c in run) or all(c[1] == z for c in run)):
                continue
            along_x = run[0][1] == z
            near = 6 if round_shape() else 8           # the station's roof reaches five along the line
            if any((abs(x - tx_) <= near and abs(z - tz_) <= 14) if along_x else (abs(z - tz_) <= near and abs(x - tx_) <= 14) for tx_, tz_ in towers):
                continue                               # clear of the wall's towers
            dd = (x - tx) ** 2 + (z - tz) ** 2
            if best is None or dd < best[0]:
                best = (dd, i)
        i = best[1]
        x, z = path[i]
        nx, nz = path[(i + 1) % n]
        u = (nx - x, nz - z)
        v = (-u[1], u[0])
        if (HEART[0] - x) * v[0] + (0 - z) * v[1] < 0:
            v = (-v[0], -v[1])                         # the platform lies on the town's side
        stops.append((name, i, u, v))
    return path, stops


def tram(style, level):
    """Tram 1: rails in the street, simple stops (a lectern to pick the destination, a bench, a lantern post).
    2: powered rails at the stops and a roof on posts over each. 3: covered station halls with benches and lanterns."""
    wood = STYLES[style]["wood"]
    log = MAT[style]["log"]
    roof, roof_st, roof_slab = TOWNHALL[style]["roof"]
    frame = TOWNHALL[style]["frame"]
    b = B()
    FOLLOW.add(id(b.b))
    ANCHORS_OF[id(b.b)] = b.anchors
    names = {(1, 0): "east", (-1, 0): "west", (0, 1): "south", (0, -1): "north"}
    path, stops = tram_loop()
    n = len(path)
    stop_cols = set()
    for name, i, u, v in stops:
        for d in (-1, 0, 1):
            stop_cols.add(path[(i + d) % n])
    for i, (x, z) in enumerate(path):
        px, pz = path[i - 1]
        nx, nz = path[(i + 1) % n]
        straight = px == nx or pz == nz
        shape = "north_south" if px == x == nx or (straight and px == nx) else "east_west"
        b.anchor = (x, z)
        if level >= 2 and (x, z) in stop_cols and straight:
            b.put(x, 0, z, "powered_rail", shape=shape, powered="false", waterlogged="false")
        else:
            b.put(x, 0, z, "rail", shape=shape, waterlogged="false")   # the mod turns curves and slopes (Tram.java)
    for name, i, u, v in stops:
        cx, cz = path[i]
        b.anchor = (cx, cz)

        def at(i, j, y, block, **props):        # i along the line, j toward the platform
            b.put(cx + u[0] * i + v[0] * j, y, cz + u[1] * i + v[1] * j, block, **props)

        at(0, 2, 0, "lectern", facing=names[(-v[0], -v[1])], has_book="false", powered="false")
        for i in (-2, 2):
            at(i, 2, 0, f"{wood}_stairs", facing=names[v], half="bottom", shape="straight", waterlogged="false")
        if level == 1:
            at(3, 2, 0, f"{wood}_fence")
            at(3, 2, 1, f"{wood}_fence")
            at(3, 2, 2, "lantern", hanging="false", waterlogged="false")
        elif level == 2:
            for i in (-3, 3):
                for j in (-1, 2):
                    for y in range(0, 4):
                        at(i, j, y, frame, axis="y")
            for i in range(-4, 5):
                for j in range(-2, 4):
                    at(i, j, 4, roof_slab, type="bottom", waterlogged="false")
            at(0, 2, 3, "lantern", hanging="true", waterlogged="false")
        else:
            for i in (-4, 0, 4):
                for j in (-2, 3):
                    for y in range(0, 5):
                        at(i, j, y, frame, axis="y")
            for i in (-3, -1, 1, 3):             # a half wall at the back of the platform, open toward the street
                at(i, 3, 0, f"{wood}_planks")
                at(i, 3, 1, f"{wood}_fence")
            for i in range(-5, 6):
                for j in range(-3, 5):
                    edge = j in (-3, 4)
                    if edge:
                        at(i, j, 4, roof_st, facing=names[(-v[0] * (1 if j > 0 else -1), -v[1] * (1 if j > 0 else -1))], half="bottom", shape="straight", waterlogged="false")
                    elif j in (-2, 3):
                        at(i, j, 5, roof_slab, type="bottom", waterlogged="false")
                    else:
                        at(i, j, 5, roof, **({} if "planks" in roof or roof in ("terracotta", "deepslate_tiles") else {}))
                        if j in (0, 1) and abs(i) <= 4:
                            at(i, j, 6, roof_slab, type="bottom", waterlogged="false")
            for i in (-2, 2):
                at(i, 0, 4, "iron_chain", axis="y", waterlogged="false")
                at(i, 0, 3, "lantern", hanging="true", waterlogged="false")
            at(4, 2, 0, f"{wood}_stairs", facing=names[v], half="bottom", shape="straight", waterlogged="false")
            at(-4, 2, 0, "barrel", facing="up", open="false")
    b.anchor = None
    return b.b


# Tournaments (19.11, visual only): the tournament field north of the castle, beyond the moat (the north side gate
# leads out to it). The grading plan levels it with the plateau (layout.json "outside"); Tournament.java brings the
# jousting knights, the archers and the crowd. Kept in step with Tournament.java (FIELD, TILT_Z, LANES, RANGE).
TOURNEY = (-22, -170, 32, -145)


def tourney(style, level):
    """The lists: a tilt barrier down the middle with a lane on each side, a stand for the spectators along the south,
    the judges' box in the middle of it, two tents at the west end, an archery range with three targets at the east
    end, banners on poles at the corners."""
    wood = STYLES[style]["wood"]
    log = MAT[style]["log"]
    b = B()
    x0, z0, x1, z1 = TOURNEY
    tz = -157
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            b.put(x, -1, z, "grass_block", snowy="false")
    for x in range(-12, 21):                                     # the lanes and the tilt
        for z in (tz - 2, tz - 1, tz + 1, tz + 2):
            b.put(x, -1, z, "coarse_dirt")
        b.put(x, -1, tz, "coarse_dirt")
        b.put(x, 0, tz, f"{wood}_fence")
        b.put(x, 1, tz, f"{wood}_fence") if x % 4 == 0 else None
    for x in range(-12, 21):                                     # the lists' outer fence, gaps at the ends
        for z in (tz - 4, tz + 4):
            if x not in (-12, 20):
                b.put(x, 0, z, f"{wood}_fence")
    # the stand: three steps of seats facing north, the judges' box raised in the middle under a canopy
    for i, z in enumerate((tz + 7, tz + 8, tz + 9)):
        for x in range(-10, 19):
            for y in range(0, i):
                b.put(x, y, z, f"{wood}_planks")
            b.put(x, i, z, f"{wood}_stairs", facing="south", half="bottom", shape="straight", waterlogged="false")
    for x in range(2, 7):                                         # the judges' canopy over the middle of the stand
        for z in range(tz + 7, tz + 10):
            b.put(x, 5, z, "{color}_wool" if x % 2 else "white_wool")
    for x in (2, 6):
        for y in range(3, 5):
            b.put(x, y, tz + 9, log, axis="y")
    # tents at the west end: a pole and a wool roof falling to all sides, the door toward the lists
    for cx, cz, col in ((-18, tz - 6, "{color}"), (-18, tz + 6, "white")):
        for y in range(0, 5):
            b.put(cx, y, cz, log, axis="y")
        for k in range(3):
            for x in range(cx - 2 + k, cx + 3 - k):
                for z in range(cz - 2 + k, cz + 3 - k):
                    if x in (cx - 2 + k, cx + 2 - k) or z in (cz - 2 + k, cz + 2 - k):
                        b.put(x, 2 + k, z, f"{col}_wool")
        for x in range(cx - 2, cx + 3):
            for z in range(cz - 2, cz + 3):
                if (x in (cx - 2, cx + 2) or z in (cz - 2, cz + 2)) and not (x == cx + 2 and z == cz):
                    stripe = f"{col}_wool" if (x + z) % 2 else ("white_wool" if col != "white" else "{color}_wool")
                    b.put(x, 0, z, stripe)
                    b.put(x, 1, z, stripe)
        b.put(cx, 5, cz, "{color}_banner", rotation="12")
    # the archery range: a shooting line at the south, three targets on straw at the north
    for x in (24, 27, 30):
        b.put(x, 0, tz - 9, "hay_block", axis="y")
        b.put(x, 1, tz - 9, "target", power="0")
        b.put(x, -1, tz + 5, "dirt_path")
    for x in range(23, 32):
        b.put(x, 0, tz + 6, f"{wood}_fence")
    # banners on poles at the corners of the lists
    for x, z in ((-12, tz - 4), (20, tz - 4), (-12, tz + 4), (20, tz + 4)):
        for y in range(0, 4):
            b.put(x, y, z, log, axis="y")
        b.put(x, 4, z, "{color}_banner", rotation="0")
    return b.b


# Outposts (19.1, 19.11): the quarry, the lumber camp and the mine camp outside the walls, beyond the moat's band
# (west, east, south-east). They look like real workings (stone heaps, a crane, log stacks, a shaft head with ore
# carts) but take nothing from the land: their output is worked out like any producer's. Each heap or rig stands on
# the ground at its own middle (follows the land). Kept in step with the workers' spots in Workers.java.
# one camp on each side the gate doesn't face, straight out from its postern (user, 2026-12-13: the lumber and mine
# camps stood side by side in the east): quarry west, lumber camp east, mine camp north. Settlements.OUTPOST_SPOTS,
# ROAD_OUT and the Workers' spots follow these.
OUTPOSTS = {"quarry": (-250, 25), "lumbercamp": (264, 25), "minecamp": (-47, -222)}


def outpost(style, name, level):
    wood = STYLES[style]["wood"]
    log = MAT[style]["log"]
    b = B()
    FOLLOW.add(id(b.b))
    ANCHORS_OF[id(b.b)] = b.anchors
    ox, oz = OUTPOSTS[name]

    def heap(cx, cz, blocks, r=2):
        """A heap: a cluster standing on the ground at its middle, higher in the middle."""
        b.anchor = (cx, cz)
        for x in range(cx - r, cx + r + 1):
            for z in range(cz - r, cz + r + 1):
                h = r + 1 - max(abs(x - cx), abs(z - cz))
                for y in range(0, h):
                    b.put(x, y, z, blocks[(x * 7 + z * 13 + y) % len(blocks)])
                b.put(x, -1, z, "coarse_dirt")

    def tent(cx, cz, col):
        b.anchor = (cx, cz)
        for x in range(cx - 1, cx + 2):
            for z in range(cz - 1, cz + 2):
                b.put(x, -1, z, "coarse_dirt")
        for z in (cz - 1, cz, cz + 1):
            b.put(cx - 1, 0, z, f"{col}_wool"); b.put(cx + 1, 0, z, f"{col}_wool")
            b.put(cx, 1, z, f"{col}_wool")
        b.put(cx, 0, cz + 1, f"{col}_wool")

    def camp(cx, cz):
        b.anchor = (cx, cz)
        b.put(cx, 0, cz, "campfire", facing="north", lit="true", signal_fire="false", waterlogged="false")
        for dx, dz, f in ((2, 0, "west"), (-2, 0, "east")):
            b.put(cx + dx, 0, cz + dz, f"{wood}_stairs", facing=f, half="bottom", shape="straight", waterlogged="false")

    if name == "quarry":
        heap(ox - 5, oz - 4, ("cobblestone", "stone", "andesite", "cobblestone"))
        heap(ox + 4, oz - 5, ("stone", "diorite", "granite", "stone"), r=1)
        heap(ox - 4, oz + 5, ("stone_bricks", "stone", "cobblestone"), r=1)
        # the crane: a log mast with a jib, a chain and a hanging block of stone
        b.anchor = (ox + 3, oz + 3)
        for y in range(0, 7):
            b.put(ox + 3, y, oz + 3, log, axis="y")
        for x in range(ox + 1, ox + 4):
            b.put(x, 7, oz + 3, log, axis="x")
        b.put(ox + 1, 6, oz + 3, "iron_chain", axis="y", waterlogged="false")
        b.put(ox + 1, 5, oz + 3, "iron_chain", axis="y", waterlogged="false")
        b.put(ox + 1, 4, oz + 3, "stone")
        b.put(ox + 4, 0, oz + 3, "stonecutter", facing="west")
        b.put(ox + 4, 0, oz + 2, "barrel", facing="up", open="false")
        tent(ox + 6, oz - 1, "white")
        camp(ox, oz)
        if level >= 2:
            heap(ox - 6, oz + 1, ("tuff", "calcite", "stone"), r=1)
    elif name == "lumbercamp":
        for i, (cx, cz) in enumerate(((ox - 4, oz - 3), (ox - 4, oz + 2), (ox + 4, oz - 4))):
            b.anchor = (cx, cz)
            for x in range(cx - 2, cx + 3):
                for y in range(0, 2 if i else 3):
                    b.put(x, y, cz, log, axis="x")
                    b.put(x, -1, cz, "coarse_dirt")
        # the sawhorse and the chopping block
        b.anchor = (ox + 3, oz + 2)
        b.put(ox + 2, 0, oz + 2, f"{wood}_fence"); b.put(ox + 4, 0, oz + 2, f"{wood}_fence")
        for x in range(ox + 2, ox + 5):
            b.put(x, 1, oz + 2, f"stripped_{wood}_log" if wood not in ("bamboo",) else "bamboo_block", axis="x")
        b.put(ox + 5, 0, oz + 4, log, axis="y")
        for dx, dz in ((-7, -6), (7, 5), (-6, 6)):                 # stumps of felled trees
            b.anchor = (ox + dx, oz + dz)
            b.put(ox + dx, 0, oz + dz, log, axis="y")
        tent(ox, oz + 6, "brown")
        camp(ox + 1, oz - 1)
        if level >= 2:
            b.anchor = (ox + 6, oz)
            for z in range(oz - 1, oz + 2):
                b.put(ox + 6, 0, z, f"{wood}_planks"); b.put(ox + 6, 1, z, f"{wood}_planks")
    else:
        # the shaft head: a log headframe over a closed shaft, the winch beam with a chain, ore carts by it
        b.anchor = (ox, oz)
        for x in range(ox - 1, ox + 2):
            for z in range(oz - 1, oz + 2):
                b.put(x, -1, z, f"{wood}_planks")
                if (x, z) == (ox, oz):
                    b.put(x, 0, z, f"{wood}_trapdoor", facing="north", half="bottom", open="false", powered="false", waterlogged="false")
        for x, z in ((ox - 1, oz - 1), (ox + 1, oz - 1), (ox - 1, oz + 1), (ox + 1, oz + 1)):
            for y in range(0, 5):
                b.put(x, y, z, log, axis="y")
        for x in range(ox - 1, ox + 2):
            b.put(x, 5, oz, log, axis="x")
        b.put(ox, 4, oz, "iron_chain", axis="y", waterlogged="false")
        b.put(ox, 3, oz, "lantern", hanging="true", waterlogged="false")
        b.anchor = (ox + 4, oz)
        for z in range(oz - 2, oz + 3):
            b.put(ox + 4, 0, z, "rail", shape="north_south", waterlogged="false")
            b.put(ox + 4, -1, z, "gravel")
        b.put(ox + 5, 0, oz - 1, "chest", facing="west", type="single", waterlogged="false")
        heap(ox - 4, oz + 4, ("cobblestone", "coal_ore", "cobblestone", "iron_ore"), r=1)
        heap(ox - 4, oz - 4, ("cobblestone", "stone", "copper_ore"), r=1)
        tent(ox + 1, oz + 6, "gray")
        camp(ox - 1, oz - 6)
        if level >= 2:
            heap(ox + 5, oz + 5, ("deepslate", "cobbled_deepslate", "redstone_ore"), r=1)
    b.anchor = None
    return b.b


def storehouse(style, level):
    """The kingdom's storehouse, a tithe barn in the region's style: one tall hall with a clerk's corner by the door
    (the ledger on a lectern, a desk with a candle), the real chests along the back wall and two bays left and right
    where the goods pile up as the stock grows (crates, sacks, hay bales and jars, shown by the mod in 8 stages).
    1 timber hall with two chests; 2 shelves and four chests; 3 a loft over the west bay and a hoist on the east
    gable; 4 a stone ground floor, a loft over both bays and more chests; 5 the full hall: banners, a second hoist,
    a weighing corner with a scale beam and the most room for goods."""
    b = B()
    w = STYLES[style]["wood"]
    shelf = SHELF_WOOD[style] + "_shelf"
    x0, z0, x1, z1 = STOREHOUSE
    cx = (x0 + x1) // 2
    stone = level >= 4
    h = 7 if stone else 6
    peak = hall(b, style, x0, z0, x1, z1, h, "n", kind="stone" if stone else "timber", base_h=3 if stone else None,
                windows_back=False, sign=True)
    loft_y = 4 if stone else 3
    wb = (x0 + 1, x0 + 4)                       # west bay x range
    eb = (x1 - 4, x1 - 1)                       # east bay x range
    # the clerk's corner: the ledger faces the aisle, a desk with a candle and an inkwell (a bottle) beside it
    lx, ly, lz = storehouse_ledger()
    b.put(lx, ly, lz, "lectern", facing="east", has_book="true", powered="false")
    b.put(lx - 1, 1, lz, w + "_slab", type="top", waterlogged="false")
    b.put(lx - 1, 2, lz, "candle", candles="1", lit="true", waterlogged="false")
    b.put(lx - 1, 1, lz + 1, w + "_stairs", facing="west", **ST)          # the clerk's stool
    # the real chests along the back wall (shelves with goods above them), more by the door from level 4
    chests = [(cx - 1, z1 - 1, "north"), (cx + 1, z1 - 1, "north")]
    if level >= 2:
        chests += [(cx - 2, z1 - 1, "north"), (cx + 2, z1 - 1, "north")]
    if level >= 4:
        chests += [(cx + 1, z0 + 1, "south"), (cx + 2, z0 + 1, "south")]
    for x, z, f in chests:
        b.put(x, 1, z, "chest", facing=f, type="single", waterlogged="false")
    if level >= 3:
        b.put(cx, 1, z1 - 1, "barrel", facing="north", open="false")
    if level >= 2:
        for x in range(cx - 2, cx + 3):
            b.put(x, 2, z1 - 1, shelf, facing="north")
    # lanterns on the tie beams over the aisle (chains are added by hang_lanterns)
    for x in (cx - 1, cx + 1):
        b.put(x, h - 1, (z0 + z1) // 2, "lantern", hanging="true", waterlogged="false")
    # lofts over the bays, reached by a ladder on the back wall, with a railing along the aisle
    lofts = ([wb] if level >= 3 else []) + ([eb] if level >= 4 else [])
    for (xa, xb) in lofts:
        edge = xb + 1 if xa == wb[0] else xa - 1
        for x in range(xa, xb + 1):
            for z in range(z0 + 1, z1):
                b.put(x, loft_y, z, w + "_planks")
        for z in range(z0 + 1, z1 - 1):
            b.put(edge, loft_y + 1, z, w + "_fence")
        b.put(edge, loft_y, z0 + 1, w + "_planks")         # the railing's foot rests on a beam end
        for y in range(1, loft_y + 1):
            b.put(edge, y, z1 - 1, "ladder", facing="north", waterlogged="false")
        b.put(edge, loft_y, z1 - 1, "ladder", facing="north", waterlogged="false")
        for z in (z0 + 1, z1 - 1):                         # posts under the loft's open edge
            for y in range(1, loft_y):
                if (edge, y, z) not in b.b:
                    b.put(edge, y, z, MAT[style]["log"], axis="y")
    # hoists on the gables: a beam out of the gable with a chain and a hay bale on the hook
    for side, on in ((x1, level >= 3), (x0, level >= 5)):
        if not on:
            continue
        out = 1 if side == x1 else -1
        zc = (z0 + z1) // 2
        y = h - 1 if style == "arid" else h + 2      # under the flat roof's edge in the desert, else out of the gable
        b.put(side + out, y, zc, w + "_fence")
        b.put(side + 2 * out, y, zc, w + "_fence")
        for yy in range(3, y):
            b.put(side + 2 * out, yy, zc, "iron_chain", axis="y", waterlogged="false")
        b.put(side + 2 * out, 2, zc, "hay_block", axis="y")
        b.put(side + out, y - 1, zc, w + "_trapdoor", facing="west" if out > 0 else "east", half="top", open="true",
              powered="false", waterlogged="false")       # the loading hatch under the beam
    if level >= 5:
        for x in (cx - 3, cx + 3):                          # the kingdom's banners on the front
            wall_banner(b, x, 4, z0 - 1, "north")
        # the weighing place in the aisle: a balance beam on a post, a pan (a weighted plate) on a crate at each end
        sz = z1 - 3
        b.put(cx, 1, sz, "polished_andesite")
        b.put(cx, 2, sz, MAT[style]["log"], axis="y")
        for dx in (-1, 0, 1):
            b.put(cx + dx, 3, sz, w + "_fence")
        for dx in (-1, 1):
            b.put(cx + dx, 1, sz, "barrel", facing="up", open="false")
            b.put(cx + dx, 2, sz, "heavy_weighted_pressure_plate", power="0")
    # the goods: spots in the bays (and on the lofts), filled from the back wall forward, bottom layer first
    goods = [("barrel", dict(facing="up", open="false")), ("hay_block", dict(axis="y")), ("white_wool", {}),
             ("barrel", dict(facing="north", open="false")), ("brown_wool", {}), ("decorated_pot", dict(facing="north",
             cracked="false", waterlogged="false")), ("barrel", dict(facing="east", open="false")), ("hay_block", dict(axis="x"))]
    spots = []
    floors = [(wb, 1), (eb, 1)] + [(bay, loft_y + 1) for bay in lofts]
    for layer in (0, 1):
        for (xa, xb), y in floors:
            if layer == 1 and y > 1:
                continue                                    # one layer on the lofts, under the roof beams
            for z in range(z1 - 1, z0, -1):
                for x in range(xa, xb + 1):
                    edge = xb + 1 if xa == wb[0] else xa - 1
                    near_edge = abs(x - edge) == 1
                    if near_edge and (y > 1 or z >= z1 - 2):
                        continue                            # keep the way to the ladder and along the railing free
                    if layer == 1 and (near_edge or z <= z0 + 2):
                        continue                            # the second layer stays back from the aisle and windows
                    spots.append((x, y + layer, z))
    keep = {1: 12, 2: 20, 3: 32, 4: 44, 5: 56}[level]
    bottom = sorted((p for p in spots if p not in b.b and p[1] != 2), key=lambda p: (p[1] != 1, -p[2], p[0]))[:keep]
    upper = [p for p in spots if p not in b.b and p[1] == 2 and (p[0], 1, p[2]) in bottom]
    spots = bottom + upper[:keep - len(bottom)]
    fill = []
    for i, (x, y, z) in enumerate(spots):
        name, props = goods[hsh(x, y, z) % len(goods)]
        fill.append((x, y, z, "minecraft:" + name, {k: str(v) for k, v in props.items()}, 1 + i * 8 // len(spots)))
    FILL_OF[id(b.b)] = fill
    return b.b


def dock(style, level):
    """Dock at the nearest water (placed by the mod on the shore): a pier into the water on log posts, a little
    roof at the end with a barrel; level 2 is longer, with a side jetty and a fish drying rack.
    Local frame: the shore is at z = 0, the water lies toward +z, y = 0 is the water surface."""
    s = STYLES[style]
    b = B()
    w = s["wood"]
    log = MAT[style]["log"]
    L = 10 if level == 1 else 15
    for z in range(0, L):
        for x in (-1, 0, 1):
            b.put(x, 0, z, w + "_planks")
        if z % 4 == 0:
            for x in (-2, 2):
                for y in range(-3, 2):
                    b.put(x, y, z, log, axis="y")
                if z in (0, L - 4):
                    b.put(x, 2, z, "lantern", hanging="false", waterlogged="false")
    small_roof(b, style, -3, 3, L - 1, L - 5, 4)               # the fishing hut's roof
    for x in (-2, 2):
        for z in (L - 4, L - 1):
            for y in range(1, 4):
                b.put(x, y, z, w + "_fence")
    b.put(-1, 1, L - 2, "barrel", facing="up", open="false")
    b.put(1, 1, L - 1, "composter", level="0")
    b.put(-1, 1, L - 3, "barrel", facing="up", open="false")    # the catch, a net on a rack, a stool
    b.put(1, 1, L - 3, w + "_stairs", facing="west", **ST)
    b.put(0, 3, L - 3, "lantern", hanging="true", waterlogged="false")
    if level >= 2:
        for x in range(2, 8):
            b.put(x, 0, L // 2, w + "_planks")
        for x in (4, 6):
            b.put(x, 1, L // 2 - 1, w + "_fence")
            b.put(x, 2, L // 2 - 1, w + "_fence")
        for x in range(4, 7):
            b.put(x, 3, L // 2 - 1, w + "_slab", type="bottom", waterlogged="false")
    return b.b


def donjon(b, style):
    """Citadel: a tall square tower rises from the keep's roof (motte frame: keep at y 4, roof at 16), with
    windows, battlements, the kingdom's banners and a beacon on a small iron pyramid at the very top."""
    stone, alt, top = MAT[style]["stone"], MAT[style]["alt"], MAT[style]["top"]
    cx, cz = 7, -7
    base, height = 17, 18
    for x in range(cx - 3, cx + 4):
        for z in range(cz - 3, cz + 4):
            edge = x in (cx - 3, cx + 3) or z in (cz - 3, cz + 3)
            for y in range(base, base + height):
                if edge:
                    window = y % 5 == 2 and (x == cx or z == cz)
                    b.put(x, y, z, "iron_bars" if window else (alt if (x + y + z) % 7 == 0 else stone),
                          **(dict(north="true", south="true", east="false", west="false", waterlogged="false") if window and x != cx
                             else dict(north="false", south="false", east="true", west="true", waterlogged="false") if window else {}))
                else:
                    b.put(x, y, z, "air")
            b.put(x, base + height, z, stone)
            if edge and (x + z) % 2 == 0:
                b.put(x, base + height + 1, z, top, up="true", north="none", south="none", east="none", west="none", waterlogged="false")
    for y in (base, base + 1):
        b.put(cx, y, cz + 3, "air")  # doorway from the keep's roof
    # beside the window column: a ladder can't hold on to iron bars
    for y in range(base, base + height):
        b.put(cx + 2, y, cz - 1, "ladder", facing="west", waterlogged="false")
    b.put(cx + 2, base + height, cz - 1, "air")
    for x in range(cx - 1, cx + 2):
        for z in range(cz - 1, cz + 2):
            b.put(x, base + height + 1, z, "iron_block")
    b.put(cx, base + height + 2, cz, "beacon")
    for x, z, f in ((cx, cz + 4, "south"), (cx, cz - 4, "north"), (cx + 4, cz, "east"), (cx - 4, cz, "west")):
        b.put(x, base + height - 3, z, "{color}_wall_banner", facing=f)


LAIR = (1, -40, 17, -24)  # north of the castle, inside the walls


def lair(style, level):
    """Dragon lair north of the castle, inside the walls: a round court of end stone behind a low stone ring wall
    with a gate to the south, a stone path to the castle, obsidian pillars with end rods and a nest in the middle;
    level 2 adds purpur arches, chorus plants and the dragon egg pedestal (the egg is placed by the mod)."""
    import math
    b = B()
    x0, z0, x1, z1 = LAIR
    cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
    r = (x1 - x0) // 2
    stone = "cobblestone" if style == "frozen" else "stone_bricks"
    wall_top = "cobblestone_wall" if style == "frozen" else "stone_brick_wall"
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            d = ((x - cx) ** 2 + (z - cz) ** 2) ** 0.5
            if d <= r + 0.5:
                b.put(x, -1, z, "end_stone" if d > 3 else "end_stone_bricks")
                if d <= 3:
                    b.put(x, -2, z, "obsidian")
            gate = z > cz and abs(x - cx) <= 1
            if r - 0.5 < d <= r + 0.5 and not gate:
                b.put(x, 0, z, stone if (x * 7 + z * 3) % 6 else "mossy_" + stone)
                b.put(x, 1, z, wall_top, up="true", north="none", south="none", east="none", west="none", waterlogged="false")
    # the gate posts and the path south to the castle
    for x in (cx - 2, cx + 2):
        for y in range(0, 3):
            b.put(x, y, z1, stone)
        b.put(x, 3, z1, "lantern", hanging="false", waterlogged="false")
    for i in range(8):
        a = math.pi * 2 * i / 8
        px, pz = cx + round(math.cos(a) * (r - 3)), cz + round(math.sin(a) * (r - 3))
        for y in range(0, 5 + (i % 3)):
            b.put(px, y, pz, "obsidian" if y % 4 else "crying_obsidian")
        b.put(px, 5 + (i % 3), pz, "end_rod", facing="up")
    b.put(cx, 0, cz, "end_stone_brick_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
    if level >= 2:
        for dx, dz in ((-3, 0), (3, 0), (0, -3), (0, 3)):
            for y in range(0, 4):
                b.put(cx + dx, y, cz + dz, "purpur_pillar", axis="y")
            b.put(cx + dx, 4, cz + dz, "purpur_slab", type="bottom", waterlogged="false")
        for dx, dz in ((-2, 2), (2, -2), (-2, -2)):
            b.put(cx + dx, 0, cz + dz, "chorus_flower", age="5")
        b.put(cx, 1, cz, "air")
    return b.b


def tram_json():
    """The tram loop for layout.json: its cells in order and its stops (name, index in the loop)."""
    path, stops = tram_loop()
    return {"loop": [list(c) for c in path], "stops": [[name, i] for name, i, u, v in stops]}


def greenery(jobs, shape):
    """Spots for the town's own greenery (user, 2026-11-25: the empty grass inside the castle should get trees, flowers
    and bushes): cells inside the walls that no building, street or lane of any style ever takes, with room around.
    [[x, z, kind]] with kind 0 a tree, 1 a patch of flowers, 2 a bush."""
    from collections import deque
    set_shape(shape)
    try:
        path, ring, inside = ring_info()
        taken = set(ring) | set(tram_loop()[0])
        lx0, lz0, lx1, lz1 = RESERVED["lord"]     # nothing grows in the lord's own plot: it is his to build on
        taken |= {(x, z) for x in range(lx0, lx1 + 1) for z in range(lz0, lz1 + 1)}
        for style, name, blocks, *_ in jobs:
            if name.startswith("tent_") or track_of(name) == "tram":
                continue
            for (x, y, z), v in blocks.items():
                if -1 <= y <= 4 and v[0] != "minecraft:air" or y == -1:
                    taken.add((x, z))
        dist = {c: 0 for c in taken}
        q = deque(taken)
        while q:
            c = q.popleft()
            d = dist[c]
            if d >= 9:
                continue
            for n in ((c[0] + 1, c[1]), (c[0] - 1, c[1]), (c[0], c[1] + 1), (c[0], c[1] - 1)):
                if n not in dist:
                    dist[n] = d + 1
                    q.append(n)
        x0, x1, z0, z1 = WALL
        free = [c for c in inside if dist.get(c, 99) >= 2 and x0 + 9 <= c[0] <= x1 - 9 and z0 + 9 <= c[1] <= z1 - 9]
        h = lambda c: (c[0] * 73856093 ^ c[1] * 19349663) % 1000003
        free.sort(key=h)
        out, trees, small = [], [], []
        for c in free:
            if dist.get(c, 99) >= 5 and all(abs(c[0] - t[0]) + abs(c[1] - t[1]) >= 14 for t in trees):
                trees.append(c)
                out.append([c[0], c[1], 0])
        for c in free:
            if all(abs(c[0] - t[0]) + abs(c[1] - t[1]) >= 5 for t in trees) and all(abs(c[0] - t[0]) + abs(c[1] - t[1]) >= 7 for t in small):
                small.append(c)
                out.append([c[0], c[1], 2 if h(c) % 3 == 0 else 1])
        return out
    finally:
        set_shape("square")


def write_layout(jobs, plots, round_jobs=()):
    """kingdomquest/layout.json: the site plan the mod reads (Layout.java), in the frame of tools/buildings.py (the heart
    at HEART): the wall ring, the gate, the towers, every track's plot and move, the square, the keep's plot and
    reserved plots."""
    union = {}
    for (style, track), rects in plots.items():
        for r in rects:
            u = union.get(track, r)
            union[track] = [min(u[0], r[0]), min(u[1], r[1]), max(u[2], r[2]), max(u[3], r[3])]
    keep = None
    for style, name, blocks, *_ in jobs:
        if track_of(name) == "main" and not name.startswith("tent_"):
            # the castle itself, not the town houses of the main track (user, 2026-11-25: the settlement's area on the
            # realm map covered the whole town)
            houses = HOUSE_RECTS.get(style, [])
            for (x, y, z), v in blocks.items():
                if any(r[0] <= x <= r[2] and r[1] <= z <= r[3] for r in houses):
                    continue
                if z < HEART[2] - 2 and y >= -1 and v[0] != "minecraft:air":
                    keep = [x, z, x, z] if keep is None else [min(keep[0], x), min(keep[1], z), max(keep[2], x), max(keep[3], z)]
    plaza = next(t for t in ROAD_TRUNKS if t[0] == "plaza")
    j = {"heart": list(HEART), "wall": list(WALL), "gate": [HEART[0], WALL[3]], "moat": max(MOAT_PROFILE),
         "towers": {str(lv): [list(t) for t in tower_spots(lv)] for lv in (2, 4)},
         "relocate": {k: list(v) for k, v in sorted(RELOCATE.items())},
         "plots": {k: v for k, v in sorted(union.items())}, "keep": keep,
         "square": [plaza[1][0], plaza[2][0], plaza[1][1], plaza[2][1]],
         "reserved": {k: list(v) for k, v in RESERVED.items()},
         # the lord's own plot per level (x0, z0, x1, z1, its gate in the middle of the south side) and the inner ward
         "lordplot": {str(lv): list(r) for lv, r in LORD_PLOT.items()},
         "inner": list(INNER_WARD), "inner_gates": list(INNER_GATES),
         # levelled with the plateau outside the walls: the tournament field
         "outside": {},
         # the town houses of the main track per style: x0, z0, x1, z1 (each set on the graded land, only where it is flat)
         "houses": {st: [list(r) for r in rs] for st, rs in sorted(HOUSE_RECTS.items())},
         # the streets as rectangles: x0, z0, x1, z1 and 0 when they run along z (north-south), 1 along x
         "streets": [[xa, za, xb, zb, 0 if axis == "x" else 1] for name, (xa, xb), (za, zb), (axis, line), par, own in ROAD_TRUNKS
                     if name != "plaza" and not name.startswith("place_")],
         "tram": tram_json(),
         "green": greenery(jobs, "square")}
    # the round castle's ring: its box, the ellipse (centre x, z, half axes), the towers and the streets (the main
    # street runs on to its gate)
    set_shape("round")
    try:
        j["round"] = {"wall": list(WALL), "ellipse": list(ROUND), "gate": [HEART[0], WALL[3]],
                      "towers": {str(lv): [list(t) for t in tower_spots(lv)] for lv in (2, 4)},
                      "streets": [[xa, za, xb, zb, 0 if axis == "x" else 1] for name, (xa, xb), (za, zb), (axis, line), par, own
                                  in ROAD_TRUNKS if name != "plaza" and not name.startswith("place_")],
                      "tram": tram_json(),
                      "green": greenery([j for j in jobs if track_of(j[1]) not in SHAPED_TRACKS] + list(round_jobs), "round")}
    finally:
        set_shape("square")
    # each template's front door and outline (see front_and_outline): style -> name -> [door x, z, out x, z] / [x0, z0, x1, z1]
    fronts, outlines = {}, {}
    ordered = sorted(list(jobs) + list(round_jobs), key=lambda jb: (jb[0], track_of(jb[1]), MAIN_ORDER.index(jb[1]) if jb[1] in MAIN_ORDER
                                                                     else int(jb[1].rsplit("_", 1)[1]) if jb[1].rsplit("_", 1)[-1].isdigit() else 0))
    last = {}
    for style, name, blocks, *_ in ordered:
        if name.startswith(("road_", "lamp_", "wall_", "tram_", "postern_")):
            continue
        front, outline = front_and_outline(style, name, blocks, last.get((style, track_of(name))))
        last[(style, track_of(name))] = front
        if front:
            fronts.setdefault(style, {})[name] = front
        if outline:
            outlines.setdefault(style, {})[name] = outline
    j["fronts"] = {k: dict(sorted(v.items())) for k, v in sorted(fronts.items())}
    j["outlines"] = {k: dict(sorted(v.items())) for k, v in sorted(outlines.items())}
    with open(os.path.join(OUT, "..", "layout.json"), "w") as f:
        json.dump(j, f, indent=1)


def normalize(blocks, extra=()):
    """Shifts a plot so no coordinate is negative (buildings may reach west/north of the base frame).
    Returns blocks, heart, size and the shifted extra points."""
    # the plot is the blocks' bounding box; the heart may lie outside it (add-ons far from the square),
    # so levelling an add-on only touches its own area
    xs = [p[0] for p in blocks]
    zs = [p[2] for p in blocks]
    dx, dz = -min(xs), -min(zs)
    nb = {(x + dx, y, z + dz): v for (x, y, z), v in blocks.items()}
    size = (max(xs) + dx + 1, max(max(p[1] for p in blocks) + 1, 8), max(zs) + dz + 1)
    heart = (HEART[0] + dx, HEART[1], HEART[2] + dz)
    return nb, heart, size, [None if e is None else (e[0] + dx, e[1], e[2] + dz) for e in extra]


def to_json(blocks, seconds, storage=None, animals=None, pads=None):
    segs = SEGS_OF.get(id(blocks), {})
    anchors = ANCHORS_OF.get(id(blocks), {})
    follow = id(blocks) in FOLLOW
    orig = blocks
    blocks, heart, size, (storage,) = normalize(blocks, [storage])
    shift = (heart[0] - HEART[0], heart[2] - HEART[2])
    names, palette, out = {}, [], []
    for (x, y, z), (name, props) in sorted(blocks.items(), key=lambda kv: (kv[0][1], kv[0][2], kv[0][0])):
        key = (name, tuple(sorted(props.items())))
        if key not in names:
            names[key] = len(palette)
            e = {"Name": name}
            if props:
                e["Properties"] = props
            palette.append(e)
        seg = segs.get((x - shift[0], y, z - shift[1]))
        anc = anchors.get((x - shift[0], y, z - shift[1]))
        for one in (seg or [None]):  # a block shared by several lanes is listed once for each
            row = [x, y, z, names[key]]
            if one is not None or anc is not None:
                row.append(one if one is not None else -1)
            if anc is not None:
                row += [anc[0] + shift[0], anc[1] + shift[1]]
            out.append(row)
    j = {"size": list(size), "heart": list(heart), "seconds": seconds, "palette": palette, "blocks": out}
    if storage:
        j["storage"] = list(storage)
    fill = FILL_OF.get(id(orig))
    if fill:
        rows = []
        for x, y, z, name, props in [f[:5] for f in fill]:
            key = (name, tuple(sorted(props.items())))
            if key not in names:
                names[key] = len(palette)
                palette.append({"Name": name, **({"Properties": props} if props else {})})
        for x, y, z, name, props, stage in fill:
            rows.append([x + shift[0], y, z + shift[1], names[(name, tuple(sorted(props.items())))], stage])
        j["fill"] = rows
    if pads:
        j["pads"] = [[a + shift[0], c + shift[1], e + shift[0], g + shift[1]] for a, c, e, g in pads]
    if follow:
        j["follow"] = True
    if segs:
        j["segments"] = [{"name": n, "any": [[t, l] for t, l in rules]} for n, rules in SEGDEF_OF[id(orig)]]
    if animals:
        dx, dz = heart[0] - HEART[0], heart[2] - HEART[2]
        j["animals"] = [[a[0], a[1] + dx, a[2], a[3] + dz] for a in animals]
    return j


SECONDS = {1: 60, 2: 90, 3: 150}

# what the castle's shape changes: these get round templates (<style>_round/); the rest is shared
SHAPED_TRACKS = ("walls", "gate", "postern", "roads", "lamps", "tram")


def shaped_jobs(style, key):
    """The shape's own templates of a style (walls, gate, posterns) for the current shape, filed under key."""
    out = []
    for level, secs in ((1, 300), (2, 300), (3, 420), (4, 480)):
        out.append((key, f"wall_{level}", walls(style, level), secs, None, None))
    for level in (1, 2, 3, 4):
        out.append((key, f"gate_{level}", gate(style, level), 120 + 60 * level, None, None, 3))
    out.append((key, "gate_5", lava_trap(style, 5), 240, None, None))
    for level in (1, 2, 3):
        out.append((key, f"postern_{level}", postern(style, level), 120, None, None))
    for level in (1, 2, 3):
        out.append((key, f"tram_{level}", tram(style, level), 240 + 120 * level, None, None))
    return out


def build_jobs(styles=None):
    """Every template of every style: (style, id, blocks, seconds, storage, animals, apron), spacing moves applied."""
    jobs = []
    del DOCK_JOBS[:]
    MOVE = {"brewery": (1, 1), "wood": (-3, 0), "guild": (-2, -3), "barracks": (0, 2)}  # spacing (see tools/check.py)

    def moved(j):
        style, name, blocks, seconds, storage, animals = j[:6]
        d0 = MOVE.get(name.rsplit("_", 1)[0], (0, 0))
        d1 = RELOCATE.get(track_of(name), (0, 0))
        d = (d0[0] + d1[0], d0[1] + d1[1])
        if d == (0, 0):
            return j
        nb = {(x + d[0], y, z + d[1]): v for (x, y, z), v in blocks.items()}
        for reg in (SEGS_OF, ANCHORS_OF):
            if id(blocks) in reg:
                reg[id(nb)] = {(x + d[0], y, z + d[1]): v for (x, y, z), v in reg[id(blocks)].items()}
        if id(blocks) in FOLLOW:
            FOLLOW.add(id(nb))
        if id(blocks) in SEGDEF_OF:
            SEGDEF_OF[id(nb)] = SEGDEF_OF[id(blocks)]
        hd = HALL_DOORS.get(id(blocks))
        if hd and hd[0] is blocks:     # the halls' doors move with their building
            HALL_DOORS[id(nb)] = (nb, [(h[0], h[1] + d[0], h[2] + d[1], h[3] + d[0], h[4] + d[1], h[5]) for h in hd[1]])
        if id(blocks) in FILL_OF:      # the storehouse's goods move with it (it moved in the 2026-11-29 layout)
            FILL_OF[id(nb)] = [(f[0] + d[0], f[1], f[2] + d[1]) + tuple(f[3:]) for f in FILL_OF[id(blocks)]]
        st = None if storage is None else (storage[0] + d[0], storage[1], storage[2] + d[1])
        an = None if animals is None else [[a[0], a[1] + d[0], a[2], a[3] + d[1]] for a in animals]
        return (style, name, nb, seconds, st, an) + tuple(j[6:])
    STORE = (FARM[0] - 2, 0, FARM[1] + FARM[3] // 2 - 1)
    want = list(styles or (list(STYLES) + [st + "_round" for st in STYLES]))
    bases = [st for st in want if not st.endswith("_round")]
    bases += [st[:-6] for st in want if st.endswith("_round") and st[:-6] not in bases]
    for style in bases:
        first = len(jobs)
        for level in (1, 2, 3):
            jobs.append((style, f"tent_{level}", tent(style, level), SECONDS[level], None, None))
        for level, secs in ((1, 240), (2, 200), (3, 200)):
            jobs.append((style, f"hamlet_{level}", hamlet(style, level), secs, TAX_STORE if level >= 2 else None, None))
        jobs.append((style, "village_1", hamlet(style, 4), 300, TAX_STORE, None))
        jobs.append((style, "town_1", hamlet(style, 5), 420, TAX_STORE, None))
        jobs.append((style, "castle_1", hamlet(style, 6), 600, TAX_STORE, None))
        jobs.append((style, "castle_2", hamlet(style, 7), 720, TAX_STORE, None))
        jobs.append((style, "citadel_1", hamlet(style, 8), 900, TAX_STORE, None))
        for level in (1, 2):
            jobs.append((style, f"lair_{level}", lair(style, level), 300, None, None))
        for level in (1, 2):
            jobs.append((style, f"cellar_{level}", cellar(style, level), 150, CELLAR_STORE, None))
        for level, secs in ((1, 300), (2, 300), (3, 420), (4, 480)):
            jobs.append((style, f"wall_{level}", walls(style, level), secs, None, None))
        for level in (1, 2, 3, 4):
            jobs.append((style, f"gate_{level}", gate(style, level), 120 + 60 * level, None, None, 3))
        for level in (1, 2, 3):
            jobs.append((style, f"guild_{level}", guild_hall(style, level), 200, GUILD_STORE, None))
        jobs.append((style, "gate_5", lava_trap(style, 5), 240, None, None))
        for name in SHOPS:
            for level in ((1, 2, 3) if name in ("tavern", "market") else (1, 2)):
                jobs.append((style, f"{name}_{level}", shop(style, name, level), 160 + 40 * level, shop_store(name), None))
        for level in (1, 2):
            DOCK_JOBS.append((style, level))
        for level in (1, 2):
            jobs.append((style, f"apiary_{level}", apiary(style, level), 150, APIARY_STORE,
                         [["bee", 52, 1, 5], ["bee", 50, 1, 7], ["bee", 54, 1, 6]] if level == 1 else [["bee", 51, 1, 6], ["bee", 53, 1, 7]]))
            jobs.append((style, f"trophy_{level}", trophy_hall(style, level), 200, None, None))
            jobs.append((style, f"royal_{level}", royal_house(style, level), 360, None, None))
        for level in (1, 2, 3):
            jobs.append((style, f"kennel_{level}", kennel(style, level), 120, None, None))
        jobs.append((style, "cellar_3", secret_vault(style, 3), 200, CELLAR_STORE, None))
        jobs.append((style, "barracks_3", barracks(style, 3), 260, BARRACKS_STORE, None))
        jobs.append((style, "barracks_4", barracks(style, 4), 200, BARRACKS_STORE, None))
        for level in (4, 5, 6):
            jobs.append((style, f"guild_{level}", guild_level(style, level), 220, GUILD_STORE, None))
        for level in (1, 2):
            jobs.append((style, f"barracks_{level}", barracks(style, level), 200, BARRACKS_STORE, None))
            jobs.append((style, f"library_{level}", library(style, level), 180, LIB_STORE, None))
            jobs.append((style, f"brewery_{level}", brewery(style, level), 180, BREW_STORE, None))
            jobs.append((style, f"stables_{level}", stables(style, level), 180, STABLE_STORE,
                         [["horse", 44, 0, 32], ["horse", 48, 0, 31]] if level == 1 else [["donkey", 50, 0, 32]]))
        for level, secs in ((1, 120), (2, 150), (3, 180)):
            jobs.append((style, f"farm_{level}", farm(style, level), secs, STORE,
                         [["cow", 39, 0, 4], ["cow", 40, 0, 6], ["sheep", 38, 0, 7], ["sheep", 41, 0, 3], ["chicken", 37, 0, 5],
                          ["chicken", 38, 0, 3]] if level == 2 else None))
        for level, secs in ((1, 150), (2, 150), (3, 180)):
            jobs.append((style, f"smith_{level}", smithy(style, level), secs, SMITH_STORE, None))
            jobs.append((style, f"wood_{level}", woodcutter(style, level), secs, WOOD_STORE, None))
        for level in (1, 2, 3, 4, 5):
            jobs.append((style, f"storehouse_{level}", storehouse(style, level), 180 + 60 * level, storehouse_ledger(), None))
        for level, secs in ((1, 600), (2, 900)):
            jobs.append((style, f"church_{level}", church(style, level), secs, None, None))
        jobs.append((style, "townhall_1", townhall(style, 1), 600, None, None))
        jobs.append((style, "garden_1", garden(style, 1), 300, None, None))
        jobs.append((style, "markethall_1", markethall(style, 1), 420, None, None))
        jobs.append((style, "belfry_1", belfry(style, 1), 420, None, None))
        jobs.append((style, "monastery_1", monastery(style, 1), 900, None, None))
        for level in (1, 2, 3):
            jobs.append((style, f"postern_{level}", postern(style, level), 120, None, None))
        for level in (1, 2, 3):
            jobs.append((style, f"tram_{level}", tram(style, level), 240 + 120 * level, None, None))
        # the tournament is held inside the walls (user, 2026-11-25: the field outside stood on an island of its own)
        jobs.append((style, "tourney_1", lists_yard(style, 1), 300, None, None))
        for level in (1, 2):
            jobs.append((style, f"jail_{level}", jail(style, level), 300, None, None))
        for level in (1, 2, 3, 4):
            jobs.append((style, f"lordplot_{level}", lord_plot(style, level), 60 + 30 * level, None, None))
        for name in OUTPOSTS:
            for level in (1, 2):
                jobs.append((style, f"{name}_{level}", outpost(style, name, level), 300 + 120 * level, None, None))
        # the style's buildings are done: light them, apply the spacing moves, then lay the roads around them
        mine = jobs[first:]
        for j in mine:
            hang_lanterns(j[2])
        mine = [moved(j) for j in mine]
        add_town_houses(style, mine)
        pre = list(mine)
        plan_roads(style, mine)
        for level in (1, 2, 3, 4):
            mine.append((style, f"road_{level}", roads(style, level), 90 + 30 * level, None, None))
        for level in (1, 2, 3):
            mine.append((style, f"lamp_{level}", lamps(style, level), 60 + 30 * level, None, None))
        jobs[first:] = mine if style in want else []
        if style + "_round" in want:
            # the round castle: its own walls, gate, posterns and the roads laid around them; everything else as square
            rs = style + "_round"
            set_shape("round")
            try:
                shaped = shaped_jobs(style, rs)
                for j in shaped:
                    hang_lanterns(j[2])
                rmine = [(rs,) + j[1:] for j in pre if track_of(j[1]) not in SHAPED_TRACKS] + [moved(j) for j in shaped]
                plan_roads(rs, rmine)
                for level in (1, 2, 3, 4):
                    rmine.append((rs, f"road_{level}", roads(style, level, rs), 90 + 30 * level, None, None))
                for level in (1, 2, 3):
                    rmine.append((rs, f"lamp_{level}", lamps(style, level, rs), 60 + 30 * level, None, None))
            finally:
                set_shape("square")
            jobs += rmine

    def apron(name):
        # the land is shaped by the site's grading plan at the founding (Grade.java): a building only clears a flat margin
        # of 3 around its plot (plants, a tree grown since); walls, roads and lamps follow the graded land
        return 0 if name.startswith(("road_", "lamp_", "wall_", "lordplot_")) else 3
    return [j if len(j) == 7 else j + (apron(j[1]),) for j in jobs]


if __name__ == "__main__":
    jobs = build_jobs()
    # round castles: only the templates the shape changes are written (the mod falls back to the square ones)
    round_jobs = [j for j in jobs if j[0].endswith("_round") and track_of(j[1]) in SHAPED_TRACKS]
    jobs = [j for j in jobs if not j[0].endswith("_round")]
    # The plot of a track: the footprints of all its levels. Every level levels the whole plot, so the land is
    # shaped once, for the biggest version, and an upgrade never has to cut into what was built around it.
    NO_PLOT = ("walls", "roads", "lamps", "gate", "dock", "cellar", "postern", "tram", "quarry", "lumbercamp", "minecamp")
    plots = {}
    for style, name, blocks, *_ in jobs:
        if name.startswith("tent_") or track_of(name) in NO_PLOT:
            continue
        cells = [(x, z) for (x, y, z), v in blocks.items() if y >= 0 and v[0] != "minecraft:air"]
        if track_of(name) == "main":
            # the town houses stand on the plateau, not on the main building's plot (the mod sets each on the graded land)
            houses = HOUSE_RECTS.get(style, [])
            cells = [c for c in cells if not any(r[0] <= c[0] <= r[2] and r[1] <= c[1] <= r[3] for r in houses)]
        if cells:
            rect = (min(c[0] for c in cells), min(c[1] for c in cells), max(c[0] for c in cells), max(c[1] for c in cells))
            rects = plots.setdefault((style, track_of(name)), [])
            if rect not in rects:
                rects.append(rect)
    for style, name, blocks, seconds, storage, animals, apron in jobs + round_jobs:
        os.makedirs(os.path.join(OUT, style), exist_ok=True)
        with open(os.path.join(OUT, style, f"{name}.json"), "w") as f:
            pads = None if name.startswith("tent_") else plots.get((style, track_of(name)))
            if track_of(name) == "lordplot":
                pads = lord_pieces(int(name.rsplit("_", 1)[1]))   # never the part he already has
            j = to_json(blocks, seconds, storage, animals, pads)
            if apron:
                j["apron"] = apron
            json.dump(j, f, separators=(",", ":"))
        if "--render" in sys.argv and (len(sys.argv) < 3 or name in sys.argv[2:]):
            sys.path.insert(0, os.path.dirname(__file__))
            from render import render, add_ground
            nb, _, size, _ = normalize(blocks)
            colored = {p: (n.replace("{color}", "minecraft:blue"), pr) for p, (n, pr) in nb.items()}
            g = add_ground({p: v for p, v in colored.items() if p[1] >= 0}, size, pad=0)
            for p, v in colored.items():
                if p[1] < 0:
                    g[p] = v
            os.makedirs("build/previews", exist_ok=True)
            render(g, size, 0, 3, bg=(170, 200, 230, 255)).save(f"build/previews/{style}_{name}.png")
    write_layout(jobs, plots, round_jobs)
    for style, level in DOCK_JOBS:
        blocks = dock(style, level)
        nb, heart, size, _ = normalize(blocks)
        # the dock's own origin (shore point 0,0,0) is its heart
        xs = [p[0] for p in blocks]
        zs = [p[2] for p in blocks]
        heart = (-min(xs), 0, -min(zs))
        names, palette, out = {}, [], []
        for (x, y, z), (name, props) in sorted(nb.items(), key=lambda kv: (kv[0][1], kv[0][2], kv[0][0])):
            key = (name, tuple(sorted(props.items())))
            if key not in names:
                names[key] = len(palette)
                e = {"Name": name}
                if props:
                    e["Properties"] = props
                palette.append(e)
            out.append([x, y, z, names[key]])
        j = {"size": list(size), "heart": list(heart), "seconds": 150, "palette": palette, "blocks": out, "anchored": True,
             "storage": [-1 + heart[0], 1, (10 if level == 1 else 15) - 2 + heart[2]]}
        with open(os.path.join(OUT, style, f"dock_{level}.json"), "w") as f:
            json.dump(j, f, separators=(",", ":"))
    # the buildings along the country roads (tools/roadside.py): placed by the mod on the road, origin = heart
    import roadside
    side = roadside.jobs()
    for style, name, blocks, animals in side:
        nb, _, size, _ = normalize(blocks)
        heart = (-min(p[0] for p in blocks), 0, -min(p[2] for p in blocks))
        names, palette, out = {}, [], []
        for (x, y, z), (bname, props) in sorted(nb.items(), key=lambda kv: (kv[0][1], kv[0][2], kv[0][0])):
            key = (bname, tuple(sorted(props.items())))
            if key not in names:
                names[key] = len(palette)
                palette.append({"Name": bname, **({"Properties": props} if props else {})})
            out.append([x, y, z, names[key]])
        j = {"size": list(size), "heart": list(heart), "seconds": 0, "palette": palette, "blocks": out, "anchored": True}
        if animals:
            j["animals"] = [[a[0], a[1] + heart[0], a[2], a[3] + heart[2]] for a in animals]
        with open(os.path.join(OUT, style, f"{name}.json"), "w") as f:
            json.dump(j, f, separators=(",", ":"))
    print(len(jobs) + len(DOCK_JOBS) + len(side), "templates")
