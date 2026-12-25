"""The Builders' Market, 6 rows: seven kinds of block and the search as cards, the purse, the price index and Close."""
import leather
from kit import Window
from leather import cut, pic, sign

CARDS = (('wood', 'log'), ('stone', 'stone'), ('color', 'colours'), ('nature', 'grass'),
         ('nether_end', 'nether_end'), ('decoration', 'lantern'), ('misc', 'misc'), ('search', 'lens'))


def window():
    w = Window('shop')
    for i, (key, picture) in enumerate(CARDS):
        w.part(key, sign(34, 34, pic(picture), dy=-1), 18 + 36 * (i // 4))
    w.part('purse', cut(leather.plate(88, 34)), 90)
    index = leather.plate(52, 34)
    leather.centred(index, 26, 6, 'Prices')
    w.part('index', cut(index), 90)
    w.part('close', sign(16, 34, pic('cross_small'), face=leather.STOP, dy=-1), 90)
    w.words(112)
    return w
