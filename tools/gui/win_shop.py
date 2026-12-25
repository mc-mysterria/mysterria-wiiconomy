"""The Builders' Market, 6 rows: seven kinds of block and the search as cards, the purse, the price index and Close."""
import leather
from kit import Window
from leather import cut, middle, pic

CARDS = (('wood', 'log'), ('stone', 'stone'), ('color', 'colours'), ('nature', 'grass'),
         ('nether_end', 'nether_end'), ('decoration', 'lantern'), ('misc', 'misc'), ('search', 'lens'))


def button(w, h, picture, face=None):
    g = leather.button(w, h, face=face)
    middle(g, pic(picture), (0, 0, w, h), -1)
    return cut(g)


def window():
    w = Window('shop')
    for i, (key, picture) in enumerate(CARDS):
        w.part(key, button(34, 34, picture), 18 + 36 * (i // 4))
    w.part('purse', cut(leather.plate(88, 34)), 90)
    index = leather.plate(52, 34)
    leather.centred(index, 26, 6, 'Prices')
    w.part('index', cut(index), 90)
    w.part('close', button(16, 34, 'cross_small', leather.STOP), 90)
    w.words(112)
    return w
