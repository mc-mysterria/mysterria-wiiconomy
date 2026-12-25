"""The families of one kind of block, 2 to 4 rows: the real items on one tray, then Back and the purse."""
import leather
from kit import Window
from leather import cut


def tray(rows):
    g = leather.plate(164, 18 * rows)
    for row in range(rows):
        g.rect((1, 18 * row + 17, 162, 1), leather.THEMES['bronze'][0][leather.S])
    return cut(g)


def window():
    w = Window('family')
    for rows in (1, 2, 3):
        w.part(f'tray_{rows}', tray(rows), 17)
    w.part('purse', cut(leather.plate(124, 16)), 36, 54, 72)
    w.words(41, 59, 77)
    return w
