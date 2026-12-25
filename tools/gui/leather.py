"""The look every WIIC window shares (docs/windows.md): the open bronze wallet as a board, sunk plates for facts, raised
leather tags for buttons. Colours and measures are the approved drawings'. Coordinates are GUI pixels."""
import pathlib

from pixels import *

PICTURES = pathlib.Path(__file__).resolve().parent / 'pictures'

CREAM, DIM, BAD = (255, 249, 230, 255), (156, 128, 112, 255), (255, 138, 118, 255)
SHADOW = (24, 10, 8, 255)                                        # one pixel right of and under every printed word
BRASS = ramp('#2c1b07', '#6a4713', '#9c7022', '#c99a38', '#e6c164', '#fbe9a8')
SHELF = ramp('#1f120b', '#43261a', '#663a22', '#8a522e', '#a86b3c', '#c98c55')

# a wallet theme: the leather of the board, the face of a button
THEMES = dict(
    bronze=(ramp('#1e0e11', '#3c1d23', '#512c2f', '#633a3a', '#835656', '#a47676'),
            ramp('#24120a', '#54301c', '#784828', '#945e34', '#b47c48', '#d8a468')),
    golden=(ramp('#2c1204', '#5c2a10', '#7a3e18', '#a8682e', '#c88a48', '#e8b474'),
            ramp('#24100a', '#3c1c10', '#56281a', '#6e3622', '#8c4a30', '#b06a46')),
    black=(ramp('#07080c', '#171922', '#222533', '#2e3245', '#474d66', '#69718c'),
           ramp('#10141c', '#2a3140', '#3b4456', '#4c566b', '#677288', '#8c98ae')))
TRIM = ramp('#0b2416', '#25523b', '#20653c', '#20653c', '#14a02e', '#3fc35a')
STRAP = ramp('#141414', '#262626', '#333333', '#404040', '#565656', '#6e6e6e')
SNAP = ramp('#3a3a3a', '#555555', '#8b8b8b', '#acacac', '#c6c6c6', '#ffffff')
GO = ramp('#08200e', '#154a22', '#1f6a30', '#2a8340', '#45a656', '#86d488')         # the face of yes
STOP = ramp('#26080a', '#5c1416', '#86201f', '#a92e2a', '#cf5046', '#f09a86')       # the face of no and of harm


def pic(name):
    return Image.open(PICTURES / f'{name}.png').convert('RGBA')


def faded(im, colour, t):
    """A symbol sunk towards `colour`: nothing there, or a button that refuses."""
    out = Image.blend(im, Image.new('RGBA', im.size, colour), t)
    out.putalpha(im.getchannel('A'))
    return out


# ---------------------------------------------------------------- the board
def grain(g, r, c, fleck, k):
    x, y, w, h = r
    g.rect(r, c)
    for j in range(h):
        for i in range(w):
            if g.rng.random() < k:
                g.px(x + i, y + j, fleck)


def stitch_h(g, x0, x1, y, c):
    for x in range(x0, x1 + 1):
        if x % 3 != 2:
            g.px(x, y, c)


def stitch_v(g, x, y0, y1, c):
    for y in range(y0, y1 + 1):
        if y % 3 != 2:
            g.px(x, y, c)


def board(rows, theme='bronze'):
    """The whole window without anything on it: title strip, pocket, strap with clasp, the player's bag."""
    hide = THEMES[theme][0]
    g = Gui(rows, seed=17 + rows)
    x, y, w, h = b = full_board(rows)
    grain(g, b, hide[B], hide[L], .035)
    g.border(b, hide[O])
    g.bevel(b, hide)
    stitch_h(g, x + 3, x + w - 4, y + 3, hide[H])
    stitch_h(g, x + 3, x + w - 4, y + h - 4, hide[L])
    stitch_v(g, x + 3, y + 3, y + h - 4, hide[L])
    stitch_v(g, x + w - 4, y + 3, y + h - 4, hide[L])
    g.rect((x + 5, y + 5, w - 10, h - 10), hide[D])
    g.rect((x + 6, y + 6, w - 12, h - 12), hide[B])
    x, w = x + 6, w - 12
    top = 17 + 18 * rows
    grain(g, (x, 5, w, 10), hide[D], hide[S], .05)
    g.rect((x, 15, w, 1), TRIM[S])
    g.rect((x, 16, w, 1), TRIM[D])
    grain(g, (x + 2, 17, w - 4, top - 17), hide[D], hide[S], .03)
    g.rect((x + 2, 17, 1, top - 17), hide[O])
    g.rect((x + w - 3, 17, 1, top - 17), hide[L])
    g.rect((x, top, w, 1), hide[L])
    # the client writes "Inventory" here in 0x404040: a strap of that very colour hides it
    g.rect((x, top + 2, w, 10), STRAP[B])
    g.rect((x, top + 1, w, 1), STRAP[L])
    stitch_h(g, x + 1, x + w - 2, top + 2, STRAP[H])
    stitch_h(g, x + 1, x + w - 2, top + 11, STRAP[S])
    g.rect((x, top + 12, w, 1), hide[D])
    for slot in range(9 * rows, 9 * rows + 36):
        g.pocket(slot_rect(slot, rows), hide)
    stitch_h(g, x + 1, x + w - 2, top + 69, hide[L])
    clasp(g, top, hide)
    g.outline()
    return g


def clasp(g, top, hide):
    x, y, w, h = r = 156, top, 26, 13
    g.shade((x + 1, y + h, w - 1, 1), .6)
    g.rect(r, hide[B])
    g.border(r, hide[O])
    g.rect((x + 1, y + 1, w - 2, 1), hide[L])
    stitch_h(g, x + 3, x + w - 3, y + 2, hide[H])
    stitch_h(g, x + 3, x + w - 3, y + h - 3, hide[L])
    px, py = x + 8, y + 6
    g.rect((px - 1, py - 2, 3, 5), SNAP[B])
    g.rect((px - 2, py - 1, 5, 3), SNAP[B])
    g.rect((px - 1, py - 2, 2, 1), SNAP[H])


# ---------------------------------------------------------------- pieces: each returns a picture to register as a part
def piece(w, h):
    """A drawing board of its own for one part; its corner is GUI (0, 0)."""
    g = Gui(6)
    g.size = (0, 0, w, h)
    return g


def cut(g):
    return g.crop(g.size)


def plate(w, h, theme='bronze', dashed=None):
    """Sunk leather for facts: no light edge above, so it never looks like a button."""
    hide = THEMES[theme][0]
    g = piece(w, h)
    g.rect((1, 0, w - 2, h), hide[O])
    g.rect((0, 1, w, h - 2), hide[O])
    g.rect((1, h - 1, w - 2, 1), hide[L])
    g.rect((w - 1, 1, 1, h - 2), hide[S])
    g.rect((1, 1, w - 2, h - 2), lerp(hide[O], hide[D], .45))
    if dashed:
        g.dashed((0, 0, w, h), dashed, step=3)
    return g


def button(w, h, theme='bronze', face=None, state='on'):
    """A raised tag, one row taller than h for its shadow. 'off' is sunk and dashed, 'held' pressed in with a bright edge."""
    hide, own = THEMES[theme]
    f = face or own
    g = piece(w, h + 1)
    if state == 'off':
        g.rect((0, 0, w, h), hide[O])
        g.rect((1, 1, w - 2, h - 2), lerp(hide[O], hide[B], .35))
        g.dashed((0, 0, w, h), hide[L])
        return g
    g.rect((1, h, w - 2, 1), hide[O])
    g.rect((1, 0, w - 2, h), f[O])
    g.rect((0, 1, w, h - 2), f[O])
    g.rect((1, 1, w - 2, h - 2), f[B])
    g.rect((1, 1, w - 2, 1), f[H])
    g.rect((1, 2, 1, h - 3), f[L])
    g.rect((w - 2, 2, 1, h - 3), f[S])
    g.rect((1, h - 3, w - 2, 2), f[D])
    if state == 'held':
        g.rect((1, 1, w - 2, h - 2), f[D])
        g.rect((2, 2, w - 4, h - 4), f[S])
        g.border((0, 0, w, h), BRASS[L], round_=False)
    return g


def words(g, x, y, s, colour=CREAM, shadow=SHADOW):
    g.text(x, y, s, colour, shadow)


def centred(g, cx, y, s, colour=CREAM, shadow=SHADOW):
    words(g, cx - wid(s) // 2, y, s, colour, shadow)


def middle(g, im, r, dy=0):
    """A picture in the middle of r, `dy` lower."""
    x, y, w, h = r
    g.paste(im, x + (w - im.width) // 2, y + (h - im.height) // 2 + dy)


def sign(w, h, im, theme='bronze', face=None, state='on', dy=0):
    """A button with nothing but a symbol, pale where the button is off."""
    g = button(w, h, theme, face, state)
    middle(g, faded(im, THEMES[theme][0][L], 1) if state == 'off' else im, (0, 0, w, h), dy)
    return cut(g)


def labelled(w, symbol, word, theme='bronze', gap=4):
    """A one-row button with a symbol and a word."""
    g = button(w, 16, theme)
    im = pic(symbol)
    x = (w - im.width - gap - wid(word)) // 2
    g.paste(im, x, 2)
    words(g, x + im.width + gap, 4, word)
    return cut(g)


def back(theme='bronze'):
    """The one-row Back button every window has at columns 0-1 of its last row."""
    return sign(34, 16, pic('back_small'), theme)
