"""The Curio Dealer, 2 to 6 rows: a price list of one button per offer, five to a page, and the next shipment below. Only
a list of more than five offers has the arrow and the shorter shipment plate beside it."""
import leather
from kit import Window
from leather import cut, pic

BRONZE = leather.THEMES['bronze'][0]
OFFERS = (18, 36, 54, 72, 90)
SHIPMENT = (36, 54, 72, 90, 108)      # the last row under 1 to 5 offers


def divider():
    g = leather.piece(1, 12)
    for y in range(12):
        if y % 3:
            g.px(0, y, BRONZE[leather.L])
    return cut(g)


def window():
    w = Window('dealer')
    w.part('offer', cut(leather.button(160, 16)), *OFFERS)
    w.part('offer_off', cut(leather.button(160, 16, state='off')), *OFFERS)
    w.part('shipment', cut(leather.plate(160, 16)), *SHIPMENT)
    w.part('shipment_short', cut(leather.plate(142, 16)), *SHIPMENT)
    w.part('clock', pic('clock'), *(y + 1 for y in SHIPMENT))
    w.part('divider', divider(), *(y + 2 for y in SHIPMENT))
    w.part('left', leather.sign(16, 16, pic('left')), *SHIPMENT)
    w.part('right', leather.sign(16, 16, pic('right')), SHIPMENT[-1])       # a page before another one is always full
    w.words(23, 41, 59, 77, 95, 40, 58, 76, 94, 112)
    return w
