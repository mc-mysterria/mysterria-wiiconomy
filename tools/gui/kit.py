"""What a window module (win_<name>.py) fills in, and how it becomes files: textures, glyphs, line fonts and the data
file the plugin reads. See docs/windows.md.

A window title is: one board glyph, overlay glyphs, words in line fonts. An overlay's height on the screen is baked into
its glyph, so there is one glyph per y a picture may stand at; x is free."""
import json
import re

from pixels import *

NS = 'wiic'
PREFIX = 'wiic_w_'
# Each window owns a block of characters (the end of CJK extension A, which nobody types here), so branches that add
# windows never move each other's. Inside a block a glyph keeps the character its yml entry already has.
BLOCKS = 'common vault dialog shop family goods quantity browse dealer stall'.split()
FIRST_CHAR, BLOCK_SIZE = 0x4800, 144


class Window:
    def __init__(self, name):
        assert name in BLOCKS, f'{name} has no character block: add it to kit.BLOCKS'
        self.name = name
        self.boards, self.parts = {}, {}
        self.lines, self.bigs = set(), set()

    def board(self, key, g):
        """A finished board: leather.board(rows, theme)."""
        self.boards[key] = g

    def part(self, name, im, *ys):
        """An overlay and every y it may stand at."""
        assert re.fullmatch(r'[a-z0-9_]+', name), name
        assert ys and name not in self.parts, (self.name, name)
        self.parts[name] = (im, sorted(set(ys)))

    def words(self, *ys):
        """The y of every line of words (the top of the capitals); each brings the line of its shadow."""
        self.lines.update(ys, (y + 1 for y in ys))

    def plain(self, *ys):
        """The same for words without a shadow."""
        self.lines.update(ys)

    def big(self, *ys):
        """The y of every number printed at twice the size, with its shadow."""
        self.bigs.update(ys)


# ---------------------------------------------------------------- writing
def yml_entries(path):
    """{glyph id: char or None} of a Nexo glyph file."""
    out, key = {}, None
    for line in path.read_text(encoding='utf-8').splitlines():
        if line and not line[0].isspace() and not line.startswith('#') and line.rstrip().endswith(':'):
            key = line.rstrip()[:-1]
            out[key] = None
        elif key and line.strip().startswith('char:'):
            c = line.split(':', 1)[1].strip().strip('"\'')
            out[key] = chr(int(c[2:], 16)) if c.startswith('\\u') else c
    return out


def write_json(path, body):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(body), encoding='utf-8', newline='\n')


def write_line_font(pack, y):
    """The game's own letters moved to y: one font per line of words."""
    providers = [{'type': 'space', 'advances': {' ': 4}}]
    providers += [{**p, 'ascent': p['ascent'] - (y - 6)} for p in font_providers()]
    write_json(pack / 'assets' / NS / 'font' / f'y{y}.json', {'providers': providers})


def write_big_font(pack, y):
    """The game's digits at twice the size, their top at y."""
    ascii_ = next(p for p in font_providers() if p['file'].endswith('ascii.png'))
    write_json(pack / 'assets' / NS / 'font' / f'b{y}.json', {'providers': [{**ascii_, 'height': 16, 'ascent': 13 - y}]})


def write(w, pack, data_dir):
    """Everything of one window. pack: mysterria-resources/pack; data_dir: the plugin's resources/gui/art."""
    folder = pack / 'assets' / NS / 'textures' / 'gui' / 'win' / w.name
    folder.mkdir(parents=True, exist_ok=True)
    for old in folder.glob('*.png'):
        old.unlink()
    glyphs, data = {}, []            # id -> (texture, ascent, height)

    for key, g in sorted(w.boards.items()):
        im, ox, oy = g.board()
        assert (ox, im.width) == (7, 190) and im.height <= 256, (w.name, key, ox, im.size)
        im.save(folder / f'{key}.png')
        glyphs[f'{PREFIX}{w.name}_{key}'] = (key, 13 + oy, im.height)
        data.append(f'board {key} {g.rows} {im.width}')

    for name, (im, ys) in sorted(w.parts.items()):
        box = im.getbbox()
        assert box, (w.name, name, 'is empty')
        ink = box[2]                                    # a glyph's advance ends at its last drawn column
        height = max(im.height, 13 - ys[0])             # the client refuses ascent > height
        assert ink <= 256 and height <= 256, (w.name, name, ink, height)
        texture = canvas(ink, height)
        texture.paste(im.crop((0, 0, ink, im.height)), (0, 0))
        texture.save(folder / f'{name}.png')
        glyphs.update({f'{PREFIX}{w.name}_{name}_{y}': (name, 13 - y, height) for y in ys})
        data.append(f"part {name} {im.width} {im.height} {ink} {','.join(map(str, ys))}")

    for y in sorted(w.lines):
        write_line_font(pack, y)
        data.append(f'line {y}')
    for y in sorted(w.bigs):
        write_big_font(pack, y)
        write_big_font(pack, y + 2)
        data.append(f'big {y}')
    write_glyphs(w.name, pack.parent / 'glyphs', glyphs)
    data_dir.mkdir(parents=True, exist_ok=True)
    (data_dir / f'{w.name}.txt').write_text('\n'.join(data) + '\n', encoding='utf-8', newline='\n')
    return len(glyphs)


def write_glyphs(window, folder, glyphs):
    """glyphs/wiic_<window>.yml. The file that is already there is the table of characters."""
    path = folder / f'{NS}_{window}.yml'
    kept = yml_entries(path) if path.exists() else {}
    taken = {}
    for other in sorted(folder.rglob('*.yml')):
        if other != path:
            for gid, char in yml_entries(other).items():
                taken[gid] = taken[char] = other.name
    first = FIRST_CHAR + BLOCKS.index(window) * BLOCK_SIZE
    block = [chr(c) for c in range(first, first + BLOCK_SIZE)]
    chars = {gid: c for gid, c in kept.items() if gid in glyphs and c in block}
    assert len(set(chars.values())) == len(chars), f'{path.name}: two glyphs share a character (a bad merge?)'
    free = (c for c in block if c not in chars.values())
    out = []
    for gid in sorted(glyphs):
        texture, ascent, height = glyphs[gid]
        char = chars.get(gid) or next(free, None)
        assert char, f'{window}: more than {BLOCK_SIZE} glyphs'
        assert gid not in taken, f'{gid} is in {taken[gid]}'
        assert char not in taken, f'{gid}: U+{ord(char):04X} is in {taken[char]}'
        out.append(f'{gid}:\n  texture: {NS}:gui/win/{window}/{texture}\n  ascent: {ascent}\n  height: {height}\n  char: {char}\n')
    path.write_text('# generated by mysterria-wiiconomy/tools/gui/art.py, do not edit by hand\n' + ''.join(out),
                    encoding='utf-8', newline='\n')
