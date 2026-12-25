"""How many, 6 rows: less and more at the sides of the block and its number, the ready amounts, then Back, the total and
Continue."""
import leather
from kit import Window
from leather import centred, cut, pic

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


def go_on():
    g = leather.button(52, 16, face=leather.GO)
    centred(g, 26, 4, 'Continue')
    return cut(g)


def window():
    w = Window('quantity')
    for i, amount in enumerate((1, 8, 64)):
        for key, mark in (('minus', '-'), ('plus', '+')):
            w.part(f'{key}_{amount}', step(f'{mark} {amount}', 'on'), 18 + 18 * i)
            w.part(f'{key}_{amount}_off', step(f'{mark} {amount}', 'off'), 18 + 18 * i)
    w.part('pick', cut(leather.plate(56, 52)), 18)
    for i, amount in enumerate((1, 16, 64, 320, 640)):
        for held in (False, True):
            w.part(f'preset_{amount}' + ('_held' if held else ''), preset(str(amount), held), 72 + 18 * (i // 3))
    w.part('type', leather.labelled(52, 'quill', 'Type'), 90)
    w.part('back', leather.sign(16, 16, pic('back_small')), 108)
    w.part('total', cut(leather.plate(90, 16)), 108)
    w.part('total_poor', cut(leather.plate(90, 16, dashed=leather.BAD)), 108)
    w.part('continue', go_on(), 108)
    w.big(36)
    w.words(59, 113)
    return w
