import math
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent.parent))
from pixels import GLASS, GRASS, SOIL, STONE, WARM, WOOD, Canvas, ramp
from scene import Scene, main

s = Scene('Little airfield')
s.clock = dict(paper='#1A2044', ink='#FFE9A8', nightPaper='#0E1228', nightInk='#FFE9A8', datePaper='#1A2044', dateInk='#8FE6FF')
s.sky = (119, 20)
g = s.back
TIN = ['#1C2A44', '#2C4468', '#44648C', '#6C90B0', '#A4C4D8']
CREAM = ['#5C4440', '#94785C', '#CCAE80', '#EAD4A4', '#FFF2D0']
RED = ['#4C1424', '#8C2430', '#C83C38', '#F0644C']
ORANGE = ['#6C2418', '#A83A1C', '#E8641E', '#FF9A3D', '#FFD08A']
FAR = ['#101C2C', '#182C3C', '#244048']

for x in range(240):
    a = 104 + 7 * math.sin(x / 29 + 1) + 4 * math.sin(x / 11)
    b = 114 + 4 * math.sin(x / 19 + 4)
    for y in range(int(a), 124):
        g.dot(x, y, ramp(FAR if y < b else GRASS[:3], .85 - (y - (a if y < b else b)) / 22, x, y, .6))
g.turf(124, GRASS, SOIL, 2)
for x in range(240):
    for y in range(125, 134):
        g.dot(x, y, ramp(STONE[:4], .72 - (y - 125) * .05 - (.12 if (x * 7 + y * 11) % 19 == 0 else 0), x, y, .4))
    if x % 26 < 15:
        g.rect(x, 129, 1, 2, '#FFF2D0')
g.rect(0, 124, 240, 1, STONE[4])

for x in (16, 94):
    g.iron(x, 64, 4, 60, TIN)
g.rect(6, 12, 100, 55, TIN[0])
g.rect(7, 13, 98, 53, ORANGE[2])
g.rect(7, 13, 98, 1, ORANGE[4])
g.rect(7, 65, 98, 1, ORANGE[0])
g.rect(9, 15, 94, 49, s.clock['paper'])
for x in range(10, 102, 2):
    g.dot(x, 49, TIN[2])
g.rows(48, 3, ['.....w....', 'r....ww...', 'rr...www..', 'wwwwwwwwwb', '.WWWWWWWW.', '....WWW...', '....WW....'], dict(w='#FFF2D0', W='#CCAE80', r='#F0644C', b='#4CC2F2'), outline=TIN[0])
g.rect(52, 11, 2, 2, TIN[3])

g.rect(143, 62, 22, 62, lambda x, y: ramp(CREAM, .92 - (x - 143) / 30 - (.12 if y % 9 == 0 else 0), x, y, .3))
for y in (72, 86):
    g.rect(143, y, 22, 5, lambda x, y: ramp(RED, .95 - (x - 143) / 34, x, y, .3))
g.poly([(136, 44), (172, 44), (166, 62), (142, 62)], TIN[1])
g.poly([(139, 46), (169, 46), (165, 58), (143, 58)], lambda x, y: ramp(['#1C5C8C', '#2C8FD6', '#4CC2F2', '#8FE6FF'], 1.05 - (x - 139 + (y - 46) * 2) / 46, x, y, .4))
for x in (148, 159):
    g.rect(x, 46, 1, 13, TIN[0])
g.rect(133, 41, 42, 3, RED[2])
g.rect(133, 41, 42, 1, RED[3])
g.rect(137, 38, 34, 3, RED[1])
g.rect(140, 62, 28, 3, TIN[3])
g.rect(140, 62, 28, 1, TIN[4])

HX, HY = 206, 84


def arch(y, r):
    return math.sqrt(max(0, r * r - (HY - y) ** 2)) if y < HY else r


for y in range(HY - 33, 124):
    w = arch(y, 33)
    for x in range(int(HX - w), int(HX + w) + 1):
        g.dot(x, y, ramp(TIN, .84 - (x - HX + w) / 100 - (.2 if (x - HX) % 5 == 0 else 0), x, y, .3))
    if y < HY:
        for k in range(3):
            g.dot(HX - w + k, y, ORANGE[3 - k])
            g.dot(HX + w - k, y, ORANGE[2 - k // 2])
for y in range(HY - 19, 124):
    w = arch(y, 27) if y < HY - 14 else 27
    g.rect(HX - w, y, 2 * w + 1, 1, GLASS[1])
s.bulbs = [(round(HX + 30 * math.cos(math.pi * (1.06 + i * .88 / 7))), round(HY + 30 * math.sin(math.pi * (1.06 + i * .88 / 7)))) for i in range(8)]

s.open = Canvas()
s.open.rect(181, 76, 51, 48, lambda x, y: ramp(['#3A2420', '#7C4424', '#C07C34', '#F0B858'], .95 - math.hypot(x - HX, (y - 80) * 1.1) / 58, x, y, .6))
s.open.rect(181, 76, 51, 2, TIN[0])
s.open.rect(181, 122, 51, 2, STONE[1])
s.open.rect(186, 90, 41, 3, ORANGE[3])
s.open.rect(186, 92, 41, 1, ORANGE[1])
s.open.rect(188, 107, 37, 3, ORANGE[2])
s.open.rect(188, 109, 37, 1, ORANGE[0])
for x in (191, 221):
    s.open.rect(x, 93, 1, 14, CREAM[3])
s.open.disc(HX, 104, 8, lambda x, y: ramp(['#7C1C24', '#C83C38', '#F0644C', '#FF9A7C'], .8 - (x - HX + y - 104) / 26, x, y, .4))
s.open.disc(HX, 104, 3, CREAM[3])
s.open.rect(HX - 1, 92, 2, 24, WOOD[1])
s.open.rect(HX - 1, 92, 1, 24, WOOD[4])
s.open.disc(HX, 104, 1.2, '#FFE08A')
for x in (198, 214):
    s.open.rect(x, 111, 1, 6, TIN[1])
    s.open.disc(x, 119, 3.2, '#17142E')
    s.open.disc(x, 119, 1.2, STONE[3])
s.closed = Canvas()
s.closed.shutter(179, 66, 55, 58)
s.closed.rect(179, 66, 55, 1, STONE[1])
for x in range(179, 234):
    for y in range(115, 122):
        s.closed.dot(x, y, '#FFBE3D' if (x + y) // 5 % 2 else '#232A52')
s.closed.padlock(HX, 92)


def cart(left):
    c = Canvas()
    boxes = [(24, 109, 11, 9, WOOD), (36, 108, 12, 10, ORANGE), (49, 110, 10, 8, TIN), (28, 98, 12, 10, TIN), (42, 97, 12, 11, WOOD), (35, 88, 11, 9, ORANGE)]
    for x, y, w, h, q in boxes[:left]:
        c.rect(x, y, w, h, q[3])
        c.rect(x, y, w, 1, q[-1])
        c.rect(x + w - 1, y, 1, h, q[1])
        c.rect(x, y + h - 1, w, 1, q[0])
        c.rect(x + w // 2 - 1, y, 2, h, CREAM[4])
        c.rect(x + w // 2 - 3, y + h // 2 - 1, 6, 2, RED[2])
    c.rect(20, 118, 42, 2, RED[2])
    c.rect(20, 118, 42, 1, RED[3])
    c.rect(20, 104, 1, 14, RED[1])
    c.rect(17, 104, 4, 1, RED[3])
    for x in (27, 54):
        c.disc(x, 121, 2.6, '#17142E')
        c.dot(x, 121, STONE[4])
    return c


s.money = [cart(k) for k in (6, 5, 4, 2, 1, 0)]


def tank(full):
    c = Canvas()
    c.rect(68, 76, 23, 44, TIN[0])
    top = 118 - round(39 * full)
    for y in range(79, 118):
        for x in range(70, 89):
            wet = y >= top
            c.dot(x, y, ramp(['#7C3018', '#C8581C', '#FF9A3D', '#FFD08A'] if wet else GLASS, .9 - (x - 70) / 26 - (0 if wet else .1), x, y, .4))
    if full:
        c.rect(70, top, 19, 1, '#FFE9A8')
    c.rect(72, 81, 1, 32, '#D9F8FF')
    for y in range(83, 117, 8):
        c.rect(84, y, 5, 1, CREAM[4])
    c.rect(67, 74, 25, 3, RED[2])
    c.rect(67, 74, 25, 1, RED[3])
    c.rect(76, 71, 7, 3, STONE[3])
    c.rect(67, 118, 25, 2, RED[1])
    for x in (69, 87):
        c.rect(x, 120, 3, 4, TIN[2])
    for k in range(30):
        c.dot(92 + round(4 * math.sin(k / 29 * math.pi)), 88 + k, '#17142E')
    c.rect(91, 116, 4, 3, '#FFBE3D')
    return c


s.screen = [tank(k) for k in (1, .72, .45, .2, 0)]

s.awake = Canvas()
s.awake.rect(145, 95, 18, 29, TIN[0])
s.awake.rect(147, 97, 14, 27, lambda x, y: ramp(WARM, 1 - math.hypot(x - 156, y - 110) / 26, x, y, .6))
s.awake.poly([(147, 97), (151, 99), (151, 122), (147, 124)], RED[2])
s.awake.rect(152, 116, 9, 3, CREAM[4])
s.awake.rect(152, 119, 9, 3, '#3D7BE0')
s.asleep = Canvas()
s.asleep.rect(145, 95, 18, 29, TIN[0])
s.asleep.rect(147, 97, 14, 27, RED[1])
s.asleep.rect(147, 97, 14, 1, RED[3])
s.asleep.disc(154, 105, 4.4, CREAM[2])
s.asleep.disc(154, 105, 3, GLASS[2])
s.asleep.dot(153, 104, '#8FE6FF')
s.asleep.rect(158, 112, 2, 2, '#FFE08A')
s.z = (166, 98)

s.work = Canvas()
s.work.rect(112, 104, 3, 20, TIN[2])
s.work.rect(107, 122, 13, 2, TIN[1])
s.work.disc(113, 100, 6.5, lambda x, y: ramp(STONE, .9 - (x - 107 + y - 94) / 22, x, y, .4))
for a in range(6):
    s.work.dot(113 + round(5 * math.cos(a * math.pi / 3)), 100 + round(5 * math.sin(a * math.pi / 3)), TIN[0])
s.work.rect(112, 84, 3, 32, WOOD[4])
s.work.rect(114, 84, 1, 32, WOOD[1])
s.work.rect(112, 84, 3, 3, '#FFBE3D')
s.work.rect(112, 113, 3, 3, '#FFBE3D')
s.work.disc(113, 100, 2, RED[2])
s.work.rect(122, 117, 13, 7, RED[2])
s.work.rect(122, 117, 13, 1, RED[3])
s.work.rect(126, 115, 5, 1, STONE[4])
s.work.rect(128, 119, 2, 2, '#FFE08A')
s.workAt = 128

s.music = Canvas()
s.music.rect(136, 80, 7, 2, STONE[2])
s.music.poly([(137, 77), (127, 72), (127, 89), (137, 84)], lambda x, y: ramp(['#6C2418', '#E8641E', '#FF9A3D', '#FFD08A'], .95 - (y - 72) / 20, x, y, .3))
s.music.rect(125, 71, 2, 19, '#FFD08A')
s.music.rect(125, 71, 1, 19, '#A83A1C')
for x, y, c in ((117, 82, '#FFD860'), (110, 70, '#7FE0E8'), (119, 60, '#F080A0')):
    s.music.note(x, y, c)

s.alarm = Canvas()
s.alarm.rect(149, 35, 10, 3, STONE[2])
s.alarm.rect(149, 35, 10, 1, STONE[4])
s.alarm.disc(153.5, 31, 4.4, lambda x, y: ramp(['#A82820', '#FF4B4B', '#FF9A7C', '#FFF2D0'], .85 - math.hypot(x - 152, y - 30) / 8, x, y, .3))
s.alarm.rect(149, 33, 10, 2, '#A82820')
for q in (-1, 1):
    for k in range(4):
        s.alarm.dot(153 + q * (8 + k), 31, '#FFE08A')
        s.alarm.dot(153 + q * (7 + k), 27 - k // 2, '#FFE08A')
for k in range(3):
    s.alarm.dot(153, 24 - k, '#FFE08A')

s.candle = (103, 124)

GULL = dict(w='#FFFFFF', g='#B4C4D4', d='#5C6888', k='#232A52', e='#17142E', o='#FF9A3D', c='#C98A52', C='#8E5632', b='#3D7BE0', y='#FFE08A')
s.creature = dict(work=Canvas(), nap=Canvas(), sad=Canvas())
s.creature['work'].rows(1, 1, ['......bbbb....', '.....bbybbb...', '.....wwwww....', '.....wwewwoo..', '.....wwwwwo...', 'k..gwwwww.....', 'kdggggwwww....', '.ddggggwww.CC.', '...wwwwwwoCccC', '....wwww..cccc', '.....o.o..cccc'], GULL, outline='#0A0A10')
s.creature['nap'].rows(1, 1, ['......www.....', '.....wwwww....', '..ggggwkkw....', 'kdggggggoow...', 'kdddgggggwww..', '..wwwwwwwww...', '...CCCCCCC....'], GULL, outline='#0A0A10')
s.creature['sad'].rows(1, 1, ['.....wwww...', '....wwwwww..', '....wkewww..', '....wwwwoo..', '...gwwww.o..', '..ggggwww...', '..gggggww...', '.kdggggww...', '.kddwwww....', '....o.o.....'], GULL, outline='#0A0A10')
s.gift = Canvas()
s.gift.rows(0, 0, ['..rwwr..', '.rrwwrr.', 'rrrwwrrr', 'd..dd..d', '.d.dd.d.', '.ccyycc.', '.yyyyyy.', '.ccyycc.', '.CCyyCC.'], dict(r='#F0644C', w='#FFF2D0', d='#B4C4D4', c='#C98A52', C='#8E5632', y='#4CC2F2'))
s.lights = [(154, 108, 40, '#FFB058', 'home'), (56, 40, 46, '#8FB8E8'), (154, 52, 26, '#8FE6FF'), (206, 96, 44, '#FFB858')]

if __name__ == '__main__':
    main(s)
