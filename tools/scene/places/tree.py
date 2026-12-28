import math
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent.parent))
from pixels import BARK, GRASS, LEAF, SOIL, STONE, WOOD, Canvas, ramp
from scene import Scene, main

s = Scene('Old tree')
s.sway = ['money', 'screen']
g = s.back
g.turf(124, GRASS, SOIL, 3)
for y in range(126):
    c = 224 + 4 * math.sin(y / 21)
    w = 13 + max(0, (y - 98) / 3.4) + max(0, (22 - y) / 2.4)
    for x in range(180, 240):
        if abs(x - c) <= w:
            g.dot(x, y, ramp(BARK, .72 - (x - c + w) / (2 * w) * .62 - (.2 if int(x - c + 99 + 2 * math.sin(y / 7)) % 6 == 0 else 0), x, y, .4))
for x in range(222):
    top, thick = 9 + 3 * math.sin(x / 34) - x / 111, 4 + x / 37
    for k in range(int(thick)):
        g.dot(x, int(top) + k, ramp(BARK, .85 - k / thick * .7 - (.15 if (x + k * 3) % 11 == 0 else 0), x, k, .4))
g.blobs([(10, 3, 22, 10), (40, 1, 20, 8), (108, 2, 22, 11), (134, 4, 17, 10), (160, 1, 24, 9), (196, 5, 22, 13), (228, 3, 24, 15), (72, 0, 18, 6)], LEAF, 11)
for x in (20, 92):
    g.rope(x, 10, 16)
g.planks(10, 17, 92, 50, board=7, light=.58, seed=4)
g.poly([(56, 4), (2, 18), (2, 20), (110, 20), (110, 18)],
       lambda x, y: ramp(['#5A1C24', '#8C2C2C', '#C04A34', '#E87848'], .9 - (y - 4) / 26 - (.3 if y % 4 == 0 else 0) - (.14 if (x + (y // 4) * 5) % 9 == 0 else 0), x, y, .3))
for x, c in ((100, '#F080A0'), (30, '#F8F0E0'), (196, '#F080A0'), (48, '#B088F0'), (140, '#F8F0E0')):
    g.rect(x, 119, 1, 5, GRASS[2])
    g.rect(x - 1, 117, 3, 3, c)
    g.dot(x, 118, '#FFD040')
for x, h in ((12, 7), (20, 4)):
    g.rect(x - 1, 124 - h, 3, h, '#F0E4D0')
    for k in range(h - 1):
        w = h - k // 2 - 1
        g.rect(x - w, 124 - h - k // 2, 2 * w + 1, 1, ['#8C2430', '#C83C40', '#E86050'][min(2, k // 2)])
    g.dot(x - 2, 123 - h, '#FFFFFF')
    g.dot(x + 2, 122 - h, '#FFFFFF')
g.tufts(124, GRASS, 30, 4)

DX, DY = 224, 104


def hollow(q, y):
    return y >= DY - 2 or q * q + (y - DY + 3) ** 2 < 74


def door(colors, rim=True):
    d = Canvas()
    if rim:
        d.disc(DX, DY - 3, 10.5, BARK[4])
        d.rect(DX - 10, DY - 2, 21, 20, BARK[4])
    for y in range(DY - 12, DY + 18):
        for q in range(-8, 9):
            if hollow(q, y):
                d.dot(DX + q, y, colors(q, y))
    return d


s.awake = door(lambda q, y: ramp(['#5A2814', '#B0601C', '#F0A83C', '#FFE490'], 1 - math.hypot(q, y - DY - 3) / 19, q + 50, y, .6))
s.awake.rect(DX - 6, DY + 12, 13, 5, '#C89048')
s.awake.rect(DX - 5, DY + 11, 11, 1, '#F0D080')
s.asleep = door(lambda q, y: ramp(['#140C1C', '#241628', '#3C2430'], 1 - math.hypot(q, y - DY - 3) / 19, q + 50, y, .6))
s.asleep.rect(DX - 8, DY - 5, 17, 5, lambda x, y: ['#7C4A8C', '#9C68AC'][(x // 2) % 2])
s.z = (208, 92)
s.open = Canvas()
s.open.rect(DX + 9, DY - 6, 4, 24, lambda x, y: ramp(WOOD, .7 - (x - DX - 9) / 8, x, y, .2))
s.closed = door(lambda q, y: ramp(WOOD, .62 - (.35 if q % 4 == 0 else 0) - q / 40, q + 50, y, .2))
for y in (DY, DY + 13):
    s.closed.rect(DX - 8, y, 17, 2, STONE[3])
    s.closed.rect(DX - 8, y, 17, 1, STONE[4])
s.closed.padlock(DX, DY - 1)


def feeder(full):
    f = Canvas()
    f.rope(170, 13, 44)
    f.poly([(170, 41), (158, 49), (183, 49)], lambda a, b: ramp(['#1C5058', '#2C8078', '#58B898'], .9 - (a - 158) / 36, a, b, .4))
    f.rect(161, 49, 19, 31, '#12202C')
    for j in range(round(27 * full)):
        for i in range(17):
            f.dot(162 + i, 79 - j, ['#E8C060', '#B8843C', '#F8E098', '#8C5C30'][(i * 3 + j * 5 + (i * j) % 3) % 4])
    f.rect(161, 49, 1, 31, '#B8DCE8')
    f.rect(179, 49, 1, 31, '#6C98B0')
    f.rect(164, 51, 2, 20, '#5C8098')
    f.rect(155, 80, 31, 3, WOOD[4])
    f.rect(155, 80, 31, 1, WOOD[5])
    f.rect(155, 82, 31, 1, WOOD[1])
    return f


s.money = [feeder(k) for k in (1, .8, .6, .4, .18, 0)]


def flower(tired):
    f = Canvas()
    x0, high = 74, 34 - int(tired * 6)
    for k in range(high):
        x = x0 + round(2 * math.sin(k / 9))
        f.dot(x, 124 - k, GRASS[3])
        f.dot(x + 1, 124 - k, GRASS[1])
    for side, y in ((-1, 112), (1, 105)):
        for i in range(9):
            h = 2.6 * math.sin(i / 8 * math.pi)
            for q in range(int(-h), int(h) + 1):
                f.dot(x0 + side * (i + 2), y + round((i // 2) * (2 * tired - 1)) + q, ramp(GRASS, .72 - q * .12, i, q + 9, .4))
    bend = round(12 * tired)
    for i in range(bend):
        y = 124 - high - math.sin(i / max(1, bend) * math.pi) * 3
        f.dot(x0 + i, y, GRASS[3])
        f.dot(x0 + i, y + 1, GRASS[1])
    hx, hy = x0 + bend, 124 - high + round(6 * tired)
    petals = [ramp(['#7C4C20', '#A8702C', '#C8903C', '#E8901C', '#FFC02C', '#FFE060'], .95 - tired * .6 - k * .16, dither=0) for k in range(3)]
    for a in range(14):
        t = a / 14 * 2 * math.pi
        for r in range(5, 11 - round(2 * tired)):
            for q in (0, 1):
                f.dot(int(hx + r * math.cos(t) + q * .7), int(hy + r * math.sin(t) + q * .7 + r / 4 * tired), petals[(a + q) % 3])
    f.disc(hx, hy, 4.8, '#4C2820')
    f.disc(hx - .6, hy - .6, 3.4, '#7C4428')
    for a, b in ((-1, -1), (1, 0), (0, 2)):
        f.dot(hx + a, hy + b, '#C08040')
    return f


s.screen = [flower(k) for k in (0, .3, .65, 1)]

s.work = Canvas()
s.work.rect(136, 110, 30, 3, WOOD[4])
s.work.rect(136, 110, 30, 1, WOOD[5])
s.work.rect(139, 113, 3, 11, WOOD[3])
s.work.rect(160, 113, 3, 11, WOOD[2])
s.work.planks(145, 102, 14, 8, board=4)
s.work.rect(142, 104, 2, 6, '#DCA85C')
s.work.rect(140, 102, 6, 3, STONE[4])
s.workAt = 126
s.music = Canvas()
s.music.planks(186, 110, 22, 14, board=14, light=.7)
s.music.disc(192, 117, 4, '#2C1820')
s.music.disc(192, 117, 2.4, '#8890A8')
s.music.rect(199, 112, 7, 4, '#FFE9A0')
s.music.rect(200, 119, 2, 2, '#E8604C')
s.music.rect(204, 119, 2, 2, '#E8604C')
s.music.rect(204, 98, 1, 12, '#C8D0E0')
for x, y, c in ((190, 103, '#FFD860'), (184, 94, '#7FE0E8'), (197, 90, '#F080A0')):
    s.music.note(x, y, c)
s.alarm = Canvas()
s.alarm.rows(34, 106, ['.....rr.......', '....rrrr......', '....wwww...g..', '...ywewww.ggg.', '...yywwww.gGgg', '....rwwwwwgGgg', '....rwwwwwwGg.', '.....wwWWWwwg.', '.....wwwWWww..',
                       '......wwwww...', '.......www....', '.......o.o....', '.......o.o....', '......oo.oo...', '..............', '..............', '..............', '..............'][:18],
              dict(r='#E04838', w='#FFF4E0', W='#D8B890', e='#1C1430', y='#F0A030', g='#2C8078', G='#58B898', o='#F0A030'), outline='#0A0A10')
lift = 124 - max(y for _, y in s.alarm.p) - 1
s.alarm.p = {(x, y + lift): c for (x, y), c in s.alarm.p.items()}
s.bulbs = [(110 + i * 7, 25 + round(3 * math.sin(i * 1.4))) if i < 1 else (150 + i * 6, 24 + round(3 * math.sin(i * 1.4))) for i in range(8)]
s.candle = (112, 124)

SQUIRREL = dict(a='#B05C2C', b='#E89048', k='#6C3018', e='#140C14', w='#FFE8C8', n='#8C5E38', m='#DCA85C')
s.creature = dict(work=Canvas(), nap=Canvas(), sad=Canvas())
s.creature['work'].rows(1, 1, ['..aa.....k....', '.abba...aak...', 'abbba..aaaaa..', '.abba.aaaaeaa.', '..abaaabbbbaa.', '...abbbbbammmm', '....abbbwannnn', '....abbbw.nnnn', '....aaaa.a....'], SQUIRREL, outline='#0A0A10')
s.creature['nap'].rows(1, 1, ['...aaaaa....', '..abbbbbaa..', '.abbaaabbba.', 'aabbkaaabbba', 'aaabaaebbbba', '.aaaaaabbba.'], SQUIRREL, outline='#0A0A10')
s.creature['sad'].rows(1, 1, ['.........k..', '........aak.', '..aa...aaaaa', '.abba.aaaeaa', 'abbbaabbbbaa', 'abbabbbbaaa.', '.aaabbbww...', '...aaaaa....'], SQUIRREL, outline='#0A0A10')
s.gift = Canvas()
s.gift.rows(0, 0, ['...s...', 'ccccccc', 'cCCCCCc', '.alaaa.', '.alaaa.', '.aaaaa.', '..aaa..'], dict(s='#6C4424', c='#6C4424', C='#9C6C3C', a='#C8843C', l='#F0B868'))
s.lights = [(224, 104, 60, '#FFB058', 'home'), (56, 40, 44, '#C8A868'), (170, 64, 30, '#FFC070')]

if __name__ == '__main__':
    main(s)
