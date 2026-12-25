"""What more than one window prints: the bronze boards and the small signs that stand beside numbers. A window that needs
one of these signs at another y adds it to its own module; Java looks there first."""
import leather
from kit import Window


def window():
    w = Window('common')
    for rows in range(2, 7):
        w.board(f'bronze_{rows}', leather.board(rows))
    for metal in ('coppet', 'lick', 'verldor'):
        w.part(metal, leather.pic(metal), 22, 23, 30, 40, 58, 59, 75, 76, 93, 94, 95, 111, 112)
    w.part('wallet', leather.pic('wallet'), 38, 56, 58, 74, 92, 93, 94, 110)
    w.part('tag', leather.pic('tag'), 23, 30, 111)
    w.part('clock', leather.pic('clock'), 29, 36, 55, 73, 109)
    w.part('padlock', leather.pic('padlock'), 22, 77, 90)
    w.part('back', leather.back(), 36, 54, 72, 90, 108)
    return w
