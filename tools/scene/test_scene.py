import base64
import copy
import importlib.util
import json
import sys
import unittest
import zlib
from pathlib import Path

HERE = Path(__file__).parent
sys.path.insert(0, str(HERE))
from scene import H, W

PLACES = sorted((HERE / 'places').glob('*.py'))


def load(path):
    spec = importlib.util.spec_from_file_location('place_' + path.stem, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module.s


def pictures(data):
    yield 'back', data['back']
    for name in ('money', 'screen'):
        for i, pic in enumerate(data[name]):
            yield f'{name} {i}', pic
    for group in ('lock', 'home', 'creature'):
        for name, pic in data[group].items():
            if 'data' in pic:
                yield f'{group} {name}', pic
    for name in ('work', 'music', 'alarm', 'gift', 'special'):
        if name in data:
            yield name, data[name]


class Places(unittest.TestCase):
    def test_all_four_are_here(self):
        self.assertLessEqual({'camp', 'outback', 'street', 'tree'}, {p.stem for p in PLACES})

    def test_each_exports(self):
        for path in PLACES:
            with self.subTest(path.stem):
                scene = load(path)
                self.assertIsNone(scene.problem())
                text = json.dumps(scene.data(), separators=(',', ':'))
                self.assertLess(len(text), 60 * 1024)
                data = json.loads(text)
                self.assertEqual((data['back']['x'], data['back']['y'], data['back']['w'], data['back']['h']), (0, 0, W, H))
                for name, pic in pictures(data):
                    cells = zlib.decompress(base64.b64decode(pic['data']))
                    self.assertEqual(len(cells), pic['w'] * pic['h'], name)
                    self.assertLessEqual(max(cells), len(data['colors']), name)
                    self.assertTrue(0 <= pic['x'] and pic['x'] + pic['w'] <= W and 0 <= pic['y'] and pic['y'] + pic['h'] <= H, name)
                    self.assertTrue(any(cells), name)

    def test_nothing_behind_the_sun_in_the_new_places(self):
        for stem in ('camp', 'outback', 'street'):
            with self.subTest(stem):
                scene = load(HERE / 'places' / f'{stem}.py')
                x0, y0 = scene.sky
                self.assertFalse([(x, y) for x, y in scene.back.p if (x - x0) ** 2 + (y - y0) ** 2 <= 169])


class Refusals(unittest.TestCase):
    def setUp(self):
        self.scene = copy.deepcopy(load(HERE / 'places' / 'camp.py'))

    def test_part_over_the_clock(self):
        self.scene.work.dot(40, 30, '#FFFFFF')
        self.assertEqual(self.scene.problem(), 'work covers the clock or date')

    def test_low_contrast(self):
        self.scene.clock['ink'] = self.scene.clock['paper']
        self.assertEqual(self.scene.problem(), 'ink is hard to read on paper')

    def test_creature_too_large(self):
        self.scene.creature['nap'].rect(100, 100, 17, 3, '#FFFFFF')
        self.assertEqual(self.scene.problem(), 'creature nap is bigger than 16 by 14')


if __name__ == '__main__':
    unittest.main()
