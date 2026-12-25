"""The picture check: draws the titles the plugin really builds (written by the tests to build/gui-titles) from the pack
files, the way the client does, and compares them with the approved pictures pixel by pixel. Only real items (coins,
goods, the player's bag) are left out: 16 px wide, 18 tall, since the pictures' stand-in blocks are that tall.

    MC_CLIENT_JAR=client.jar python tools/gui/check.py APPROVED_DIR [NAME ...] [--pack DIR] [--bare]

APPROVED_DIR holds <state>.png at 3x. NAME narrows it to windows (vault). --bare: the pictures hold no
items, compare every pixel. A state that differs is written to
build/gui-check/<state>.png as approved | drawn | difference. A state without a picture is named and counted.
Exit code 1 if anything differs."""
import argparse
import json
import os
import pathlib
import re
import sys

sys.dont_write_bytecode = True
HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

from PIL import ImageChops

from pixels import *

REPO = HERE.parents[1]
GREEN_BACKDROP = (60, 75, 62, 255)
WIDE, MARGIN, SCALE = 236, 30, 3
TAG = re.compile(r'<shift:(-?\d+)>|<glyph:(\w+)>|([^<]+|<)')


def glyph_table(pack):
    """Every Nexo glyph of the pack: id -> texture path, ascent, height."""
    table = {}
    for path in sorted((pack.parent / 'glyphs').rglob('*.yml')):
        entry = None
        for line in path.read_text(encoding='utf-8').splitlines():
            if line and not line[0].isspace() and line.rstrip().endswith(':'):
                entry = table.setdefault(line.rstrip()[:-1], {})
            elif entry is not None and ':' in line:
                key, value = line.strip().split(':', 1)
                entry[key] = value.strip()
    return table


class Pack:
    def __init__(self, root):
        self.root = root
        self.glyphs = glyph_table(root)
        self.fonts, self.textures = {}, {}

    def texture(self, name):
        if name not in self.textures:
            ns, path = name.split(':')
            path = path.removesuffix('.png')
            file = self.root / 'assets' / ns / 'textures' / f'{path}.png'
            self.textures[name] = Image.open(file).convert('RGBA') if file.exists() else jar_image(f'assets/{ns}/textures/{path}.png')
        return self.textures[name]

    def font(self, name):
        """char -> (picture or None, advance, ascent) of a line font file."""
        if name not in self.fonts:
            ns, path = name.split(':')
            chars = {}
            for p in json.loads((self.root / 'assets' / ns / 'font' / f'{path}.json').read_text(encoding='utf-8'))['providers']:
                if p['type'] == 'space':
                    chars.update({c: (None, a, 0) for c, a in p['advances'].items()})
                    continue
                sheet = self.texture(p['file'])
                cw, ch = sheet.width // len(p['chars'][0]), sheet.height // len(p['chars'])
                scale = p.get('height', 8) / ch
                for j, row in enumerate(p['chars']):
                    for i, c in enumerate(row):
                        if c == '\0' or c in chars:
                            continue
                        glyph = sheet.crop((i * cw, j * ch, (i + 1) * cw, (j + 1) * ch))
                        box = glyph.getbbox()
                        wide = box[2] if box else 0
                        if scale != 1:
                            glyph = glyph.resize((round(cw * scale), round(ch * scale)), Image.NEAREST)
                        chars[c] = (glyph, int(0.5 + wide * scale) + 1, p['ascent'])
            self.fonts[name] = chars
        return self.fonts[name]


def tinted(im, colour):
    return ImageChops.multiply(im, Image.new('RGBA', im.size, colour))


def draw_title(pack, screen, title, ox, oy):
    """screen gets the title component as the client draws it at GUI (8, 6), (ox, oy) being the window's corner."""
    cursor = 8

    def place(im, ascent):
        x, y = ox + cursor, oy + 13 - ascent
        screen.alpha_composite(im, (x, y))

    def walk(part, font_name, colour):
        nonlocal cursor
        font_name = part.get('font', font_name)
        colour = hexed(part['color']) if 'color' in part else colour
        text = part.get('text', '')
        if font_name is None:
            for shift, glyph, plain in TAG.findall(text):
                if shift:
                    cursor += int(shift)
                elif glyph:
                    entry = pack.glyphs[glyph]
                    im = pack.texture(entry['texture'])
                    assert im.height == int(entry['height']), (glyph, 'is scaled')
                    place(im, int(entry['ascent']))
                    cursor += im.getbbox()[2] + 1
                else:
                    start = cursor
                    cursor = font().draw(screen, ox + cursor, oy + 6, plain, colour) - ox
                    assert cursor >= start
        else:
            chars = pack.font(font_name)
            for c in text:
                im, advance, ascent = chars[c]
                if im is not None:
                    place(tinted(im, colour), ascent)
                cursor += advance
        for child in part.get('extra', []):
            walk(child if isinstance(child, dict) else {'text': child}, font_name, colour)

    walk(title, None, (64, 64, 64, 255))


def hexed(colour):
    assert colour.startswith('#'), colour
    return tuple(int(colour[i:i + 2], 16) for i in (1, 3, 5)) + (255,)


def render(pack, state):
    """The same canvas as the approved pictures: the window on a green backdrop."""
    title, rows = state['title'], state['rows']
    background = re.search(r'<glyph:(\w+)>', json.dumps(title)).group(1)
    entry = pack.glyphs[background]
    high, top = int(entry['height']), 13 - int(entry['ascent'])
    screen = Image.new('RGBA', (WIDE, max(MARGIN + high + top + 24, MARGIN + 116 + 18 * rows + 24)), GREEN_BACKDROP)
    draw_title(pack, screen, title, MARGIN, MARGIN)
    return screen.convert('RGB')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('approved', type=pathlib.Path)
    parser.add_argument('names', nargs='*')
    parser.add_argument('--pack', default=os.environ.get('WIIC_PACK', REPO.parent / 'mysterria-resources' / 'pack'))
    parser.add_argument('--bare', action='store_true')
    args = parser.parse_args()
    pack = Pack(pathlib.Path(args.pack).resolve())
    out = REPO / 'build' / 'gui-check'
    out.mkdir(parents=True, exist_ok=True)
    files = sorted((REPO / 'build' / 'gui-titles').glob('*.json'))
    files = [f for f in files if not args.names or f.stem in args.names]
    assert files, 'no titles: run sh ./gradlew test first'
    failed, seen, unpictured = [], set(), []
    for file in files:
        states = json.loads(file.read_text(encoding='utf-8'))
        worst = 0
        for name, state in states.items():
            seen.add(name)
            if not (args.approved / f'{name}.png').exists():
                unpictured.append(name)
                continue
            drawn = render(pack, state)
            approved = Image.open(args.approved / f'{name}.png').convert('RGB')
            approved = approved.resize((approved.width // SCALE, approved.height // SCALE), Image.NEAREST)
            if approved.size != drawn.size:
                print(f'{name}: size {drawn.size} != approved {approved.size}')
                failed.append(name)
                continue
            bag = range(9 * state['rows'], 9 * state['rows'] + 36)
            for slot in () if args.bare else (*state['items'], *bag):
                x, y, _, _ = slot_rect(slot, state['rows'])
                box = (MARGIN + x + 1, MARGIN + y, MARGIN + x + 17, MARGIN + y + 18)
                approved.paste((0, 0, 0), box)
                drawn.paste((0, 0, 0), box)
            difference = ImageChops.difference(approved, drawn).convert('L').point(lambda v: 255 if v else 0)
            count = difference.histogram()[255]
            (out / f'{name}.png').unlink(missing_ok=True)
            worst = max(worst, count)
            if count:
                failed.append(name)
                sheet = Image.new('RGB', (drawn.width * 3 + 8, drawn.height), (255, 0, 255))
                for i, im in enumerate((approved, drawn, difference.convert('RGB'))):
                    sheet.paste(im, (i * (drawn.width + 4), 0))
                sheet.resize((sheet.width * SCALE, sheet.height * SCALE), Image.NEAREST).save(out / f'{name}.png')
                print(f'{name}: {count} pixels differ -> {out / name}.png')
        print(f'{file.stem}: {len(states)} states, worst {worst} pixels')
    left = sorted(p.stem for p in args.approved.glob('*.png') if p.stem not in seen)
    if unpictured:
        print(f'no approved picture for: {" ".join(unpictured)}')
    print(f'{len(seen) - len(unpictured)} states checked, {len(set(failed))} differ; {len(left)} approved pictures have no state yet')
    sys.exit(1 if failed else 0)


if __name__ == '__main__':
    main()
