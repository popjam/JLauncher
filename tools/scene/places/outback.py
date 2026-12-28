import math
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent.parent))
from pixels import DIRT, IRON, LEAF, STONE, WOOD, Canvas, mix, ramp
from scene import Scene, main

s = Scene('Outback')
s.clock = dict(paper='#FFF2D0', ink='#5A1C24', nightPaper='#1C1428', nightInk='#FFE0B0', datePaper='#8C2C2C', dateInk='#FFF2D0')
s.sky = (157, 24)
g = s.back
MESA = ['#2C1428', '#4C1E30', '#782C34', '#A84434', '#C86040']
GUM = ['#1C3430', '#2C5044', '#4C7450', '#7C9C5C', '#B4C87C']
TRUNK = ['#5C4850', '#8C7470', '#BCA898', '#E4D8C4', '#FFF8E8']
SPINIFEX = ['#4C3C20', '#8C7430', '#C8A848', '#F0DC80']

for x in range(240):
    low = int(9 + 5 * math.sin(x / 21) + 3 * math.sin(x / 8 + 1))
    high = 22 + int(10 * max(0, min(1, (x - 128) / 8, (206 - x) / 8))) if 120 < x < 212 else 0
    for y in range(124 - max(low, high), 126):
        shade = .75 - (y - 100) / 40 - (.14 if (x // 3 + y // 4) % 4 == 0 else 0) - (.2 if y % 7 == 0 and high > low else 0)
        g.dot(x, y, ramp(MESA, shade, x, y, .5))
for x in range(240):
    for y in range(124 + int(math.sin(x / 23)), 136):
        g.dot(x, y, ramp(DIRT, .92 - (y - 124) * .06 - (.18 if (x * 7 + y * 13 + (x // 6) * (y // 2)) % 29 < 2 else 0), x, y, .6))

g.pole(20, 48, 5, 77, WOOD)
g.pole(86, 48, 5, 77, WOOD)
for i in range(62):
    g.rect(25 + i, 118 - int(i * .72), 2, 2, WOOD[2])
for y in range(12, 68):
    for x in range(8, 104):
        rust = (x * 3 + y * 7 + (x // 7) * (y // 5)) % 31 < 3 and (y > 58 or x > 95 or x < 14)
        g.dot(x, y, '#A85830' if rust else ramp(IRON, .62 + .26 * math.sin(x * math.pi / 2) - (y - 12) / 260, x, y, .2))
g.rect(8, 12, 96, 1, IRON[4])
g.rect(8, 67, 96, 1, IRON[0])
g.rect(15, 19, 82, 30, IRON[0])
g.rect(16, 20, 80, 28, s.clock['paper'])
g.rect(15, 50, 82, 14, '#5C1C24')
g.rect(16, 51, 80, 12, s.clock['datePaper'])
for x in (11, 100):
    for y in (15, 64):
        g.dot(x, y, IRON[0])
        g.dot(x - 1, y - 1, IRON[4])


def trunk_middle(y):
    return 221 + 7 * math.sin(y / 26) - 3


for y in range(22, 126):
    c, w = trunk_middle(y), 5 + max(0, (y - 108) / 4)
    for x in range(200, 240):
        if abs(x - c) <= w:
            shade = .98 - (x - c + w) / (2 * w) * .6 - (.3 if (x * 5 + y * 3 + (y // 9) * 7) % 23 < 3 else 0)
            g.dot(x, y, ramp(TRUNK, shade, x, y, .4))
for i in range(26):
    for k in range(3):
        g.dot(220 - i, 44 - int(i * .8) + k, TRUNK[4 - k])
g.blobs([(200, 17, 18, 9), (222, 12, 20, 11), (236, 28, 12, 9), (187, 26, 11, 6), (210, 28, 12, 6)], GUM, 21)

MILL = 128
for i in range(60):
    o = i * 8 // 60
    g.dot(MILL - 2 - o, 64 + i, IRON[2])
    g.dot(MILL + 2 + o, 64 + i, IRON[1])
    if i % 12 == 0:
        g.rect(MILL - 2 - o, 64 + i, 5 + 2 * o, 1, IRON[1])
    g.dot(int(MILL - 2 - o + (i % 12) / 12 * (4 + 2 * o)), 64 + i, IRON[0])
for a in range(12):
    t = a / 12 * 2 * math.pi + .13
    for r in range(4, 14):
        for q in (-1, 0, 1):
            if abs(q) <= r / 8:
                g.dot(round(MILL + r * math.cos(t) - q * math.sin(t)), round(60 + r * math.sin(t) + q * math.cos(t)),
                      IRON[4 if a < 7 else 3] if r > 5 else IRON[1])
g.disc(MILL, 60, 2.2, '#C04A34')


def spinifex(c, x, top=124):
    for a in range(-6, 7):
        h = 7 - abs(a) // 2
        for j in range(h):
            c.dot(int(x + a * .5 + a * j * .09), top - j, SPINIFEX[min(3, j // 2 + (a < 0))])


for x in (6, 100, 164, 234):
    spinifex(g, x)

SX = 166
for a in (SX, SX + 44):
    g.pole(a, 82, 3, 43, WOOD)
g.rect(SX + 3, 85, 41, 21, lambda x, y: ramp(['#1C1018', '#2C1820', '#442A22'], .2 + (y - 85) / 26, x, y))
for i in range(50):
    c = ['#F8E8C8', '#D8682C'][(i // 5) % 2]
    for j in range(9):
        g.dot(SX - 1 + i, 76 + j + (1 if i % 5 in (0, 4) and j == 8 else 0), mix(c, '#000000', .03 + j * .05))
g.rect(SX - 1, 75, 50, 1, '#FFFFFF')
g.planks(SX + 1, 108, 45, 17, board=6, light=.6, seed=7)
g.rect(SX - 1, 106, 49, 3, WOOD[4])
g.rect(SX - 1, 106, 49, 1, WOOD[5])


def wire(t):
    return 104 + 62 * t, 68 + 10 * t + 9 * math.sin(math.pi * t)


for i in range(150):
    x, y = wire(i / 149)
    g.dot(round(x), round(y), '#B8A888')
s.bulbs = [(round(x), round(y) + 3) for x, y in (wire((i + .5) / 8) for i in range(8))]

FRUIT = [('#F0A030', '#FFD868'), ('#D84838', '#FF9478'), ('#8CB840', '#D0E878')]
PILE = [(x, y) for y, xs in ((113, (2, 5, 8, 11)), (110, (3.5, 6.5, 9.5)), (107, (5, 8)), (104, (6.5,))) for x in xs]


def crates(count):
    c = Canvas()
    for b in range(3):
        x = 167 + b * 16
        for i in range(10):
            if i * 3 + (2 - b) < count:
                px, py = PILE[i]
                c.disc(x + px, py, 2.4, mix(FRUIT[b][0], '#2C1010', .45))
                c.disc(x + px - .5, py - .5, 1.5, FRUIT[b][0])
                c.dot(int(x + px) - 1, py - 1, FRUIT[b][1])
        c.rect(x, 115, 14, 10, WOOD[1])
        for y in (115, 119, 123):
            c.rect(x, y, 14, 2, WOOD[4])
            c.rect(x, y, 14, 1, WOOD[5])
        c.rect(x, 115, 1, 10, WOOD[5])
        c.rect(x + 13, 115, 1, 10, WOOD[2])
    return c


s.money = [crates(k) for k in (30, 23, 17, 11, 5, 0)]


def trough(level):
    c = Canvas()
    x0, y0 = 116, 111
    c.rect(x0, y0, 30, 14, lambda x, y: ramp(IRON, .5 + .24 * math.sin(x * math.pi / 2.5) - (y - y0) / 40, x, y, .2))
    c.rect(x0 - 1, y0 - 1, 32, 2, IRON[4])
    inside = ['#3A1E20', '#5C3428', '#7C4C30']
    c.rect(x0 + 1, y0 - 1, 28, 4, lambda x, y: ramp(inside, .2 + (y - y0 + 1) / 5, x, y))
    if level == 3:
        c.rect(x0 + 1, y0 - 1, 28, 4, '#3C9CC0')
        c.rect(x0 + 4, y0 - 1, 8, 1, '#C8F4FF')
        c.rect(x0 + 18, y0 + 1, 6, 1, '#8CDCF0')
    elif level == 2:
        c.rect(x0 + 1, y0 + 1, 28, 2, '#3C9CC0')
        c.rect(x0 + 8, y0 + 1, 7, 1, '#8CDCF0')
    elif level == 1:
        c.rect(x0 + 7, y0 + 2, 13, 1, '#3C7C94')
    else:
        for x in (x0 + 5, x0 + 11, x0 + 19, x0 + 24):
            c.rect(x, y0, 1, 2, '#1C1018')
            c.dot(x + 1, y0 + 2, '#1C1018')
    c.rect(x0 - 1, y0 + 3, 32, 1, IRON[4] if level else IRON[3])
    return c


s.screen = [trough(k) for k in (3, 2, 1, 0)]

s.open = Canvas()
s.open.rect(SX + 3, 85, 41, 4, lambda x, y: [IRON[3], IRON[2], IRON[1]][y % 3])
for i, x in enumerate((172, 180, 196, 204)):
    s.open.rect(x + 2, 89, 1, 3 + i % 2 * 2, '#D8C89C')
    y = 92 + i % 2 * 2
    s.open.rect(x, y, 5, 7, ['#E8A030', '#A8D0D8', '#C84838', '#8CB840'][i])
    s.open.rect(x, y, 5, 2, STONE[4])
    s.open.rect(x + 1, y + 3, 1, 3, '#FFF6DC')
s.open.rect(188, 89, 1, 4, '#D8C89C')
s.open.rect(185, 93, 7, 9, '#28303C')
s.open.rect(186, 94, 5, 7, '#FFD860')
s.open.rect(187, 95, 3, 4, '#FFF6C0')
s.closed = Canvas()
s.closed.rect(SX + 3, 85, 41, 21, lambda x, y: [IRON[3], IRON[2], IRON[1]][y % 3])
s.closed.rect(SX + 3, 104, 41, 2, IRON[0])
s.closed.padlock(SX + 23, 91)

CANVAS = ['#1C3430', '#2C584C', '#48806C', '#74A888', '#A8D0A8']
DOME = [(38, 125), (40, 114), (46, 106), (55, 102), (65, 103), (73, 109), (78, 117), (80, 125)]
g.poly(DOME, lambda x, y: ramp(CANVAS, .78 - (x - 38) / 90 - (y - 102) / 90 - (.14 if (x + y // 2) % 13 == 0 else 0), x, y, .4))
for a, b in zip(DOME, DOME[1:]):
    for i in range(20):
        g.dot(round(a[0] + (b[0] - a[0]) * i / 19), round(a[1] + (b[1] - a[1]) * i / 19), CANVAS[4] if a[0] < 60 else CANVAS[1])
g.rect(34, 123, 3, 2, WOOD[2])
g.rect(82, 123, 3, 2, WOOD[2])
for i in range(5):
    g.dot(39 - i, 118 + i, '#D8C89C')
    g.dot(79 + i, 119 + i, '#D8C89C')


def doorway(colors, shade):
    c = Canvas()
    c.poly([(48, 125), (50, 114), (55, 109), (62, 109), (67, 114), (69, 125)], lambda x, y: ramp(colors, shade(x, y), x, y, .6))
    return c


s.awake = doorway(['#5A2814', '#B0601C', '#F0A83C', '#FFE490'], lambda x, y: 1 - math.hypot(x - 58, y - 117) / 17)
s.awake.rect(50, 121, 17, 4, lambda x, y: ['#C84838', '#E87848'][(x // 3) % 2])
s.awake.rect(50, 119, 6, 3, '#F8F0E8')
s.awake.poly([(48, 125), (50, 114), (55, 109), (52, 125)], CANVAS[3])
s.asleep = doorway(CANVAS, lambda x, y: .5 - (x - 58) / 40 - (.16 if (y + abs(x - 58) // 2) % 7 == 0 else 0))
for y in range(110, 125):
    s.asleep.dot(58, y, '#D8C89C' if y % 2 else CANVAS[0])
s.asleep.rect(58, 120, 2, 2, STONE[4])
s.z = (68, 96)

s.work = Canvas()
s.work.rect(101, 116, 15, 9, '#A82C28')
s.work.rect(101, 116, 15, 2, '#E8604C')
s.work.rect(101, 123, 15, 2, '#6C1C20')
s.work.rect(107, 119, 3, 2, '#FFD860')
s.work.rect(104, 112, 9, 1, STONE[4])
s.work.rect(104, 113, 1, 3, STONE[3])
s.work.rect(112, 113, 1, 3, STONE[3])
for k in range(8):
    s.work.rect(98 - k // 3, 123 - k, 2, 1, STONE[4])
s.work.rect(94, 113, 2, 3, STONE[3])
s.work.rect(98, 113, 2, 3, STONE[3])
s.work.rect(95, 115, 4, 2, STONE[3])
s.workAt = 90

s.music = Canvas()
s.music.planks(150, 115, 13, 10, board=5, light=.66, seed=5)
s.music.rect(148, 103, 17, 12, '#C87838')
s.music.rect(148, 103, 17, 1, '#F0B060')
s.music.rect(148, 114, 17, 1, '#6C3418')
s.music.disc(153, 109, 3.4, '#2C1820')
s.music.disc(153, 109, 1.6, '#8890A8')
s.music.rect(158, 105, 5, 3, '#FFE9A0')
s.music.rect(158, 110, 2, 2, '#F8E8E0')
s.music.rect(161, 110, 2, 2, '#F8E8E0')
for k in range(10):
    s.music.dot(163 + k // 5, 102 - k, '#C8D0E0')
for x, y, c in ((148, 101, '#FFD860'), (140, 97, '#7FE0E8'), (155, 95, '#F080A0')):
    s.music.note(x, y, c)

s.alarm = Canvas()
s.alarm.rows(80, 1, ['....kkk.....', '...wwwwk....', '...kkwkwyyy.', '...wwwwwoo..', '..bbwwwww...', '.bBbbwwww...', '.bbBbbww....', 'bbbbbww.....', 'bb..y.y.....'],
             dict(k='#4C3428', w='#F8F0E0', y='#E8A030', o='#A8661C', b='#7C5438', B='#60B0D8'), outline='#1C1018')
lift = 11 - max(y for _, y in s.alarm.p)
s.alarm.p = {(x, y + lift): c for (x, y), c in s.alarm.p.items()}
for x, y, h in ((96, 2, 3), (99, 4, 2), (97, 8, 1), (100, 8, 1)):
    s.alarm.rect(x, y, 1, h, '#FFF6C0')

s.candle = (84, 124)

BILBY = dict(a='#8C90A8', b='#B8BCCC', w='#F8F4EC', p='#E8909C', e='#1C1430', k='#2C2838', t='#8C5C30')
s.creature = dict(work=Canvas(), nap=Canvas(), sad=Canvas())
s.creature['work'].rows(1, 1, ['.......ap.ap..', '.......ap.ap..', '.tttt..apap...', '.tttt..aaaaa..', '..aaaaaaaaeaa.', '.aabbbbaaaaaap', 'w.abbbbbwwww..', 'kkkaabbwww....', '...aa...aa....'],
                          BILBY, outline='#0A0A10')
s.creature['nap'].rows(1, 1, ['..............', '....aaaaa.....', '..aabbbbbaa...', '.abbbbbbbaapa.', 'wabbbbbaappaa.', 'wkabbbaaaekaa.', '.kkaaawwwwwaap'], BILBY, outline='#0A0A10')
s.creature['sad'].rows(1, 1, ['......aaaa....', '....apaaaaa...', '..apppaaaaaa..', '.app..aaaeka..', 'ap....aaaaaaa.', '....abbbbwwaap', '...abbbbww....', 'w.aabbbwww....', 'kkkaa..aa.....'],
                         BILBY, outline='#0A0A10')
s.gift = Canvas()
s.gift.rows(0, 0, ['...cc...', '.ccwccb.', 'cwwcgcbb', 'ccgccpbb', 'bcccppcb', '.bgccbb.', '..bbbb..'], dict(c='#8CE8E0', w='#FFFFFF', g='#A0F080', p='#F090C0', b='#3C88B0'))

s.special = Canvas()


def garland(x0, y0, x1, y1, drop):
    for i in range(x1 - x0 + 1):
        t = i / (x1 - x0)
        s.special.dot(x0 + i, round(y0 + (y1 - y0) * t + drop * math.sin(math.pi * t)), '#F0E8D8')
    for n, x in enumerate(range(x0 + 5, x1 - 3, 9)):
        t = (x - x0) / (x1 - x0)
        y = round(y0 + (y1 - y0) * t + drop * math.sin(math.pi * t)) + 1
        for k in range(4):
            s.special.rect(x - 2 + k // 2, y + k, 5 - k // 2 * 2, 1, ['#FFD860', '#58B898', '#F080A0', '#7FE0E8'][n % 4])


garland(104, 40, 200, 34, 5)
garland(166, 86, 213, 86, 3)

s.lights = [(58, 117, 40, '#FFB058', 'home'), (188, 97, 40, '#FFC858', 'lock'), (56, 40, 46, '#FFD8A0')]

if __name__ == '__main__':
    main(s)
