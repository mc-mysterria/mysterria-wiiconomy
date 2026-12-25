"""The renter's own stall, 5 rows: the stall and its rent time, the purse beside Give up, and under a seam Back and Pay rent."""
import leather
from kit import Window
from leather import cut, pic

BRONZE = leather.THEMES['bronze'][0]


def overdue():
    g = leather.plate(106, 34)
    g.border(g.size, leather.BAD)
    return cut(g)


def seam():
    g = leather.piece(160, 1)
    for x in range(160):
        if (x + 8) % 3 != 2:
            g.px(x, 0, BRONZE[leather.L])
    return cut(g)


def give_up():
    g = leather.button(52, 15, face=leather.STOP)
    leather.centred(g, 26, 4, 'Give up')
    return cut(g)


def back():
    g = leather.button(34, 31)
    leather.middle(g, pic('back'), (0, 0, 34, 31), dy=-1)
    return cut(g)


def pay(state):
    g = leather.button(124, 31, face=leather.GO, state=state)
    leather.centred(g, 62, 5, 'Pay rent', leather.DIM if state == 'off' else leather.CREAM)
    return cut(g)


def window():
    w = Window('stall')
    w.part('stall', cut(leather.plate(52, 34)), 18)
    w.part('time', cut(leather.plate(106, 34)), 18)
    w.part('time_soon', cut(leather.plate(106, 34, dashed=leather.BAD)), 18)
    w.part('time_overdue', overdue(), 18)
    for sign in ('clock', 'warn', 'run_out'):
        w.part(sign, pic(sign), 35 - pic(sign).height // 2)
    w.part('purse', cut(leather.plate(106, 16)), 54)
    w.part('give_up', give_up(), 54)
    w.part('seam', seam(), 72)
    w.part('back_big', back(), 75)
    w.part('pay', pay('on'), 75)
    w.part('pay_off', pay('off'), 75)
    w.words(24, 39, 40, 59, 94)
    return w
