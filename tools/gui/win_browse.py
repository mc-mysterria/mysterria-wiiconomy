"""The shelves of the Underground Market, 3 to 6 rows: a tab per kind of goods, up to four rows of nine offers, and Back,
search, sort and the two arrows in the last row. Without Back or arrows search and sort widen."""
import leather
from kit import Window
from leather import cut, pic

BRONZE, FACE = leather.THEMES['bronze']
LAST = (54, 72, 90, 108)              # the buttons under 1, 2, 3 and 4 rows of offers
TABS = dict(all='t_all', weapons='t_sword', tools='t_pick', armor='t_armor', consumables='t_potion', blocks='t_blocks',
            misc='t_misc', beyonder='t_beyonder')


def tab(sign, lit):
    """The open tab is a lit flap that runs into the shelf."""
    g = leather.piece(18, 18)
    if lit:
        g.rect((0, 0, 18, 18), leather.BRASS[leather.O])
        g.rect((1, 1, 16, 17), leather.BRASS[leather.L])
        g.rect((2, 2, 14, 16), FACE[leather.L])
    else:
        g.rect((1, 2, 16, 15), BRONZE[leather.O])
        g.rect((2, 3, 14, 13), BRONZE[leather.B])
        g.rect((2, 3, 14, 1), BRONZE[leather.L])
    leather.middle(g, pic(sign), (0, 0, 18, 18))
    return cut(g)


def shelf(rows, words=None):
    g = leather.plate(164, 18 * rows)
    for row in range(rows):
        g.rect((3, 18 * row + 17, 158, 1), BRONZE[leather.S])
    if words:
        leather.centred(g, 82, 5, words, leather.DIM, None)
    return cut(g)


def search(width, words):
    g = leather.button(width, 16)
    lens = pic('lens_small')
    if words:
        x = (width - lens.width - 4 - leather.wid('Search')) // 2
        g.paste(lens, x, 2)
        leather.words(g, x + lens.width + 4, 4, 'Search')
    else:
        leather.middle(g, lens, (0, 0, width, 16))
    return cut(g)


def sort(width, sign):
    g = leather.button(width, 16)
    bars, badge = pic('sort_bars'), pic(sign)
    x = (width - bars.width - 4 - badge.width) // 2
    g.paste(bars, x, (16 - bars.height) // 2 - 1)
    g.paste(badge, x + bars.width + 4, (16 - badge.height) // 2)
    return cut(g)


def arrow(sign, state='on'):
    g = leather.button(16, 16, state=state)
    im = pic(sign)
    leather.middle(g, im if state == 'on' else leather.faded(im, BRONZE[leather.L], 1), (0, 0, 16, 16))
    return cut(g)


def window():
    w = Window('browse')
    for name, sign in TABS.items():
        w.part(f'tab_{name}', tab(sign, False), 17)
        w.part(f'tab_{name}_open', tab(sign, True), 17)
    for rows in (1, 2, 3, 4):
        w.part(f'shelf_{rows}', shelf(rows), 35)
    w.part('empty', shelf(1, 'No offers here'), 35)
    w.part('search_34', search(34, False), *LAST)
    for width in (70, 88):
        w.part(f'search_{width}', search(width, True), *LAST)
    for width in (52, 70):
        for key, sign in (('newest', 'clock'), ('cheapest', 'cheapest')):
            w.part(f'sort_{key}_{width}', sort(width, sign), *LAST)
    for sign in ('left', 'right'):
        w.part(sign, arrow(sign), *LAST)
        w.part(f'{sign}_off', arrow(sign, 'off'), *LAST)
    return w
