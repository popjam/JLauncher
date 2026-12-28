import base64
import json
import math
import struct
import sys
import zlib
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from pixels import Canvas, mix, rgb

W, H, GROUND = 240, 136, 124
CLOCK = (16, 20, 96, 48)
DATE = (16, 51, 96, 63)
MOST_BYTES = 200 * 1024
DIGITS = {
    '0': ['.XXX.', 'X...X', 'X...X', 'X...X', 'X...X', 'X...X', '.XXX.'], '1': ['..X..', '.XX..', '..X..', '..X..', '..X..', '..X..', '.XXX.'],
    '2': ['.XXX.', 'X...X', '....X', '..XX.', '.X...', 'X....', 'XXXXX'], '3': ['XXXX.', '....X', '....X', '.XXX.', '....X', '....X', 'XXXX.'],
    '6': ['.XXX.', 'X....', 'X....', 'XXXX.', 'X...X', 'X...X', '.XXX.'], '8': ['.XXX.', 'X...X', 'X...X', '.XXX.', 'X...X', 'X...X', '.XXX.'],
    ':': ['.', '.', 'X', '.', 'X', '.', '.'], ' ': ['...'] * 7}


def contrast(a, b):
    def light(c):
        v = [q / 255 for q in rgb(c)]
        v = [q / 12.92 if q <= .03928 else ((q + .055) / 1.055) ** 2.4 for q in v]
        return .2126 * v[0] + .7152 * v[1] + .0722 * v[2]
    x, y = sorted((light(a), light(b)), reverse=True)
    return (x + .05) / (y + .05)


def hexed(c):
    return '#%02x%02x%02x' % rgb(c)


class Scene:
    def __init__(self, place, inside=False):
        self.place, self.inside = place, inside
        self.back = Canvas()
        self.clock = dict(paper='#FFF2D0', ink='#2A1A2C', nightPaper='#141830', nightInk='#FFE9A8', datePaper='#FFF2D0', dateInk='#2A1A2C')
        self.sky = (134, 34)
        self.walk = (14, 226)
        self.workAt = 120
        self.money, self.screen, self.bulbs, self.lights = [], [], [], []
        self.open = self.closed = self.awake = self.asleep = self.work = self.music = self.alarm = self.special = self.gift = None
        self.workAlways = False
        self.sway = []
        self.z = self.candle = (120, 110)
        self.creature = {}

    def data(self):
        named = [('back', self.back)] + [('money', q) for q in self.money] + [('screen', q) for q in self.screen]
        single = dict(open=self.open, closed=self.closed, awake=self.awake, asleep=self.asleep, work=self.work, music=self.music, alarm=self.alarm,
                      special=self.special, gift=self.gift, **{'creature.' + k: v for k, v in self.creature.items()})
        every = [q for _, q in named] + [q for q in single.values() if q]
        count = {}
        for canvas in every:
            for c in canvas.p.values():
                count[c] = count.get(c, 0) + 1
        colors = sorted(count, key=lambda c: -count[c])
        kept = colors[:255]
        near = {c: i + 1 for i, c in enumerate(kept)}
        for c in colors[255:]:
            near[c] = min(range(255), key=lambda i: sum((a - b) ** 2 for a, b in zip(kept[i], c))) + 1

        def pic(canvas, whole=False):
            if whole:
                x0, y0, x1, y1 = 0, 0, W, H
            elif canvas.p:
                x0, x1 = min(x for x, _ in canvas.p), max(x for x, _ in canvas.p) + 1
                y0, y1 = min(y for _, y in canvas.p), max(y for _, y in canvas.p) + 1
            else:
                x0, y0, x1, y1 = 0, 0, 1, 1
            cells = bytes(near[canvas.p[x, y]] if (x, y) in canvas.p else 0 for y in range(y0, y1) for x in range(x0, x1))
            return dict(x=x0, y=y0, w=x1 - x0, h=y1 - y0, data=base64.b64encode(zlib.compress(cells, 9)).decode())

        out = dict(v=1, place=self.place, colors=[hexed(c) for c in kept], back=pic(self.back, True), clock={k: hexed(v) for k, v in self.clock.items()},
                   sky=dict(x=self.sky[0], y=self.sky[1]), walk={'from': self.walk[0], 'to': self.walk[1], 'work': self.workAt},
                   money=[pic(q) for q in self.money], screen=[pic(q) for q in self.screen], lock=dict(open=pic(self.open), closed=pic(self.closed)),
                   home=dict(awake=pic(self.awake), asleep=pic(self.asleep), z=dict(x=self.z[0], y=self.z[1])), work=pic(self.work), music=pic(self.music),
                   alarm=pic(self.alarm), bulbs=[dict(x=x, y=y) for x, y in self.bulbs], candle=dict(x=self.candle[0], y=self.candle[1]),
                   creature={k: pic(v) for k, v in self.creature.items()}, gift=pic(self.gift),
                   lights=[dict(x=q[0], y=q[1], r=q[2], color=hexed(q[3]), **({'with': q[4]} if len(q) > 4 else {})) for q in self.lights])
        if self.inside:
            out['inside'] = True
        if self.workAlways:
            out['workAlways'] = True
        if self.sway:
            out['sway'] = list(self.sway)
        if self.special:
            out['special'] = pic(self.special)
        return out

    def problem(self):
        missing = [k for k in ('open', 'closed', 'awake', 'asleep', 'work', 'music', 'alarm', 'gift') if not getattr(self, k)]
        if missing:
            return 'Missing: ' + ', '.join(missing)
        for name, frames in (('money', self.money), ('screen', self.screen)):
            if not 3 <= len(frames) <= 6:
                return f'{name} needs 3 to 6 pictures'
        if set(self.creature) != {'work', 'nap', 'sad'}:
            return 'creature needs work, nap and sad'
        if len(self.bulbs) != 8:
            return 'bulbs needs 8 places'
        for ink, paper in (('ink', 'paper'), ('nightInk', 'nightPaper'), ('dateInk', 'datePaper')):
            if contrast(self.clock[ink], self.clock[paper]) < 4.5:
                return f'{ink} is hard to read on {paper}'
        parts = dict(open=self.open, closed=self.closed, awake=self.awake, asleep=self.asleep, work=self.work, music=self.music, alarm=self.alarm)
        parts.update({f'money {i}': q for i, q in enumerate(self.money)})
        parts.update({f'screen {i}': q for i, q in enumerate(self.screen)})
        if self.special:
            parts['special'] = self.special
        for name, canvas in parts.items():
            for x, y in canvas.p:
                for x0, y0, x1, y1 in (CLOCK, DATE):
                    if x0 <= x < x1 and y0 <= y < y1:
                        return f'{name} covers the clock or date'
                if name != 'special' and (x - self.sky[0]) ** 2 + (y - self.sky[1]) ** 2 <= 169:
                    return f'{name} is in front of the sun'
        for name, canvas, w, h in [('gift', self.gift, 10, 10)] + [('creature ' + k, v, 16, 14) for k, v in self.creature.items()]:
            if canvas.p and (max(x for x, _ in canvas.p) - min(x for x, _ in canvas.p) >= w or max(y for _, y in canvas.p) - min(y for _, y in canvas.p) >= h):
                return f'{name} is bigger than {w} by {h}'
        if not 12 <= self.walk[0] < self.walk[1] <= 228:
            return 'walk must stay between 12 and 228'
        size = len(json.dumps(self.data(), separators=(',', ':')))
        return f'{size // 1024} KB is more than 200 KB' if size > MOST_BYTES else None

    def view(self, low=False, locked=False):
        g = Canvas()
        x, y = self.sky
        g.disc(x, y, 12, '#E8842C')
        g.disc(x, y, 10, '#FFB840')
        g.disc(x - 2, y - 2, 6, '#FFE890')
        g.over(self.back)
        for part in (self.asleep if locked else self.awake, self.closed if locked else self.open, self.work if self.workAlways else None,
                     self.money[-1 if low else 0], self.screen[-1 if low else 0]):
            if part:
                g.over(part)
        for (x0, y0, x1, y1), paper in ((CLOCK, 'paper'), (DATE, 'datePaper')):
            g.rect(x0, y0, x1 - x0, y1 - y0, self.clock[paper])
        write(g, '3:26', 56, 24, 3, self.clock['ink'])
        write(g, '28 12 16', 56, 54, 1, self.clock['dateInk'])
        return g

    def everything(self):
        g = self.view()
        for part in (self.work, self.music, self.alarm, self.special):
            if part:
                g.over(part)
        for x, y in self.bulbs:
            g.disc(x, y, 2.6, '#FFE070')
        g.rect(self.candle[0] - 1, self.candle[1] - 8, 3, 8, '#F0E8D8')
        for i, canvas in enumerate(list(self.creature.values()) + [self.gift]):
            left, low = min(x for x, _ in canvas.p), max(y for _, y in canvas.p)
            g.over(canvas, 60 + i * 20 - left, GROUND - low)
        return g


def write(g, text, cx, y, k, c):
    wide = sum((len(DIGITS[q][0]) + 1) * k for q in text) - k
    x = cx - wide // 2
    for q in text:
        for j, row in enumerate(DIGITS[q]):
            for i, on in enumerate(row):
                if on == 'X':
                    g.rect(x + i * k, y + j * k, k, k, c)
        x += (len(DIGITS[q][0]) + 1) * k


def png(path, canvases, scale=2):
    lines = bytearray()
    for g in canvases:
        for y in range(g.h):
            row = b'\0' + b''.join(bytes(g.p.get((x, y), (0, 0, 0))) * scale for x in range(g.w))
            lines += row * scale

    def chunk(kind, body):
        return struct.pack('>I', len(body)) + kind + body + struct.pack('>I', zlib.crc32(kind + body))
    head = struct.pack('>IIBBBBB', canvases[0].w * scale, sum(g.h for g in canvases) * scale, 8, 2, 0, 0, 0)
    Path(path).write_bytes(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', head) + chunk(b'IDAT', zlib.compress(bytes(lines), 9)) + chunk(b'IEND', b''))


def main(scene):
    if len(sys.argv) < 2:
        sys.exit('python3 <place>.py <out.json> [preview.png]')
    wrong = scene.problem()
    if wrong:
        sys.exit(wrong)
    if len(sys.argv) > 2:
        png(sys.argv[2], [scene.view(), scene.view(True, True), scene.everything()])
    Path(sys.argv[1]).write_text(json.dumps(scene.data(), separators=(',', ':')))
    print(f'{scene.place}: {Path(sys.argv[1]).stat().st_size // 1024} KB')
