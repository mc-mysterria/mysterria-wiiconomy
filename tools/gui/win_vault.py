"""The vault, 4 to 6 rows in the three wallet themes: a card per coin, a tray of coins from the bag, a tray of what the
appraiser buys, and Back, the total and Tidy in the last row."""
import leather
from kit import Window
from leather import cut, pic

CARD = (52, 34)
LAST = (72, 90, 108)                  # the last row of a window of 4, 5 and 6 rows


def card(theme):
    g = leather.button(*CARD, theme)
    leather.centred(g, 26, 22, 'Take')
    return cut(g)


def tray(theme, rows):
    g = leather.plate(164, 18 * rows, theme)
    g.rect((19, 1, 1, 18 * rows - 2), leather.THEMES[theme][0][leather.S])
    return cut(g)


def tidy(theme):
    g = leather.button(52, 16, theme)
    im = pic('tidy')
    x = (52 - im.width - 2 - leather.wid('Tidy')) // 2
    g.paste(im, x, 2)
    leather.words(g, x + im.width + 2, 4, 'Tidy')
    return cut(g)


def empty(theme):
    g = leather.plate(160, 16, theme)
    leather.centred(g, 80, 4, 'Nothing here to put in or sell', leather.DIM, None)
    return cut(g)


def window():
    w = Window('vault')
    for theme, (hide, _) in leather.THEMES.items():
        if theme != 'bronze':
            for rows in (4, 5, 6):
                w.board(f'{theme}_{rows}', leather.board(rows, theme))
        w.part(f'card_{theme}', card(theme), 18)
        w.part(f'card_off_{theme}', cut(leather.button(*CARD, theme, state='off')), 18)
        for metal in ('coppet', 'lick', 'verldor'):
            w.part(f'none_{metal}_{theme}', leather.faded(pic(f'{metal}_big'), hide[leather.D], .55), 22)
        w.part(f'tray_1_{theme}', tray(theme, 1), 53, 71, 89)
        w.part(f'tray_2_{theme}', tray(theme, 2), 53, 71)
        w.part(f'empty_{theme}', empty(theme), 54)
        w.part(f'back_{theme}', leather.back(theme), *LAST)
        w.part(f'total_{theme}', cut(leather.plate(70, 16, theme)), *LAST)
        w.part(f'total_wide_{theme}', cut(leather.plate(124, 16, theme)), *LAST)
        w.part(f'tidy_{theme}', tidy(theme), *LAST)
    for metal in ('coppet', 'lick', 'verldor'):
        w.part(f'{metal}_big', pic(f'{metal}_big'), 22)
    w.part('put_in', pic('put_in'), 54)
    w.part('put_in_locked', pic('put_in_locked'), 54)
    w.part('scales', pic('scales'), 57, 75, 93)
    w.words(26, 41, 76, 77, 94, 95, 112)
    return w
