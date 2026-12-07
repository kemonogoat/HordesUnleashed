#!/usr/bin/env python3
"""Icono del mod (lista de mods): pixel art de 64x64 escalado x4.
Luna roja en una noche de cielo y nubes rojizas, praderas en llamas y siluetas negras de mobs.
Uso: python3 tools/icon.py  ->  src/main/resources/hordesunleashed_logo.png"""
import math, random, struct, zlib

W = H = 64
SCALE = 4
OUT = "src/main/resources/hordesunleashed_logo.png"
random.seed(7)
px = [[(0, 0, 0)] * W for _ in range(H)]


def hexc(h):
    return ((h >> 16) & 255, (h >> 8) & 255, h & 255)


def put(x, y, c):
    if 0 <= x < W and 0 <= y < H:
        px[y][x] = hexc(c) if isinstance(c, int) else c


def mix(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


# ---- cielo: bandas de negro morado a rojo oscuro (con tramado entre bandas)
bands = [0x0C0206, 0x160308, 0x22050B, 0x30070D, 0x420A0E, 0x560E10, 0x6C1612]
for y in range(46):
    f = y / 45 * (len(bands) - 1)
    i = int(f)
    t = f - i
    for x in range(W):
        c = bands[min(i + (1 if (t > 0.5 and (x + y) % 2 == 0) or t > 0.8 else 0), len(bands) - 1)]
        put(x, y, c)

# ---- estrellas tenues
for _ in range(22):
    x, y = random.randrange(W), random.randrange(22)
    put(x, y, 0x8A5A6A if random.random() < 0.7 else 0xD8A0B0)

# ---- luna roja con halo
mx, my, r = 44, 15, 9
for y in range(H):
    for x in range(W):
        d = math.hypot(x - mx + 0.5, y - my + 0.5)
        if r < d <= r + 2.5:
            put(x, y, mix(px[y][x], hexc(0x8A1410), 0.45 if d < r + 1.3 else 0.22))
        elif d <= r:
            c = 0xD42A1C
            if d > r - 1.2:
                c = 0xB01E16                       # borde
            if (x - mx) + (y - my) < -6 and d < r - 1:
                c = 0xF0583A                       # brillo arriba a la izquierda
            put(x, y, c)
for cx, cy, cr in [(47.5, 18.5, 2.2), (41, 12, 1.8), (46.5, 10.5, 1.4), (40.5, 19, 1.5)]:   # cráteres
    for y in range(int(cy - 3), int(cy + 4)):
        for x in range(int(cx - 3), int(cx + 4)):
            dd = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            if dd <= cr:
                put(x, y, 0xE04A30 if (x + 0.5 - cx) + (y + 0.5 - cy) > cr * 0.9 else 0x9A1A12)


# ---- nubes rojizas (pasan por delante de la luna)
def cloud(x0, y0, w, h, base, top):
    for y in range(y0, y0 + h):
        for x in range(x0, x0 + w):
            k = (x - x0) / max(1, w - 1)
            edge = abs(k - 0.5) * 2
            if y == y0 and (edge > 0.75 or (x % 5 == 0)):
                continue
            if y == y0 + h - 1 and edge > 0.85:
                continue
            put(x, y, top if y == y0 or (y == y0 + 1 and x % 3 == 0) else base)


cloud(1, 17, 24, 4, 0x5A1212, 0x8E2A1C)
cloud(34, 21, 28, 4, 0x641414, 0xA03420)
cloud(12, 29, 20, 3, 0x6E1814, 0xA43822)
cloud(48, 32, 16, 3, 0x761A14, 0xB04026)

# ---- colinas y pradera
def ground_y(x):
    return int(45 + 2.2 * math.sin(x / 9.0) + 1.3 * math.sin(x / 4.0 + 1))


for x in range(W):
    g = ground_y(x)
    for y in range(g, H):
        if y == g:
            c = 0x4A160C
        elif y < g + 3:
            c = 0x2A0C08
        else:
            c = 0x140604
        put(x, y, c)

# ---- llamas a lo largo de la pradera
flames = [3, 9, 15, 19, 27, 31, 38, 43, 47, 53, 58, 62]
for fx in flames:
    hgt = random.randint(4, 9)
    g = ground_y(fx)
    for dy in range(hgt):
        y = g - dy
        half = max(0, int((hgt - dy) / hgt * 2.2))
        for x in range(fx - half, fx + half + 1):
            core = abs(x - fx) <= max(0, half - 1) and dy < hgt * 0.6
            c = 0xFFD23C if core and dy < hgt * 0.35 else 0xFF8A1E if core else 0xD8361A
            put(x, y, c)
    for _ in range(3):   # chispas
        put(fx + random.randint(-2, 2), g - hgt - random.randint(1, 5), 0xFFB040)
# brillo del fuego en el suelo
for x in range(W):
    g = ground_y(x)
    for y in range(g + 1, min(H, g + 4)):
        if any(abs(x - f) <= 2 for f in flames):
            put(x, y, mix(px[y][x], hexc(0xA0300C), 0.5))

# ---- loma cercana (negra) con las siluetas de los mobs recortadas contra el fuego
K = 0x050203


def near_y(x):
    return int(56 + 1.6 * math.sin(x / 7.0 + 2) + 0.8 * math.sin(x / 3.0))


for x in range(W):
    for y in range(near_y(x), H):
        put(x, y, K if y > near_y(x) else 0x1A0806)


def shape(x0, rows):
    w = len(rows[0])
    base = min(near_y(x) for x in range(x0, x0 + w)) + 1
    h = len(rows)
    for j, row in enumerate(rows):
        for i, ch in enumerate(row):
            if ch == "#":
                put(x0 + i, base - h + j, K)
            elif ch == "r":
                put(x0 + i, base - h + j, 0xFF2A1A)
            elif ch == "p":
                put(x0 + i, base - h + j, 0xC040FF)
    return base - h


zombie = ["...###.....",
          "...###.....",
          "...###.....",
          "...########",
          "..#####....",
          "..#####....",
          "..#####....",
          "...###.....",
          "...#.#.....",
          "...#.#.....",
          "...#.#.....",
          "..##.##...."]
creeper = [".####.",
           ".#r#r.",
           ".####.",
           ".####.",
           "..##..",
           "..##..",
           "..##..",
           "..##..",
           "..##..",
           ".####.",
           "##..##"]
skeleton = ["..##.....#",
            "..##....#.",
            "..##...#..",
            ".######.#.",
            ".#.##.#..#",
            ".#.##....#",
            "...##.....",
            "...##.....",
            "..#..#....",
            "..#..#....",
            "..#..#....",
            ".##..##..."]
spider = ["....####....",
          "#..#r##r#..#",
          ".#.######.#.",
          "..########..",
          ".#.#....#.#.",
          "#..#....#..#",
          "#..#....#..#"]
enderman = [".###.",
            ".p#p.",
            ".###.",
            "#####",
            "#.#.#",
            "#.#.#",
            "#.#.#",
            "..#..",
            ".#.#.",
            ".#.#.",
            ".#.#.",
            ".#.#.",
            ".#.#.",
            ".#.#.",
            "##.##"]
for x0, rows in [(1, zombie), (13, enderman), (21, creeper), (29, spider), (42, skeleton), (53, zombie)]:
    shape(x0, rows)


# ---- PNG
def png(path):
    raw = b""
    for y in range(H * SCALE):
        raw += b"\x00" + b"".join(bytes(px[y // SCALE][x // SCALE]) for x in range(W * SCALE))

    def chunk(t, d):
        c = struct.pack(">I", len(d)) + t + d
        return c + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)

    data = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", W * SCALE, H * SCALE, 8, 2, 0, 0, 0))
    data += chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")
    open(path, "wb").write(data)


png(OUT)
print("icono:", OUT)
