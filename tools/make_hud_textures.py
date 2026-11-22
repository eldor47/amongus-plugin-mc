"""Draws the resource pack textures into src/main/resources/pack (textures/ and items/).

Run from the project root:  python tools/make_hud_textures.py

The plugin measures every glyph from these PNGs when it starts, so the art can be repainted
(here or in an image editor) without touching the Java code, as long as each sheet keeps the
same number of cells and the same cell size.
"""
import os
import struct
import zlib

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "pack", "textures")

PNG_SIGNATURE = bytes([0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A])

PALETTE = {
    ".": (0, 0, 0, 0),
    "#": (255, 255, 255, 255),   # white: tinted by the text colour in game
    "K": (24, 24, 34, 255),      # outline
    "W": (255, 255, 255, 255),
    "G": (196, 202, 214, 255),
    "g": (126, 132, 150, 255),
    "R": (236, 72, 72, 255),
    "r": (160, 40, 48, 255),
    "Y": (255, 208, 64, 255),
    "y": (204, 146, 30, 255),
    "B": (86, 196, 255, 255),
    "b": (44, 120, 196, 255),
    "S": (238, 190, 150, 255),
    "E": (96, 222, 116, 255),
    "N": (122, 78, 44, 255),
    "P": (10, 10, 16, 176),      # panel background
    "L": (150, 150, 168, 255),   # progress bar frame
    "D": (40, 40, 52, 255),      # progress bar, empty part
    "F": (255, 255, 255, 255),   # progress bar, filled part
    "f": (206, 206, 206, 255),   # progress bar, filled part (shaded row)
}


def write_png(path, rows):
    height = len(rows)
    width = len(rows[0])
    raw = bytearray()
    for row in rows:
        assert len(row) == width, (path, row)
        raw.append(0)
        for ch in row:
            raw.extend(PALETTE[ch])

    def chunk(kind, data):
        body = kind + data
        return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
    png += chunk(b"IEND", b"")
    with open(path, "wb") as handle:
        handle.write(png)
    print(f"{os.path.basename(path)}: {width}x{height}")


def side_by_side(cells):
    """Joins equally sized cells into one row of a sheet."""
    return ["".join(cell[y] for cell in cells) for y in range(len(cells[0]))]


def stacked(cells):
    rows = []
    for cell in cells:
        rows.extend(cell)
    return rows


# ---- digits: 5x7 cells, white so the plugin can colour them -----------------------------
DIGITS = [
    [".###.", "#...#", "#..##", "#.#.#", "##..#", "#...#", ".###."],  # 0
    ["..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###."],  # 1
    [".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####"],  # 2
    [".###.", "#...#", "....#", "..##.", "....#", "#...#", ".###."],  # 3
    ["...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#."],  # 4
    ["#####", "#....", "####.", "....#", "....#", "#...#", ".###."],  # 5
    [".###.", "#....", "#....", "####.", "#...#", "#...#", ".###."],  # 6
    ["#####", "....#", "...#.", "..#..", "..#..", "..#..", "..#.."],  # 7
    [".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###."],  # 8
    [".###.", "#...#", "#...#", ".####", "....#", "....#", ".###."],  # 9
    [".....", ".....", "#....", ".....", "#....", ".....", "....."],  # colon (1px wide)
    [".....", "....#", "....#", "...#.", "#.#..", ".#...", "....."],  # tick
]

# ---- icons: 9x9 cells ----------------------------------------------------------------------
ICONS = [
    [  # clock
        "..KKKKK..",
        ".KWWWWWK.",
        "KWWWRWWWK",
        "KWWWRWWWK",
        "KWWWRRWWK",
        "KWWWWWWWK",
        "KWWWWWWWK",
        ".KGGGGGK.",
        "..KKKKK..",
    ],
    [  # tasks: clipboard
        "...KKK...",
        ".KKgggKK.",
        ".KWWWWWK.",
        ".KEWgggK.",
        ".KWWWWWK.",
        ".KEWgggK.",
        ".KWWWWWK.",
        ".KGGGGGK.",
        ".KKKKKKK.",
    ],
    [  # players alive
        "..KKKKK..",
        ".KNNNNNK.",
        ".KSKSKSK.",
        ".KSSSSSK.",
        "..KKKKK..",
        ".KBBBBBK.",
        "KBBBBBBBK",
        "KbbbbbbbK",
        "KKKKKKKKK",
    ],
    [  # kill: dagger
        "......GWW",
        ".....GWWW",
        "....GWWW.",
        "...GWWW..",
        "Y.GWWW...",
        ".YGWW....",
        "..YY.....",
        ".NNYY....",
        "NN..Y....",
    ],
    [  # sabotage: lightning bolt
        "....KKKK.",
        "...KYYK..",
        "..KYYK...",
        ".KYYKKKK.",
        ".KYYYYYK.",
        ".KKKKYyK.",
        "...KYyK..",
        "..KYyK...",
        "..KKK....",
    ],
    [  # ghost
        "..KKKKK..",
        ".KWWWWWK.",
        "KWWWWWWWK",
        "KWKWWWKWK",
        "KWKWWWKWK",
        "KWWWWWWWK",
        "KGGGGGGGK",
        "KGKGKGKGK",
        ".K.K.K.K.",
    ],
    [  # locked
        "..KKKKK..",
        ".KGKKKGK.",
        ".KGK.KGK.",
        "KKKKKKKKK",
        "KYYYYYYYK",
        "KYYYKYYYK",
        "KYYYKYYYK",
        "KyyyyyyyK",
        "KKKKKKKKK",
    ],
]

# ---- progress bar: 32x5 cells, one per fill level (0..30) ---------------------------------
BAR_INNER = 30


def bar(level):
    edge = "L" * (BAR_INNER + 2)
    top = "L" + "F" * level + "D" * (BAR_INNER - level) + "L"
    low = "L" + "f" * level + "D" * (BAR_INNER - level) + "L"
    return [edge, top, top, low, edge]


# ---- background panel: 128x13 cells; the plugin tiles these to any width ------------------
PANEL_W = 128
PANEL_H = 13


def panel_cell(columns):
    """columns: list of 13-character strings, one per pixel column from the left."""
    rows = []
    for y in range(PANEL_H):
        row = "".join(col[y] for col in columns)
        rows.append(row + "." * (PANEL_W - len(row)))
    return rows


FULL = "P" * PANEL_H
CAP_OUTER = ".." + "P" * (PANEL_H - 4) + ".."
CAP_INNER = "." + "P" * (PANEL_H - 2) + "."
PANEL = [
    panel_cell([CAP_OUTER, CAP_INNER, FULL]),          # left cap
    panel_cell([FULL, CAP_INNER, CAP_OUTER]),          # right cap
] + [panel_cell([FULL] * width) for width in (1, 2, 4, 8, 16, 32, 64, 128)]


# ---- menus: drawn with shapes rather than character grids --------------------------------
ITEMS_OUT = os.path.join(OUT, "..", "items")


class Canvas:
    def __init__(self, width, height, fill=(0, 0, 0, 0)):
        self.width, self.height = width, height
        self.pixels = [[fill] * width for _ in range(height)]

    def px(self, x, y, color):
        if 0 <= x < self.width and 0 <= y < self.height:
            self.pixels[y][x] = color

    def rect(self, x, y, w, h, color):
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                self.px(xx, yy, color)

    def frame(self, x, y, w, h, color):
        self.rect(x, y, w, 1, color)
        self.rect(x, y + h - 1, w, 1, color)
        self.rect(x, y, 1, h, color)
        self.rect(x + w - 1, y, 1, h, color)

    def dots(self, points, color):
        for x, y in points:
            self.px(x, y, color)

    def save(self, path):
        raw = bytearray()
        for row in self.pixels:
            raw.append(0)
            for color in row:
                raw.extend(color)

        def chunk(kind, data):
            body = kind + data
            return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body) & 0xFFFFFFFF)

        with open(path, "wb") as handle:
            handle.write(PNG_SIGNATURE + chunk(b"IHDR", struct.pack(">IIBBBBB", self.width, self.height, 8, 6, 0, 0, 0))
                         + chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b""))
        print(f"{os.path.basename(path)}: {self.width}x{self.height}")


GUI_BG = (22, 24, 38, 255)
GUI_EDGE = (70, 74, 104, 255)
GUI_HEADER = (32, 35, 58, 255)
GUI_LINE = (52, 56, 84, 255)
GUI_LABEL = (96, 100, 126, 255)
WELL_FILL = (13, 14, 23, 255)
WELL_EDGE = (50, 54, 78, 255)


def menu_background(rows):
    """A chest screen with this many rows is 176 wide and 114 + 18 * rows high."""
    height = 114 + rows * 18
    c = Canvas(176, height, GUI_BG)
    c.rect(1, 1, 174, 15, GUI_HEADER)
    c.rect(1, 16, 174, 1, GUI_LINE)
    c.frame(0, 0, 176, height, GUI_EDGE)
    # Strip behind the game's own "Inventory" label, which is always drawn in dark grey.
    c.rect(7, height - 97, 162, 12, GUI_LABEL)
    # The player's own inventory: three rows and the hotbar.
    for row in range(4):
        top = height - 84 + row * 18 + (4 if row == 3 else 0)
        for col in range(9):
            c.rect(7 + col * 18, top, 18, 18, WELL_FILL)
            c.frame(7 + col * 18, top, 18, 18, WELL_EDGE)
    return c


def plates():
    """Row backgrounds the plugin lays under menu entries. White, so the text colour tints them."""
    c = Canvas(162, 72)
    fill, edge = (255, 255, 255, 20), (255, 255, 255, 66)
    for top, width in ((0, 162), (18, 72), (54, 54)):   # full row, half-row card, third-of-a-row card
        c.rect(1, top + 1, width - 2, 16, fill)
        c.rect(1, top, width - 2, 1, edge)
        c.rect(1, top + 17, width - 2, 1, edge)
        c.rect(0, top + 1, 1, 16, edge)
        c.rect(width - 1, top + 1, 1, 16, edge)
    c.rect(1, 37, 16, 16, (0, 0, 0, 90))            # single slot well
    c.frame(0, 36, 18, 18, (255, 255, 255, 66))
    return c


def item_tablet():
    c = Canvas(16, 16)
    body, rim, screen, glow = (58, 62, 84, 255), (24, 24, 34, 255), (24, 58, 92, 255), (86, 196, 255, 255)
    c.rect(2, 1, 12, 14, body)
    c.frame(2, 1, 12, 14, rim)
    c.dots([(2, 1), (13, 1), (2, 14), (13, 14)], (0, 0, 0, 0))
    c.rect(4, 3, 8, 9, screen)
    for y, length in ((4, 5), (6, 6), (8, 4), (10, 6)):
        c.px(5, y, (96, 222, 116, 255))
        c.rect(7, y, length - 2, 1, glow)
    c.rect(7, 13, 2, 1, (236, 72, 72, 255))
    return c


def item_box_done():
    c = Canvas(16, 16)
    c.rect(3, 3, 10, 10, (64, 176, 92, 255))
    c.frame(2, 2, 12, 12, (150, 240, 168, 255))
    c.dots([(5, 8), (6, 9), (7, 10), (8, 9), (9, 8), (10, 7), (11, 6), (5, 9), (6, 10), (8, 8), (9, 7), (10, 6), (11, 5)],
           (255, 255, 255, 255))
    c.dots([(2, 2), (13, 2), (2, 13), (13, 13)], (0, 0, 0, 0))
    return c


def item_clipboard():
    c = Canvas(16, 16)
    c.rect(3, 2, 10, 13, (232, 234, 242, 255))
    c.frame(3, 2, 10, 13, (24, 24, 34, 255))
    c.rect(6, 1, 4, 3, (126, 132, 150, 255))
    for y in (6, 9, 12):
        c.px(5, y, (64, 176, 92, 255))
        c.rect(7, y, 4, 1, (126, 132, 150, 255))
    return c


def item_skip():
    c = Canvas(16, 16)
    white, shade = (236, 238, 246, 255), (150, 156, 180, 255)
    for offset in (2, 8):                             # two chevrons: ">>"
        for i in range(5):
            c.rect(offset + i, 3 + i, 2, 1, white)
            c.rect(offset + i, 12 - i, 2, 1, shade if i < 4 else white)
    return c


def main():
    os.makedirs(OUT, exist_ok=True)
    os.makedirs(ITEMS_OUT, exist_ok=True)
    menu_background(6).save(os.path.join(OUT, "gui_6.png"))
    menu_background(4).save(os.path.join(OUT, "gui_4.png"))
    plates().save(os.path.join(OUT, "plates.png"))
    item_tablet().save(os.path.join(ITEMS_OUT, "tablet.png"))
    item_box_done().save(os.path.join(ITEMS_OUT, "box_done.png"))
    item_clipboard().save(os.path.join(ITEMS_OUT, "clipboard.png"))
    item_skip().save(os.path.join(ITEMS_OUT, "skip.png"))
    Canvas(16, 16).save(os.path.join(ITEMS_OUT, "blank.png"))
    write_png(os.path.join(OUT, "digits.png"), side_by_side(DIGITS))
    write_png(os.path.join(OUT, "icons.png"), side_by_side(ICONS))
    write_png(os.path.join(OUT, "bar.png"), stacked([bar(level) for level in range(BAR_INNER + 1)]))
    write_png(os.path.join(OUT, "panel.png"), stacked(PANEL))
    # Replaces the blue boss bar, which carries the HUD text, with nothing.
    write_png(os.path.join(OUT, "blank_bar.png"), ["." * 182] * 5)


if __name__ == "__main__":
    main()
