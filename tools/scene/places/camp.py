import math
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent.parent))
from pixels import BARK, FIRE, GLASS, PINE, STONE, WOOD, Canvas, ramp
from scene import Scene, main

s = Scene('Camp')
s.clock = dict(paper='#F4DCA4', ink='#2A1626', nightPaper='#1C1830', nightInk='#FFE9A8', datePaper='#F4DCA4', dateInk='#2A1626')
s.sky = (206, 22)
g = s.back
FOREST = ['#0E2A30', '#164440', '#22604C', '#3C8456', '#5CA468']
g.pines([(112, 66), (146, 58), (230, 80), (200, 50)], 122, PINE)
g.pines([(4, 62), (30, 44), (130, 92), (166, 62), (240, 68), (96, 40), (222, 46)], 122, FOREST)
g.turf(124, ['#122A22', '#1E4A30', '#33703A', '#5A9A42', '#8CC050'], ['#1E1418', '#34201E', '#4C3026', '#6A4630', '#8A6440'], 2)
g.tufts(124, ['#122A22', '#1E4A30', '#33703A', '#5A9A42', '#8CC050'], 26, 6)

for x in (18, 88):
    g.pole(x, 8, 6, 117)
    for k, c in enumerate((WOOD[5], WOOD[4], WOOD[2])):
        g.rect(x - 1, 6 + k, 8, 1, c)
g.planks(8, 12, 96, 40, board=10, light=.68, seed=2)
g.planks(12, 49, 88, 17, board=17, light=.66, seed=9)
g.rect(15, 19, 82, 30, WOOD[1])
g.rect(16, 20, 80, 28, s.clock['paper'])
g.rect(15, 50, 82, 14, WOOD[1])
g.rect(16, 51, 80, 12, s.clock['datePaper'])
for x, y in ((11, 15), (100, 15), (11, 47), (100, 47)):
    g.dot(x, y, '#F4E0B0')
    g.dot(x + 1, y + 1, '#2C1820')

def wire(t):
    return 103 + 84 * t, 36 + 45 * t + 11 * math.sin(math.pi * t)


for i in range(200):
    x, y = wire(i / 199)
    g.dot(round(x), round(y), '#8A7850')
s.bulbs = [(round(x), round(y) + 3) for x, y in (wire((i + .5) / 8.4) for i in range(8))]

TENT = ['#4A2030', '#7C3040', '#B44C40', '#E47444', '#FCB060']


def canvas_cloth(x, y):
    v = .82 - (188 - x) / 80 if x < 188 else .36 - (x - 188) / 150
    return ramp(TENT, v - (.12 if (x + y) % 17 == 0 else 0), x, y, .4)


g.poly([(188, 82), (147, 125), (229, 125)], canvas_cloth)
for k in range(44):
    g.dot(188 - round(k * .95), 82 + k, TENT[4])
    g.dot(188 + round(k * .95), 82 + k, TENT[1])
g.rect(187, 76, 2, 7, BARK[5])
for side in (-1, 1):
    for k in range(14):
        g.dot(188 + side * (33 + k), 111 + k, '#D8C89C')
    g.rect(188 + side * 47 - 1, 121, 2, 4, WOOD[2])


def mouth(colors, shade):
    c = Canvas()
    c.poly([(188, 90), (172, 125), (204, 125)], lambda x, y: ramp(colors, shade(x, y), x, y, .7))
    return c


s.awake = mouth(['#5A2814', '#A85420', '#F0A03C', '#FFE08C'], lambda x, y: 1 - math.hypot(x - 188, y - 112) / 27)
s.awake.rect(178, 119, 20, 5, lambda x, y: ['#7C4A8C', '#9C68AC'][(x // 3) % 2])
s.awake.rect(178, 119, 20, 1, '#B080C0')
s.awake.rect(178, 117, 6, 4, '#F8F0E8')
s.awake.rect(191, 107, 5, 6, STONE[1])
s.awake.rect(192, 108, 3, 4, '#FFF6C0')
s.awake.rect(192, 107, 3, 1, STONE[3])
s.awake.rect(193, 100, 1, 7, STONE[1])
s.asleep = mouth(['#140C1C', '#241628', '#3C2430'], lambda x, y: 1 - math.hypot(x - 188, y - 122) / 30)
s.asleep.rect(178, 119, 20, 5, lambda x, y: ['#4C3058', '#60406C'][(x // 3) % 2])
s.asleep.rect(178, 117, 6, 3, '#A098B0')
s.z = (196, 92)

s.open = Canvas()
for side in (-1, 1):
    s.open.poly([(188, 88), (188 + side * 24, 125), (188 + side * 17, 125), (188 + side * 3, 94)], lambda x, y: ramp(TENT, .76 if x < 188 else .5, x, y, .4))
    s.open.rect(188 + side * 14 - 1, 112, 3, 2, TENT[4])
s.closed = mouth(TENT, lambda x, y: .56 - (x - 188) / 60 - (.14 if (y + abs(x - 188) // 2) % 11 == 0 else 0))
s.closed.poly([(188, 88), (170, 125), (174, 125), (188, 94)], TENT[4])
s.closed.poly([(188, 88), (206, 125), (202, 125), (188, 94)], TENT[1])
for y in range(92, 125):
    s.closed.dot(188, y, '#F4E0B0' if y % 2 else '#3A1E30')
    s.closed.dot(187 if y % 4 < 2 else 189, y, '#8C7450')
s.closed.padlock(188, 103)


def fire(level):
    c = Canvas()
    for x in range(114, 137):
        k = (x - 114) // 7
        c.rect(x, 120 - k, 1, 3, BARK[3])
        c.dot(x, 120 - k, BARK[4])
        c.rect(x, 117 + k, 1, 3, BARK[2])
        c.dot(x, 117 + k, BARK[4])
    if level == 0:
        for i, x in enumerate(range(117, 134, 2)):
            c.rect(x, 118 + i % 3, 2, 2, [FIRE[0], FIRE[1], '#5C3434'][i % 3])
        for k, (x, y) in enumerate(((123, 113), (124, 110), (123, 107), (125, 104), (126, 101))):
            c.rect(x, y, 2 - (k > 2), 2, ['#70707C', '#585866'][k % 2])
    else:
        high, wide = {3: (29, 10), 2: (20, 8), 1: (11, 6)}[level]
        c.flame(125, 119, high, wide)
        for x, y in ((119, 88), (132, 84), (127, 77), (117, 95))[:{3: 4, 2: 1, 1: 0}[level]]:
            c.dot(x, y, FIRE[3])
    for i, x in enumerate((111, 117, 123, 129, 135)):
        y = 121 if i in (0, 4) else 122
        c.rect(x, y, 6, 4, STONE[2 + i % 2])
        c.rect(x + 1, y - 1, 4, 1, STONE[4])
        c.rect(x, y + 3, 6, 1, STONE[1])
    return c


s.screen = [fire(k) for k in (3, 2, 1, 0)]

BERRY = ['#B8283C', '#D83C48', '#A02040']


def basket(count):
    c = Canvas()
    x = 42
    for k in range(20):
        d = k / 19 * math.pi
        px, py = x - 11 + 22 * k / 19, 112 - 14 * math.sin(d)
        c.rect(int(px), int(py), 2, 1, WOOD[4])
        c.rect(int(px), int(py) + 1, 2, 1, WOOD[2])
    if count == 0:
        c.rect(x - 11, 110, 23, 3, WOOD[0])
    for i in range(count):
        row = [0] * 6 + [1] * 5 + [2] * 4 + [3] * 2
        k = row[i]
        by = 110 - k * 3
        bx = round(x + (row[:i].count(k) - (row.count(k) - 1) / 2) * 3.6)
        c.disc(bx, by, 2.1, BERRY[i % 3])
        c.dot(bx - 1, by - 1, '#FFB0A8')
    for j in range(12):
        w = 12 - abs(j - 3) // 4 - (j > 9)
        for q in range(-w, w + 1):
            c.dot(x + q, 113 + j, ramp(WOOD, .75 - q / 30 - (.25 if (q + j * 2) % 4 == 0 else 0) - (.12 if j % 3 == 2 else 0), q + 50, j, .2))
    c.rect(x - 13, 112, 27, 2, WOOD[5])
    c.rect(x - 13, 114, 27, 1, WOOD[1])
    return c


s.money = [basket(k) for k in (17, 13, 9, 6, 2, 0)]


def stump(c, x, y, w):
    for i in range(w):
        for j in range(y, 125):
            c.dot(x + i, j, ramp(BARK, .72 - i / w * .5 - (.2 if (i * 3 + j // 4) % 5 == 0 else 0), i, j, .3))
    c.rect(x - 1, 123, 1, 2, BARK[2])
    c.rect(x + w, 123, 1, 2, BARK[1])
    c.rect(x, y - 2, w, 2, WOOD[5])
    c.rect(x + 3, y - 2, w - 6, 1, WOOD[3])


s.work = Canvas()
stump(s.work, 73, 115, 14)
for k in range(12):
    s.work.rect(78 + k * 2 // 3, 111 - k, 2, 1, WOOD[4] if k % 4 else WOOD[5])
s.work.poly([(74, 108), (81, 107), (82, 113), (75, 114)], STONE[3])
s.work.rect(75, 108, 1, 6, STONE[4])
for x, y in ((62, 121), (66, 117)):
    s.work.rect(x, y, 9, 4, BARK[3])
    s.work.rect(x, y, 9, 1, BARK[4])
    s.work.disc(x, y + 1.5, 2, WOOD[5])
    s.work.dot(x, y + 1, WOOD[3])
s.workAt = 62

s.music = Canvas()
stump(s.music, 97, 116, 13)
s.music.rect(95, 103, 17, 11, '#2C8078')
s.music.rect(95, 103, 17, 1, '#58B898')
s.music.rect(95, 113, 17, 1, '#1C5058')
s.music.disc(100, 108.5, 3.4, '#142830')
s.music.disc(100, 108.5, 1.6, '#8890A8')
s.music.rect(105, 105, 5, 3, '#FFE9A0')
s.music.rect(105, 110, 2, 2, '#E8604C')
s.music.rect(108, 110, 2, 2, '#E8604C')
for k in range(12):
    s.music.dot(110 + k // 4, 102 - k, '#C8D0E0')
for x, y, c in ((99, 97, '#FFD860'), (94, 87, '#7FE0E8'), (105, 81, '#F080A0')):
    s.music.note(x, y, c)

s.alarm = Canvas()
stump(s.alarm, 229, 118, 9)
red = ['#8C2430', '#C83C40', '#F07058']
for x in (229, 237):
    s.alarm.disc(x, 103, 2.4, '#FFD860')
    s.alarm.dot(x - 1, 102, '#FFF6C0')
s.alarm.rect(232, 101, 3, 2, STONE[4])
s.alarm.disc(233, 109, 5.6, red[1])
s.alarm.disc(233, 109, 4, '#FFF8E8')
s.alarm.rect(233, 106, 1, 4, '#2C1820')
s.alarm.rect(233, 109, 3, 1, '#2C1820')
s.alarm.rect(229, 114, 2, 2, red[0])
s.alarm.rect(236, 114, 2, 2, red[0])
for x, y in ((226, 99), (225, 103), (239, 99), (239, 96)):
    s.alarm.dot(x, y, '#FFF6C0')

s.candle = (143, 124)

HOG = dict(k='#3C2418', b='#8C5C38', t='#C8986C', f='#F4D8B0', e='#140C14', n='#2C1820', r='#D83C48', g='#74B84E')
s.creature = dict(work=Canvas(), nap=Canvas(), sad=Canvas())
s.creature['work'].rows(1, 1, ['.....g.......', '....rrr......', '..k.rrrk.....', '.kbkkrkbk....', 'kbtbbkbtbk...', '.bbbtbbbkff..', 'kbtbbbtkffeff', 'bbbbtbbffffffn', '.kbbbkffffff.', '..ff....ff...'],
                          HOG, outline='#0A0A10')
s.creature['nap'].rows(1, 1, ['....k.k.k....', '..kkbkbkbk...', '.kbtbbbtbbk..', 'kbbbtbtbbbkk.', 'bbtbbbbtbffff', 'kbbbtbbbfkkff', '.kkkkkkkfffffn'], HOG, outline='#0A0A10')
s.creature['sad'].rows(1, 1, ['...k.k.k......', '.kkbkbkbk.....', 'kbtbbbtbbk....', 'bbbbtbbbbkk...', 'kbtbbbbtbkff..', 'bbbbtbtbffkkf.', 'kbbbbbbkffeff.', '.ff....fffffn.'],
                         HOG, outline='#0A0A10')
s.gift = Canvas()
s.gift.rows(0, 0, ['....s.gg', '....sg..', '.rr.srr.', 'rllrrlrr', 'rlrrrrrr', 'rrrrrrrd', '.rrrrdd.', '..rr.d..'], dict(s='#6C4424', g='#74B84E', r='#D83C48', l='#FF8878', d='#8C1C34'))

s.special = Canvas()
for x in range(240):
    s.special.dot(x, round(1 + 3 * math.sin(math.pi * (x % 60) / 60)), '#D8C89C')
for i, x in enumerate(range(4, 238, 10)):
    y = round(2 + 3 * math.sin(math.pi * (x % 60) / 60))
    c = ['#E8604C', '#FFD860', '#58B898', '#F080A0'][i % 4]
    for k in range(5):
        s.special.rect(x - 2 + k // 2, y + k, 5 - k // 2 * 2, 1, c)

s.lights = [(188, 112, 56, '#FFB058', 'home'), (125, 108, 80, '#FF9430', 'screen'), (56, 34, 42, '#C8A060')]

if __name__ == '__main__':
    main(s)
