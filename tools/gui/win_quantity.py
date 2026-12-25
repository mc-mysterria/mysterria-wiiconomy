"""How many, 6 rows: less and more at the sides of the block and its number, the ready amounts, then Back, the total and
Continue."""
import leather
from kit import Window
from leather import centred, cut, middle, pic

PALE = leather.ramp('#2a1a0c', '#8a6a42', '#b89866', '#d6bb8a', '#ead3a2', '#faeecb')
INK = (58, 34, 14, 255)


def step(word, state):
    g = leather.button(51, 16, state=state)
    centred(g, 25, 4, word, leather.DIM if state == 'off' else leather.CREAM)
    return cut(g)


def preset(amount, held):
    g = leather.button(52, 16, face=PALE, state='held' if held else 'on')
    centred(g, 26, 4, amount, leather.CREAM if held else INK, leather.SHADOW if held else None)
    return cut(g)


def type_it():
    g = leather.button(52, 16)
    quill = pic('quill')
    x = (52 - quill.width - 4 - leather.wid('Type')) // 2
    g.paste(quill, x, 2)
    leather.words(g, x + quill.width + 4, 4, 'Type')
    return cut(g)


def back():
    g = leather.button(16, 16)
    middle(g, pic('back_small'), (0, 0, 16, 16))
    return cut(g)


def go_on():
    g = leather.button(52, 16, face=leather.GO)
    centred(g, 26, 4, 'Continue')
    return cut(g)


def window():
    w = Window('quantity')
    for i, amount in enumerate((1, 8, 64)):
        for key, sign in (('minus', '-'), ('plus', '+')):
            w.part(f'{key}_{amount}', step(f'{sign} {amount}', 'on'), 18 + 18 * i)
            w.part(f'{key}_{amount}_off', step(f'{sign} {amount}', 'off'), 18 + 18 * i)
    w.part('pick', cut(leather.plate(56, 52)), 18)
    for i, amount in enumerate((1, 16, 64, 320, 640)):
        for held in (False, True):
            w.part(f'preset_{amount}' + ('_held' if held else ''), preset(str(amount), held), 72 + 18 * (i // 3))
    w.part('type', type_it(), 90)
    w.part('back', back(), 108)
    w.part('total', cut(leather.plate(90, 16)), 108)
    w.part('total_poor', cut(leather.plate(90, 16, dashed=leather.BAD)), 108)
    w.part('continue', go_on(), 108)
    w.big(36)
    w.words(59, 113)
    return w
