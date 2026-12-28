import math
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent.parent))
from pixels import BRICK, GLASS, GRASS, LEAF, STONE, WARM, WOOD, Canvas, mix, ramp
from scene import Scene, main

s = Scene('Bakery street')
s.clock = dict(paper='#241830', ink='#FFE9A8', nightPaper='#140E20', nightInk='#FFE9A8', datePaper='#241830', dateInk='#FFC868')
s.sky = (141, 13)
g = s.back
BLUE = ['#141C30', '#22304C', '#36486C', '#4E668C', '#7890B0']
GREEN = ['#182420', '#2C4038', '#44604C', '#688460', '#98AC78']


def cornice(x, y, w, colors):
    g.rect(x, y, w, 5, colors[2])
    g.rect(x, y, w, 1, colors[4])
    g.rect(x, y + 4, w, 1, colors[0])
    for i in range(3, w - 3, 6):
        g.rect(x + i, y + 5, 3, 2, colors[1])


g.bricks(2, 8, 108, 117, BRICK, 1)
g.bricks(110, 30, 62, 95, BLUE, 3)
g.bricks(172, 14, 66, 111, GREEN, 5)
cornice(0, 4, 112, STONE)
cornice(109, 27, 64, BLUE)
cornice(170, 10, 70, GREEN)

g.rect(8, 12, 96, 55, '#1C1420')
g.rect(9, 13, 94, 53, '#C89040')
g.rect(9, 13, 94, 1, '#FFE090')
g.rect(11, 15, 90, 49, s.clock['paper'])
g.rect(12, 16, 88, 1, '#4C3858')
g.rect(16, 49, 80, 1, '#C89040')
for x in range(14, 100, 7):
    g.dot(x, 17, '#FFF6C8')
    g.dot(x, 64, '#FFF6C8')

for i in range(14):
    c = ['#E8E0D8', '#C84048'][i % 2]
    x = 6 + i * 7
    for j in range(10):
        g.rect(x, 71 + j, 7, 1, mix(c, '#000000', .02 + j * .045))
    g.disc(x + 3, 81, 3, mix(c, '#000000', .4))
g.rect(6, 70, 98, 1, '#FFFFFF')

WINDOWS = [(x, y) for y in (40, 64) for x in (118, 138, 156)] + [(x, y) for y in (26, 52) for x in (182, 202, 222)]


def pane(c, x, y, w, h, lit):
    c.window(x, y, w, h, lit, False)
    c.rect(x + w // 2 - 1, y, 1, h, WOOD[1])
    c.rect(x, y + h // 2 - 1, w, 1, WOOD[1])


for x, y in WINDOWS:
    pane(g, x, y, 10, 14, False)


def flower_box(c, x, y, seed):
    c.blob(x + 5, y + 15, 8, 3, LEAF, seed)
    c.rect(x - 2, y + 16, 14, 3, '#8C4430')
    c.rect(x - 2, y + 16, 14, 1, '#C06848')
    c.dot(x + 2, y + 13, '#F080A0')
    c.dot(x + 8, y + 14, '#F8E060')


BOXES = [(WINDOWS[i], i) for i in (1, 7, 9)]

g.window(12, 87, 56, 29, False, False)
g.rect(74, 86, 26, 39, WOOD[1])
g.rect(76, 88, 22, 37, '#2C5C58')
g.rect(76, 88, 22, 1, '#58A090')
g.rect(76, 88, 1, 37, '#58A090')
g.rect(79, 91, 16, 17, lambda x, y: ramp(WARM, .9 - (y - 91) / 34, x, y, .6))
g.rect(86, 91, 1, 17, '#2C5C58')
g.rect(95, 109, 2, 3, '#FFD860')

g.rect(120, 88, 20, 37, WOOD[1])
g.rect(122, 90, 16, 35, '#7C3040')
g.rect(122, 90, 16, 1, '#C05860')
g.rect(125, 101, 10, 10, '#642438')
g.rect(125, 113, 10, 9, '#642438')
g.rect(135, 108, 2, 2, '#FFD860')
g.rect(118, 122, 24, 3, STONE[3])
g.rect(118, 122, 24, 1, STONE[4])

g.window(180, 84, 52, 32, False, False)
g.rect(176, 76, 60, 6, '#22485C')
g.rect(176, 76, 60, 1, '#58A0B0')
g.rect(178, 82, 56, 1, '#183040')

for x in range(240):
    for y in range(124, 136):
        g.dot(x, y, ramp(STONE, .86 - (y - 124) * .075 - (.24 if (x + (y // 6) * 9) % 22 == 0 or y == 130 else 0), x, y, .4))
g.rect(0, 124, 240, 1, '#D0D8D8')

LAMP = 173
g.rect(LAMP, 62, 3, 62, '#28303C')
g.rect(LAMP, 62, 1, 62, '#68788C')
g.rect(LAMP - 2, 118, 7, 6, '#28303C')
g.rect(LAMP - 2, 118, 7, 1, '#68788C')
g.rect(LAMP - 4, 50, 11, 12, '#1C2430')
for j in range(9):
    g.rect(LAMP - 2, 52 + j, 7, 1, ['#FFF6C8', '#FFE490', '#FFC858'][j // 3])
g.rect(LAMP - 5, 48, 13, 2, '#68788C')
g.rect(LAMP - 2, 46, 7, 2, '#28303C')


def wire(t):
    return 108 + 66 * t, 31 + 7 * math.sin(math.pi * t)


for i in range(150):
    x, y = wire(i / 149)
    g.dot(round(x), round(y), '#B8A888')
s.bulbs = [(round(x), round(y) + 3) for x, y in (wire((i + .5) / 8) for i in range(8))]


def goods(c, n, x, y):
    if n % 3 == 0:
        for q in range(9):
            h = int(4.4 * math.sin((q + 1) / 10 * math.pi))
            c.rect(x + q - 4, y - h, 1, h, '#A85C28')
            c.dot(x + q - 4, y - h, '#E8A450')
        c.dot(x - 1, y - 3, '#6C3418')
        c.dot(x + 2, y - 3, '#6C3418')
    elif n % 3 == 1:
        c.rect(x - 3, y - 5, 7, 5, '#F8E8E0')
        c.rect(x - 3, y - 5, 7, 2, '#E8708C')
        c.disc(x, y - 6, 1.2, '#D02840')
        c.rect(x - 3, y - 1, 7, 1, '#C0A8A0')
    else:
        c.disc(x, y - 3, 3.1, '#C87838')
        c.disc(x, y - 3.4, 2, '#F0B060')
        c.dot(x, y - 3, '#6C3418')


SHELVES = [(17 + i * 11, 100) for i in range(5)] + [(17 + i * 11, 113) for i in range(5)]


def bakery(sold):
    c = Canvas()
    c.window(12, 87, 56, 29, True, False)
    for y in (100, 113):
        c.rect(12, y, 56, 2, WOOD[3])
        c.rect(12, y, 56, 1, WOOD[5])
    for n, (x, y) in enumerate(SHELVES):
        if n not in sold:
            goods(c, n, x, y)
    return c


GONE = (4, 9, 0, 7, 2, 5, 3, 8, 1, 6)
s.money = [bakery(GONE[:k]) for k in (0, 2, 4, 6, 8, 10)]


def upstairs(dark):
    c = Canvas()
    for i, (x, y) in enumerate(WINDOWS):
        pane(c, x, y, 10, 14, i not in dark)
    for (x, y), seed in BOXES:
        flower_box(c, x, y, seed)
    return c


OUT = (1, 9, 3, 7, 11, 0, 8, 5, 10, 2, 6, 4)
s.screen = [upstairs(OUT[:k]) for k in (0, 4, 8, 12)]

s.open = Canvas()
s.open.window(180, 84, 52, 32, True, False)
for x in (197, 214):
    s.open.rect(x, 84, 1, 32, WOOD[1])
for x in (188, 205, 222):
    s.open.rect(x, 84, 1, 6, '#28303C')
    s.open.rect(x - 3, 90, 7, 3, '#C84048')
    s.open.rect(x - 2, 93, 5, 1, '#FFF6C0')
s.open.rect(180, 108, 52, 8, WOOD[2])
s.open.rect(180, 108, 52, 1, WOOD[5])
for x, c in ((187, '#E8E0D8'), (202, '#58A0B0'), (217, '#E8708C')):
    s.open.rect(x, 102, 7, 6, c)
    s.open.rect(x + 7, 103, 2, 3, c)
    s.open.rect(x, 102, 7, 1, '#FFFFFF')
    s.open.dot(x + 3, 99, '#FFF6DC')
    s.open.dot(x + 2, 97, '#FFF6DC')
s.closed = Canvas()
s.closed.rect(178, 82, 56, 36, WOOD[1])
s.closed.shutter(180, 84, 52, 32)
s.closed.rect(178, 82, 56, 2, STONE[1])
s.closed.padlock(206, 102)

s.awake = Canvas()
s.awake.rect(122, 90, 16, 32, lambda x, y: ramp(['#5A2814', '#B0601C', '#F0A83C', '#FFE490'], 1 - math.hypot((x - 130) * 1.4, y - 108) / 28, x, y, .6))
s.awake.poly([(122, 90), (127, 93), (127, 120), (122, 122)], '#7C3040')
s.awake.rect(126, 93, 1, 28, '#C05860')
s.awake.rect(125, 108, 1, 2, '#FFD860')
s.awake.rect(128, 119, 10, 3, '#C89048')
s.asleep = Canvas()
s.asleep.rect(125, 92, 10, 6, lambda x, y: ramp(GLASS, .8 - (x - 125 + y - 92) / 18, x, y))
s.asleep.rect(125, 92, 10, 1, WOOD[1])
s.asleep.rect(129, 92, 1, 6, WOOD[1])
s.z = (132, 84)

s.work = Canvas()
s.work.rect(143, 112, 19, 2, WOOD[5])
s.work.rect(143, 114, 19, 1, WOOD[1])
for x in (144, 159):
    s.work.rect(x, 115, 2, 9, WOOD[3])
s.work.rect(146, 119, 13, 1, WOOD[2])
for i, (x, c) in enumerate(((146, '#F080A0'), (153, '#F8E060'), (159, '#B088F0'))):
    for k, (dx, dy) in enumerate(((-2, -5), (1, -8), (3, -4))):
        s.work.rect(x + dx, 105 + dy + 2, 1, 105 - (105 + dy), GRASS[3])
        s.work.rect(x + dx - 1, 105 + dy, 3, 3, c)
        s.work.dot(x + dx, 105 + dy + 1, '#FFF6C0')
    s.work.rect(x - 3, 105, 6, 7, ['#8CA0B0', '#B4BEC0', '#8CA0B0'][i])
    s.work.rect(x - 3, 105, 6, 1, '#E4F0E8')
s.workAt = 131

s.music = Canvas()
for j in range(12):
    w = 7 - (j < 2 or j > 9)
    for q in range(-w, w + 1):
        s.music.dot(107 + q, 112 + j, ramp(WOOD, .7 - q / 18 - (.25 if q % 4 == 0 else 0), q + 9, j, .2))
for y in (114, 121):
    s.music.rect(100, y, 15, 1, STONE[2])
s.music.rect(99, 100, 17, 11, '#C84048')
s.music.rect(99, 100, 17, 1, '#F07870')
s.music.rect(99, 110, 17, 1, '#7C2430')
s.music.disc(104, 105.5, 3.4, '#2C1820')
s.music.disc(104, 105.5, 1.6, '#8890A8')
s.music.rect(109, 102, 5, 3, '#FFE9A0')
s.music.rect(109, 107, 2, 2, '#F8E8E0')
s.music.rect(112, 107, 2, 2, '#F8E8E0')
for k in range(10):
    s.music.dot(114 + k // 4, 99 - k, '#C8D0E0')
for x, y, c in ((102, 94, '#FFD860'), (106, 84, '#7FE0E8'), (112, 76, '#F080A0')):
    s.music.note(x, y, c)

s.alarm = Canvas()
s.alarm.rect(143, 82, 11, 1, '#B4BEC0')
s.alarm.rect(143, 83, 11, 1, '#28303C')
s.alarm.rect(143, 81, 1, 5, '#68788C')
s.alarm.rect(148, 84, 1, 2, '#B4BEC0')
s.alarm.rows(143, 86, ['....yy.....', '...yllY....', '..ylyyyY...', '..ylyyyY...', '.ylyyyyyY..', 'yyyyyyyyyY.', '....bb.....'],
             dict(y='#F0B030', l='#FFF0A0', Y='#A86C18', b='#A86C18'), outline='#2C1820')
for x, y in ((142, 88), (141, 89), (141, 91), (155, 88), (156, 89), (156, 91)):
    s.alarm.dot(x, y, '#FFF6C0')

s.candle = (72, 124)

CAT = dict(a='#D88038', b='#F0A850', k='#8C4420', w='#FFF4E0', e='#2C1C24', p='#E8708C', g='#C8F060')
s.creature = dict(work=Canvas(), nap=Canvas(), sad=Canvas())
s.creature['work'].rows(1, 1, ['.........k..k.', '.k.......aaaa.', 'ak.......aeaea', 'ab.......aawpw', '.abkababakwww.', '..aakabakaaw..', '..abbbbbbbaa..', '..ab.ab.ab.a..', '..w..w..w..w..'],
                          CAT, outline='#0A0A10')
s.creature['nap'].rows(1, 1, ['........k..k.', '...kakakaaaa.', '..abababaaaaa', '.abababakkakk', 'abbbbbbbawpw.', 'kkkkkbbbwwww.', '.akakakaaaa..'], CAT, outline='#0A0A10')
s.creature['sad'].rows(1, 1, ['....k...k...', '....aaaaa...', '...aakakaa..', '...akeaeka..', '....awpwa...', '..akwwwak...', '.abaawaaba..', '.kbba.abbk..', 'kkkww.wwkk..'],
                         CAT, outline='#0A0A10')
s.gift = Canvas()
s.gift.rows(0, 0, ['..rrrr...', '.rllrdr..', 'rlrrdrrr.', 'rrrdrrdr.', 'rrdrrdrr.', 'drrrdrrr.', '.drdrrr..', '..dddd.rr'], dict(r='#58A0B0', l='#B8E8F0', d='#2C6478'))

s.special = Canvas()
for x0, x1, y in ((0, 112, 5), (109, 173, 28), (170, 240, 11)):
    for i, x in enumerate(range(x0 + 4, x1 - 3, 9)):
        c = ['#FFD860', '#58B898', '#F080A0', '#E8604C'][i % 4]
        s.special.rect(x - 5, y, 9, 1, '#F0E8D8')
        for k in range(4):
            s.special.rect(x - 2 + k // 2, y + 1 + k, 5 - k // 2 * 2, 1, c)

s.lights = [(LAMP + 1, 57, 80, '#FFD890'), (40, 102, 54, '#FFC070'), (206, 100, 48, '#FFC070', 'lock'), (130, 106, 28, '#FFB058', 'home'),
            (143, 58, 34, '#FFC868', 'screen'), (207, 44, 40, '#FFC868', 'screen'), (56, 40, 44, '#C89040')]

if __name__ == '__main__':
    main(s)
