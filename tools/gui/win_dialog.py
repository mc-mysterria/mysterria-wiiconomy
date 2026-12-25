"""The one question both markets ask before money moves, 5 rows, or 4 without the purse: the goods and their terms on top,
the purse, then two buttons of four columns or three of three ("_narrow"). Dialog.java puts it together."""
import leather
from kit import Window
from leather import cut, pic

ROWS_5, ROWS_4 = 72, 54               # the y of the buttons


def button(width, word, sign, face, state='on'):
    g = leather.button(width, 34, face=face, state=state)
    im = pic(sign)
    y = 4 + (15 - im.height) // 2
    if state == 'off':
        lock = pic('padlock')
        x = (width - im.width - 3 - lock.width) // 2
        g.paste(leather.faded(im, leather.THEMES['bronze'][0][leather.D], .6), x, y)
        g.paste(lock, x + im.width + 3, 5)
    else:
        g.paste(im, (width - im.width) // 2, y)
    leather.centred(g, width // 2, 22, word, leather.DIM if state == 'off' else leather.CREAM)
    return cut(g)


def window():
    w = Window('dialog')
    w.part('goods', cut(leather.plate(52, 34)), 18)
    w.part('terms', cut(leather.plate(106, 34)), 18)
    w.part('purse', cut(leather.plate(160, 16)), 54)
    w.part('shard', pic('shard'), 37, 57)
    w.part('warn', pic('warn'), 22)
    w.part('chest', pic('chest'), 57)
    w.part('horn', pic('horn'), 57)
    for key, word in (('pay', 'Pay'), ('buy', 'Buy'), ('rent', 'Rent')):
        w.part(key, button(70, word, 'tick', leather.GO), ROWS_5)
        w.part(f'{key}_off', button(70, word, 'tick', leather.GO, 'off'), ROWS_5)
    w.part('give_up', button(70, 'Give up', 'tick', leather.GO), ROWS_4)
    w.part('cancel', button(70, 'Cancel', 'cross_small', leather.STOP), ROWS_4, ROWS_5)
    for key, word, sign in (('coins', 'Coins', 'coins'), ('shards', 'Shards', 'shard')):
        w.part(f'{key}_narrow', button(52, word, sign, leather.GO), ROWS_5)
        w.part(f'{key}_off_narrow', button(52, word, sign, leather.GO, 'off'), ROWS_5)
    w.part('cancel_narrow', button(52, 'Cancel', 'cross_small', leather.STOP), ROWS_5)
    w.words(24, 31, 39, 40, 59)
    return w
