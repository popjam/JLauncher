"""Tama's editable resources for JLauncher's Editor, as one asset (tama_editor/editor.json).

Run by Gradle's exportTamaEditor task: python3 tama_editor_export.py <tama checkout> <output dir>.
Writes the sprites, animation clips and sounds as the tama checkout has them, plus what the game uses:
the sprites the device can draw (resources/build_render_assets.py's rule) and, for each sound, the core
files that play it (they name SOUND_<NAME>). Only rewrites the file when it changes."""
import json
import re
import sys
from pathlib import Path


def main(tama, out):
    tama = Path(tama).resolve()
    resources = tama / 'resources'
    sys.path.insert(0, str(resources))
    import build_render_assets  # noqa: E402  (the tama checkout's own rule for "used")

    sprites = json.loads((resources / 'sprites/sprites.json').read_text())
    animations = json.loads((resources / 'animations/animations.json').read_text())
    sounds = json.loads((resources / 'sounds/sounds.json').read_text())

    used = []
    reference = build_render_assets.referenced_sprites(resources, resources)
    if reference is not None:
        names, patterns = reference
        aliases = sprites.get('runtime_aliases', {})
        for key in sprites['sprites']:
            if key in names or any(p.match(key) for p in patterns):
                used.append(key)
        used += [target for alias, target in aliases.items()
                 if (alias in names or any(p.match(alias) for p in patterns)) and target not in used]

    code = {p.name: p.read_text() for p in sorted((tama / 'core').glob('*.cpp')) + sorted((tama / 'core').glob('*.h'))}
    played = {}
    for name in sounds['sounds']:
        token = re.compile(r'\bSOUND_' + name.upper() + r'\b')
        files = [f for f, text in code.items() if token.search(text)]
        if files:
            played[name] = files

    data = {
        'sprites': sprites['sprites'],
        'aliases': sprites.get('runtime_aliases', {}),
        'clips': animations['clips'],
        'characters': animations.get('characters', {}),
        'sounds': sounds['sounds'],
        # Sound ids are 1 + the position here (resources/sounds/generate.py); JSON objects keep no order
        'sound_order': list(sounds['sounds']),
        'sprite_order': list(sprites['sprites']),
        'clip_order': list(animations['clips']),
        'pitches': sounds['pitches'],
        'min_hz': sounds['min_hz'],
        'max_hz': sounds['max_hz'],
        'max_notes': sounds['max_notes'],
        'used_sprites': sorted(set(used)),
        'played_by': played,
    }
    target = Path(out) / 'tama_editor'
    target.mkdir(parents=True, exist_ok=True)
    text = json.dumps(data, separators=(',', ':'), ensure_ascii=False)
    path = target / 'editor.json'
    if not path.exists() or path.read_text() != text:
        path.write_text(text)


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
