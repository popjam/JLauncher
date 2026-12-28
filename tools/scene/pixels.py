import math
import random

BAYER = [[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]

LEAF = ['#0E2A26', '#17443A', '#21684A', '#3C8F4E', '#74B84E', '#B6DC66']
PINE = ['#081A20', '#0E2A30', '#164440', '#22604C', '#3C8456']
BARK = ['#24141A', '#402420', '#643A28', '#8A5632', '#B47C44', '#DCA85C']
WOOD = ['#2C1820', '#4C2C24', '#74452C', '#9C6636', '#C68E4A', '#ECC070']
STONE = ['#1C1E2C', '#343A4C', '#545E70', '#808C98', '#B4BEC0']
IRON = ['#3C4450', '#5C6874', '#8C9CA4', '#B8C8C8', '#E4F0E8']
DIRT = ['#3A1A1C', '#642A20', '#963E24', '#C45C2C', '#E88844']
SOIL = ['#2A1A1C', '#442A22', '#64402C', '#885C38', '#A87C4A']
GRASS = ['#0E2A2A', '#184A38', '#2A7044', '#56A04A', '#9CCC58']
BRICK = ['#2A1420', '#4C2028', '#743030', '#984438', '#BC6444']
WARM = ['#6C3418', '#B8682C', '#F0A848', '#FFDC88']
FIRE = ['#A82820', '#E85020', '#FF9430', '#FFD050', '#FFF6C0']
GLASS = ['#101420', '#1A2234', '#283450']


def rgb(c):
    return tuple(int(c[i:i + 2], 16) for i in (1, 3, 5)) if isinstance(c, str) else tuple(c)


def mix(a, b, t):
    return tuple(round(p + (q - p) * t) for p, q in zip(rgb(a), rgb(b)))


def ramp(colors, v, x=0, y=0, dither=.5):
    v = max(0, min(.999, v)) * len(colors)
    i, f = int(v), v % 1
    if dither and f > 1 - dither / 2 and i + 1 < len(colors) and (f - (1 - dither / 2)) / (dither / 2) * 16 > BAYER[y % 4][x % 4]:
        i += 1
    return colors[min(i, len(colors) - 1)]


class Canvas:
    def __init__(self, w=240, h=136):
        self.w, self.h, self.p = w, h, {}

    def dot(self, x, y, c):
        if c is not None and 0 <= x < self.w and 0 <= y < self.h:
            self.p[int(x), int(y)] = rgb(c)

    def clear(self, x, y):
        self.p.pop((x, y), None)

    def rect(self, x, y, w, h, c):
        for j in range(int(h)):
            for i in range(int(w)):
                self.dot(x + i, y + j, c(x + i, y + j) if callable(c) else c)

    def disc(self, cx, cy, r, c):
        for y in range(int(cy - r) - 1, int(cy + r) + 2):
            for x in range(int(cx - r) - 1, int(cx + r) + 2):
                if (x - cx) ** 2 + (y - cy) ** 2 <= r * r + .3:
                    self.dot(x, y, c(x, y) if callable(c) else c)

    def poly(self, pts, c):
        ys = [p[1] for p in pts]
        for y in range(int(min(ys)), int(max(ys)) + 1):
            xs = sorted(a + (y + .5 - b) / (e - b) * (d - a) for (a, b), (d, e) in zip(pts, pts[1:] + pts[:1])
                        if b <= y + .5 < e or e <= y + .5 < b)
            for q in range(0, len(xs) - 1, 2):
                for x in range(round(xs[q]), round(xs[q + 1])):
                    self.dot(x, y, c(x, y) if callable(c) else c)

    def rows(self, x, y, rows, colors, flip=False, outline=None):
        width = max(map(len, rows))
        cells = {}
        for j, row in enumerate(rows):
            row = row.ljust(width, '.')
            for i, q in enumerate(row[::-1] if flip else row):
                if q != '.':
                    cells[x + i, y + j] = colors[q]
        if outline:
            for i, j in cells:
                for a, b in ((-1, 0), (1, 0), (0, -1)):
                    if (i + a, j + b) not in cells:
                        self.dot(i + a, j + b, outline)
        for (i, j), c in cells.items():
            self.dot(i, j, c)

    def over(self, other, dx=0, dy=0):
        for (x, y), c in other.p.items():
            self.dot(x + dx, y + dy, c)

    def blob(self, cx, cy, rx, ry, colors=LEAF, seed=1, rough=.16):
        r = random.Random(seed)
        for y in range(int(cy - ry) - 2, int(cy + ry) + 3):
            for x in range(int(cx - rx) - 2, int(cx + rx) + 3):
                dx, dy = (x - cx) / rx, (y - cy) / ry
                if dx * dx + dy * dy + r.random() * rough * 2 < 1.06:
                    v = .52 - dx * .26 - dy * .42 + (.1 if (x * 3 + y * 5 + (x // 3) * (y // 2)) % 7 < 2 else 0) - (.12 if (x + 2 * y + x // 4) % 9 == 0 else 0)
                    self.dot(x, y, ramp(colors, v, x, y))

    def blobs(self, spots, colors=LEAF, seed=3):
        for i, (x, y, a, b) in enumerate(spots):
            self.blob(x, y, a, b, colors, seed + i)

    def planks(self, x, y, w, h, colors=WOOD, board=6, light=.62, seed=2, edge=True):
        r = random.Random(seed)
        tone = [r.random() * .16 - .08 for _ in range(h // board + 2)]
        for j in range(h):
            for i in range(w):
                v = light + tone[j // board] - (.24 if j % board == board - 1 else 0) + (.12 if j % board == 0 else 0) - i / w * .12
                if (i * 7 + (j // board) * 31 + int(3 * math.sin(i / 6 + j))) % 23 < 3 and j % board not in (0, board - 1):
                    v -= .12
                self.dot(x + i, y + j, ramp(colors, v, i, j, .2))
        if edge:
            self.rect(x, y, w, 1, colors[-1])
            self.rect(x, y, 1, h, colors[-2])
            self.rect(x + w - 1, y, 1, h, colors[1])
            self.rect(x, y + h - 1, w, 1, colors[0])

    def pole(self, x, y, w, h, colors=BARK):
        for j in range(h):
            for i in range(w):
                self.dot(x + i, y + j, ramp(colors, .78 - i / w * .62 - (.14 if (j * 5 + i * 11 + (j // 4) * 3) % 13 < 2 else 0), i, j, .3))

    def bricks(self, x, y, w, h, colors=BRICK, seed=1):
        for j in range(h):
            for i in range(w):
                o = (j // 4) % 2 * 4
                gap = j % 4 == 3 or (i + o) % 8 == 7
                v = .62 - (.3 if gap else 0) + (((i + o) // 8 * 7 + (j // 4) * 13 + seed) % 5) * .045 - j / h * .12
                self.dot(x + i, y + j, ramp(colors, v, i, j, .25))
        self.rect(x, y, 1, h, colors[-1])
        self.rect(x + w - 1, y, 1, h, colors[0])

    def iron(self, x, y, w, h, colors=IRON):
        self.rect(x, y, w, h, lambda a, b: ramp(colors, .62 + .26 * math.sin(a * math.pi / 2) - (b - y) / h * .2, a, b, .2))
        self.rect(x, y, w, 1, colors[4])
        self.rect(x, y + h - 1, w, 1, colors[0])

    def window(self, x, y, w, h, lit=True, bars=True):
        self.rect(x - 2, y - 2, w + 4, h + 4, WOOD[1])
        self.rect(x - 2, y - 2, w + 4, 1, WOOD[4])
        for j in range(h):
            for i in range(w):
                v = .95 - j / h * .5 - abs(i - w / 2) / w * .4 if lit else .7 - (i + j) / (w + h) * .6
                self.dot(x + i, y + j, ramp(WARM if lit else GLASS, v, i, j, .6))
        if bars:
            self.rect(x + w // 2 - 1, y, 1, h, WOOD[1])
            self.rect(x, y + h // 2 - 1, w, 1, WOOD[1])

    def shutter(self, x, y, w, h):
        for j in range(h):
            self.rect(x, y + j, w, 1, [STONE[3], STONE[2], STONE[2], STONE[1]][j % 4])

    def padlock(self, cx, y):
        self.rect(cx - 2, y, 5, 1, STONE[4])
        self.rect(cx - 2, y + 1, 1, 4, STONE[4])
        self.rect(cx + 2, y + 1, 1, 4, STONE[4])
        self.rect(cx - 4, y + 5, 9, 8, '#FFD860')
        self.rect(cx - 4, y + 5, 9, 1, '#FFF6C0')
        self.rect(cx, y + 8, 1, 3, '#4C2C24')

    def turf(self, y=124, top=GRASS, soil=SOIL, seed=1):
        for x in range(self.w):
            t = y + int(1.4 * math.sin(x / 17 + seed))
            deep = 3 + int(1.6 * math.sin(x / 3.1) + 1.2 * math.sin(x / 1.7 + 2))
            for j in range(t, self.h):
                k = j - t
                if k < deep:
                    c = ramp(top, .9 - k * .2, x, j)
                else:
                    c = ramp(soil, .55 - k * .035 - (.2 if (x * 5 + j * 9 + (x // 5) * (j // 3)) % 17 < 2 else 0), x, j)
                self.dot(x, j, c)

    def tufts(self, y=124, colors=GRASS, count=40, seed=1):
        r = random.Random(seed)
        for _ in range(count):
            x, h = r.randrange(self.w), r.randrange(2, 5)
            for k in (-1, 0, 1):
                for j in range(h - abs(k)):
                    self.dot(x + k + (j // 2) * k, y - j, colors[min(len(colors) - 1, 2 + j - (k > 0))])

    def pines(self, trees, y=122, colors=PINE):
        for x, h in trees:
            for k in range(h):
                w = (1 + k / h * 13 * (h / 70)) * (.62 + .38 * ((k % 11) / 11))
                for q in range(int(-w), int(w) + 1):
                    self.dot(x + q, y - h + k, ramp(colors, .5 - q / w * .28 - (.18 if k % 11 > 8 else 0) + (.1 if (q + k) % 5 == 0 else 0), x + q, k))

    def flame(self, cx, y, h, w):
        for j in range(h):
            t = j / h
            wide = (1 - t) ** .8 * w * (1 + .22 * math.sin(j * 1.1))
            shift = 2.4 * math.sin(j / 4.2) * t
            for q in range(int(-wide), int(wide) + 1):
                self.dot(int(cx + q + shift), y - j, ramp(FIRE, 1 - abs(q) / (wide + .6) * .62 - t * .45, q + 99, j))

    def rope(self, x, y0, y1, colors=('#8A7850', '#D8C89C')):
        for y in range(y0, y1):
            self.dot(x, y, colors[y % 2])

    def note(self, x, y, c):
        self.rect(x + 3, y - 8, 1, 8, c)
        self.rect(x, y - 2, 4, 3, c)
        self.rect(x + 4, y - 8, 3, 2, c)
