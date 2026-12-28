# The windows: painted in the title

A player window is one board glyph, then overlay glyphs, words and numbers in line fonts, then the window's name, all
written into its title. Buttons are invisible items on the slots under the painting; the player's own bag stays visible
below. mysterria-raids and mysterria-orders work the same way. New text is English only.

Drawn this way so far, and equal to the approved pictures: the vault, the Builders' Market, the question window of both
markets (`Dialog`), and of the Underground Market the shelves, the inspected offer, the Curio Dealer and the renter's own
stall. The other windows still use the old boards of `tools/gui/boards.py`.

| Piece | Where |
|---|---|
| Drawing primitives; board, plates, buttons, words | `tools/gui/pixels.py`, `leather.py` |
| The approved symbols, one picture each | `tools/gui/pictures/` |
| One module per window; `win_common.py` holds what several windows print | `tools/gui/win_<name>.py` |
| Writer of the pack and the data files | `tools/gui/art.py` (`kit.py`) |
| Measures the plugin reads (generated) | `src/main/resources/gui/art/<name>.txt`, `gui/widths.txt` |
| Pack (generated, in mysterria-resources) | `glyphs/wiic_<name>.yml`, `pack/assets/wiic/textures/gui/win/<name>/`, `font/y<N>.json`, `font/b<N>.json` |
| Title writer, the markets' question, window base | `gui/window/Art.java`, `Dialog.java`, `Menu.java` |
| Picture of one window (needs no server), its buttons | `gui/VaultArt.java`, `gui/VaultGUI.java` |
| Tests, picture check | `test/.../gui/window/ArtTest.java` and one `<Name>ArtTest` per window, `tools/gui/check.py` |

## Commands

```bash
export MC_CLIENT_JAR=/path/to/client.jar                                   # the game's letters
python tools/gui/art.py --pack ../mysterria-resources/pack [name ...]      # no name = every window; needs Pillow
sh ./gradlew test                                                          # also writes build/gui-titles/<name>.json
python tools/gui/check.py /path/to/approved [name ...] --pack ../mysterria-resources/pack [--bare]
```

`--pack` defaults to `$WIIC_PACK`, then `../mysterria-resources/pack`. The art script gives the same bytes for the same
input. The picture check draws the titles the Java code built from the pack files and compares them with `<state>.png`
(3x) pixel by pixel, without the slots of real items and the bag; with `--bare` against pictures drawn without items,
every pixel. A difference is written to `build/gui-check/<state>.png` as approved | drawn | difference.

## Adding a window

1. **`win_<name>.py`** with `window() -> kit.Window(name)`; `win_vault.py` is the model. `kit.BLOCKS` already holds
   the names shop, family, goods, quantity, browse, dealer and stall; another name goes to its end.
   - The bronze boards `bronze_2` to `bronze_6` are in the common sheet; nothing to do for them.
   - `w.part(name, picture, y, ...)`: an overlay and every y it may stand at; x is free. Make it with
     `leather.plate(w, h)` (facts), `leather.button(w, h, face=, state=)` (`on`, `off`, `held`; faces `leather.GO` and
     `STOP`), `leather.sign` (a button with a symbol), `leather.labelled` (symbol and word), `leather.pic(symbol)`, then
     `leather.centred`/`words`/`middle` on it and `leather.cut`. Words that never change are painted into the part.
   - `w.words(y, ...)`: the y of every printed line (top of the capitals), `w.plain` for words without a shadow, `w.big`
     for a number at twice the size.
   - Coins, purse, price tag, clock, padlock and the one-row Back are in `win_common.py` at the heights the approved
     market pictures need. For another height register the same picture in your own module: Java looks there first. Do not
     edit `win_common.py` or `win_dialog.py` on two branches at once.
2. Run `art.py <name>`.
3. **`<Name>Art.java`**, no Bukkit in it. `new Art("<name>", "bronze_5")`, draw in painting order, `title(text)` last.
   - `cover(key, part, x, y)` draws a button or reading and gives `key` every slot its picture touches, so nothing painted
     is dead; `area(key, column, row, columns, rows)` does it for a block that is not one part; `put` only draws.
   - `text`, `centred`, `plain`, `big`, `price(coppets, x, y, colour, gap)` with `priceWidth`; `cut` shortens a name, `fit`
     drops the smallest coins of a balance too long for its plate (the tooltip has all of it; what a click will take is never cut).
   - `item(slot)` for every real item that shows.
   - A purchase, rent or give-up question is a `Dialog`: `new Dialog("x 64", true).terms(Term.price(768, Art.CREAM))
     .purse(balance, null, null).buttons("pay", "cancel").title("Confirm Purchase")`.
4. **`<Name>ArtTest`** extends `ArtTest`: `check("<name>", pictured, more)` with the states named after the approved
   pictures, and further states until every glyph is used and the longest numbers are in.
5. **The window**: `Menu menu = new Menu(player, art, plainTitle)`, then `button`, `locked`, `reading` with
   `art.slots(key)` and `Menu.tip(material, name, lore...)`, `item(slot, stack, action)`, `menu.open()`. `material` is what
   a server without Nexo shows. Bedrock players get the painted window too: MysterriaTransitions writes the title again for them (64 pieces at most).
   Tips are MiniMessage: escape what players typed. In a `Dialog` set the reading `goods` first, then the item on
   `Dialog.GOODS`.

What `Menu` does for you: invisible items, tooltip style, no italics, the plain chest, a click sound, left and right
clicks only, on the next tick, none in the first 300 ms, and the unchanged-title guard of `redraw`. `decide` is the button
that moves money or gives something up: one click only, and none before `confirm-arm-ms`. `turn` is a page key.

What the click still does:

- Check everything again (price, balance, limit, stock, the stack in the bag). `Menu.refuse(player, label, reason)` for a no;
  a button painted locked is `menu.locked`, or a normal `button` when the server's own refusal already says why.
- `menu.finish()` before it opens another window (`decide` has done it): no second click counts, and closing the window no
  longer runs `onClose`.
- Whatever waits for the database or the balance remembers `Menu.here(player)` first and shows nothing once `Menu.left`
  says the player is elsewhere, so the first of several clicks wins and nobody is pulled back.
- An `onClose` that goes back uses `Menu.comeBack`: InvUI refuses to open a window while it closes one.

## The Builders' Market

- `gui/shop/ShopArt.java` draws all of it from the sheets shop, family, goods and quantity, and the question from `Dialog`.
  The texts are in the code: `shop.yml` keeps prices, limits, messages and the title of the search; its sections
  `shop-gui`, `family-gui`, `items-gui`, `quantity-gui` and `confirm-gui` are no longer read.
- `ShopVisit` carries the player and the balance the windows show. It is read when the shop opens, before the question to
  pay and after a purchase, off the main thread; `PurchaseService` never trusts it.
- The quantity changes in the open window (`Menu.redraw`), so fast clicks on + and - all count.
- A locked way to pay looks again when clicked: a player who got the money meanwhile is asked anew.
- The two anvils (search, "Type") are the game's own window and were not redrawn. Closing the search leads back to the
  categories and closing the question to the quantity; closing any other window of the shop ends the visit.

## The vault

- The bag is read when the window opens. A click takes only the stack that was shown: `changed` compares the slot,
  `takeFromBag` asks for the full amount again after the confirmation.
- Taking out, putting in and selling still ask in `ActionGUI` and `SellingGUI`, which keep their old boards.
- The leather follows the wallet theme, read from the `vault-title` of the theme in `config.yml` (its `golden_vault`,
  `black_vault` or `bronze_vault`). The section `vault-gui` is no longer read.

## The Underground Market

| Window | Picture | Buttons |
|---|---|---|
| Shelves of offers | `gui/market/BrowseArt.java` | `MarketBrowseGUI.java` |
| Price list of the Curio Dealer | `DealerArt.java` | `DealerGUI.java` |
| The renter's own stall | `StallArt.java` | `PlotManageGUI.java` |
| Buy, deal, rent and give-up questions | `MarketQuestions.java` | `ListingDetailGUI`, `DealerGUI`, `PlotManageGUI` |

- `MarketMenus.java` holds what they share: reading the balance, the purse, the goods' tooltip, Yes and Cancel.
- A question's Yes that is painted locked is still a normal button: the server refuses it with its own message.
- The shelves' eight tabs are painted. A new category in `market.yml` needs a sign in `win_browse.TABS` and
  `BrowseArt.TABS`; until then its goods show only under "All goods" and in the search.
- The sort button orders every view, a search and the Informant's too; a pathway's other order is lowest sequence first.
- The dealer shows five offers. With more (`offers-per-rotation` allows nine) an arrow turns to the others and the last
  row says the time beside a clock instead of "New in"; no approved picture shows this state.
- "Runs out in" starts 24 hours before the rent ends (`StallArt.WARNING_MS`); "lost in" is the rest of the grace.
- Not redrawn, still on the old boards: the list of stalls, the search field, the Informant, the Broker and his price
  window, own listings, stash, ledger and courier post.
- No longer read from `market.yml`: `detail-gui`, the `title`, `background` and buttons of `browse-gui` and `dealer-gui`,
  `rent-title`, `manage-title` and the confirm, cancel, extend and release buttons of `plot-gui`.

## Rules

- **The pack goes live before the jar.** Glyphs, textures and items the running jar uses stay as they are.
- A glyph's height on the screen is baked into it: one glyph per y. Characters come from a block per window
  (`kit.BLOCKS`, U+4800 on, 144 each) and an existing entry keeps its character. The script refuses an id or character that
  another file in `glyphs/` holds.
- A `y<N>.json` font is shared by every window with a line at that y; both branches of two windows write the same bytes.

Old art, to delete once the new jar runs everywhere: the glyphs `golden_vault`, `bronze_vault` and `black_vault` in
`glyphs/wallet.yml` with their textures. The words stay in `config.yml` as the names of the themes.
