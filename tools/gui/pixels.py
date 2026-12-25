"""The drawing primitives of the window art (docs/windows.md): GUI geometry, the canvas and the game's own
letters. From the custom-gui skill's guikit, as mysterria-raids keeps them, so the art builds from this repo alone."""
import io
import json
import os
import random
import sys
import zipfile

from PIL import Image, ImageFilter

PAD = 160                       # working margin around the GUI box on the uncropped canvas
O, D, S, B, L, H = range(6)     # ramp index: outline, dark, shadow, base, light, highlight


def ramp(*hexes):
    return tuple(tuple(int(h[i:i + 2], 16) for i in (1, 3, 5)) + (255,) for h in hexes)


# ---------------------------------------------------------------- geometry
def cell(slot):
    """The 18x18 frame of chest slot `slot` (the item itself is the 16x16 inside it)."""
    return (7 + 18 * (slot % 9), 17 + 18 * (slot // 9), 18, 18)


def slot_rect(slot, rows):
    """Like cell(), but slots 9*rows and up are the player-inventory area a full window covers: lower row 0 starts at
    9*rows, the hotbar at 9*rows + 27 (4px further down, as the client draws it)."""
    if slot < 9 * rows:
        return cell(slot)
    r, c = divmod(slot - 9 * rows, 9)
    return (7 + 18 * c, 30 + 18 * rows + 18 * r + (4 if r == 3 else 0), 18, 18)


def full_board(rows):
    """A board that also covers the player's bag: with outline() every window is 190 wide."""
    return (-6, -1, 188, 116 + 18 * rows)


def canvas(w, h):
    return Image.new('RGBA', (w, h), (0, 0, 0, 0))


def lerp(c1, c2, t):
    return tuple(round(a + (b - a) * t) for a, b in zip(c1[:3], c2[:3])) + (255,)


# ---------------------------------------------------------------- the game's letters
_jar = None


def jar():
    global _jar
    if _jar is None:
        path = os.environ.get('MC_CLIENT_JAR')
        if not path:
            sys.exit('set MC_CLIENT_JAR to a Minecraft client jar')
        _jar = zipfile.ZipFile(path)
    return _jar


def jar_image(path):
    return Image.open(io.BytesIO(jar().read(path))).convert('RGBA')


def font_providers():
    """The bitmap providers of the game's default font."""
    return [p for p in json.loads(jar().read('assets/minecraft/font/include/default.json'))['providers']
            if p['type'] == 'bitmap']


class McFont:
    """The default font's bitmap glyphs, measured the way the client measures them."""

    def __init__(self):
        self.g = {' ': (None, 4, 7)}
        for p in font_providers():
            ns, path = p['file'].split(':')
            img = jar_image(f'assets/{ns}/textures/{path}')
            rows = p['chars']
            cw, ch = img.width // len(rows[0]), img.height // len(rows)
            for j, row in enumerate(rows):
                for i, c in enumerate(row):
                    if c == '\0' or c in self.g:
                        continue
                    gl = img.crop((i * cw, j * ch, (i + 1) * cw, (j + 1) * ch))
                    bb = gl.getbbox()
                    self.g[c] = (gl, (bb[2] if bb else 0) + 1, p['ascent'])

    def width(self, s):
        """Advance of s in GUI pixels; the visual width is one less."""
        return sum(self.g.get(c, (None, 6, 7))[1] for c in s)

    def draw(self, im, x, y, s, color, shadow=None):
        """Draw s with its line top at (x, y), where the client puts a title."""
        for c in s:
            gl, adv, asc = self.g.get(c, (None, 6, 7))
            if gl is not None:
                for sx, col in ((1, shadow), (0, color)):
                    if col is None:
                        continue
                    tinted = Image.new('RGBA', gl.size, col)
                    tinted.putalpha(gl.getchannel('A'))
                    im.alpha_composite(tinted, (x + sx, y + 7 - asc + sx))
            x += adv
        return x


_font = None


def font():
    global _font
    _font = _font or McFont()
    return _font


def wid(s):
    """The visual width of s."""
    return font().width(s) - 1


# ---------------------------------------------------------------- the canvas
class Gui:
    """A window drawing in GUI coordinates (0, 0 = the top left of a chest window)."""

    def __init__(self, rows, seed=1):
        self.rows = rows
        self.rng = random.Random(seed)
        self.img = canvas(176 + 2 * PAD, 114 + 18 * rows + 2 * PAD)

    def rect(self, r, c):
        x, y, w, h = r
        if w > 0 and h > 0:
            self.img.paste(c, (x + PAD, y + PAD, x + w + PAD, y + h + PAD))

    def px(self, x, y, c):
        self.img.putpixel((x + PAD, y + PAD), c)

    def paste(self, im, x, y):
        self.img.alpha_composite(im, (x + PAD, y + PAD))

    def text(self, x, y, s, color, shadow=None):
        font().draw(self.img, x + PAD, y + PAD, s, color, shadow)

    def border(self, r, c, round_=True):
        x, y, w, h = r
        i = 1 if round_ else 0
        self.rect((x + i, y, w - 2 * i, 1), c)
        self.rect((x + i, y + h - 1, w - 2 * i, 1), c)
        self.rect((x, y + i, 1, h - 2 * i), c)
        self.rect((x + w - 1, y + i, 1, h - 2 * i), c)
        if round_:
            for cx, cy in ((x + 1, y + 1), (x + w - 2, y + 1), (x + 1, y + h - 2), (x + w - 2, y + h - 2)):
                self.px(cx, cy, c)

    def bevel(self, r, rp):
        """1px light and shadow edges just inside r."""
        x, y, w, h = r
        self.rect((x + 2, y + 1, w - 4, 1), rp[H])
        self.rect((x + 1, y + 2, 1, h - 4), rp[H])
        self.rect((x + 2, y + h - 2, w - 4, 1), rp[S])
        self.rect((x + w - 2, y + 2, 1, h - 4), rp[S])

    def pocket(self, r, rp):
        """An inset slot of the player's bag."""
        x, y, w, h = r
        self.rect(r, rp[S])
        self.rect((x, y, w - 1, 1), rp[D])
        self.rect((x, y, 1, h - 1), rp[D])
        self.rect((x + 1, y + h - 1, w - 1, 1), rp[H])
        self.rect((x + w - 1, y + 1, 1, h - 1), rp[H])

    def shade(self, r, k):
        """Darkens what is already drawn in r."""
        part = self.crop(r)
        dark = Image.eval(part.convert('RGB'), lambda v: int(v * k)).convert('RGBA')
        dark.putalpha(part.getchannel('A'))
        self.img.paste(dark, (r[0] + PAD, r[1] + PAD))

    def dashed(self, r, c, step=2):
        x, y, w, h = r
        for i in range(1, w - 1, step):
            self.px(x + i, y, c)
            self.px(x + i, y + h - 1, c)
        for j in range(1, h - 1, step):
            self.px(x, y + j, c)
            self.px(x + w - 1, y + j, c)

    def outline(self, c=(0, 0, 0, 255)):
        """1px outline around everything drawn so far."""
        grown = self.img.getchannel('A').filter(ImageFilter.MaxFilter(3))
        ring = Image.composite(Image.new('RGBA', self.img.size, c), canvas(*self.img.size), grown)
        ring.alpha_composite(self.img)
        self.img = ring

    def crop(self, r):
        x, y, w, h = r
        return self.img.crop((x + PAD, y + PAD, x + w + PAD, y + h + PAD))

    def board(self):
        """(picture, ox, oy): everything drawn, and how far it reaches left of and above the GUI's origin."""
        bb = self.img.getbbox()
        return self.img.crop(bb), PAD - bb[0], PAD - bb[1]
