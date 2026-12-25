"""The blocks of one family or search, 4 or 6 rows: one or two shelves of real items with their prices under them, then
Back, the purse with the unit of those prices, and the page keys when there is more than one page."""
import leather
from kit import Window
from leather import cut, middle, pic

DECK = (54, 90)                       # the y of the last two rows under one shelf and under two


def shelf():
    g = leather.plate(164, 36)
    g.rect((3, 18, 158, 1), leather.SHELF[leather.H])
    g.rect((3, 19, 158, 2), leather.SHELF[leather.B])
    g.rect((3, 21, 158, 1), leather.SHELF[leather.D])
    return cut(g)


def key(w, picture, state='on', dy=-1):
    g = leather.button(w, 34, state=state)
    middle(g, picture, (0, 0, w, 34), dy)
    return cut(g)


def window():
    w = Window('goods')
    w.part('shelf', shelf(), 17, 53)
    w.part('back_wide', key(34, pic('back')), *DECK)
    # without its shadow the arrow leaves 2 px of leather on each side
    w.part('back_narrow', key(16, pic('back_small').crop((0, 0, 12, 9)), dy=0), *DECK)
    w.part('purse_wide', cut(leather.plate(124, 34)), *DECK)
    w.part('purse_narrow', cut(leather.plate(106, 34)), *DECK)
    for name, sign in (('previous', 'left'), ('next', 'right')):
        w.part(name, key(16, pic(sign)), *DECK)
        w.part(f'{name}_off', key(16, leather.faded(pic(sign), leather.THEMES['bronze'][0][leather.L], 1), 'off'), *DECK)
    w.plain(42, 78)
    w.words(60, 76, 96, 112)
    return w
