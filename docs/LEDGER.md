# WIIC money ledger

The ledger is WIIC's append-only record of every wallet change on the server, plus every coin
minted, burned or held. It is the single place staff read to answer "where did this money come
from" and "does everything add up".

## Where it lives

One JSON line per event, written to `plugins/WIIC/ledger/<UTC date>.jsonl`, newest lines at the
end. Files rotate daily. A running sequence number `n` is on every line; a gap means lines were
lost or removed (for example a crash cut the tail off a day). The current day is written live;
copy the `ledger/` folder off the server every night with the iConomy database backup.

## A line

| Field | Meaning |
| --- | --- |
| `n` | running number, starts at 1 and never repeats |
| `t` | time, UTC, ISO-8601 |
| `kind` | `WALLET`, `MINT`, `BURN`, `HOLD`, `ADMIN`, `ALERT`, `SUMMARY` |
| `acct` / `name` | whose money (uuid for matching, name for reading) |
| `delta` / `before` / `after` | coppets; whole numbers expected, a fraction is flagged |
| `src` | plugin and class, found automatically (e.g. `Factions/TableRewardService`) |
| `reason` | why, from the plugin's tag (e.g. `wiic:withdraw`, `wiic:pay`) |
| `ref` | links paired lines (both sides of a `/pay`, a buy and its refund) |
| `actor` | who caused it (`self`, `staff:<uuid> name` for a staff money command, `player:<uuid> name` for any other command, `console`, `rcon`) |
| `cmd` | the command running when it happened, if any |
| `coin` | `{type, count, mark}` for MINT/BURN/HOLD |
| `at` | place, for coin events and villager trades |

`WALLET` lines are emitted automatically from every plugin's economy call. `MINT`, `BURN` and
`HOLD` lines are emitted by WIIC's coin code. `ADMIN` and `ALERT` lines are staff and alert rows.

## What is logged

Every wallet change from every plugin, captured through iConomy's own events:

- ordinary deposits and withdrawals (`AccountUpdateEvent`), including Factions, CoI, Lands,
  Battle Pass, the market and the webstore;
- `/money set` and `/money reset` (`AccountSetEvent` / `AccountResetEvent`), which the old
  money-flow log missed;
- account removal (`AccountRemoveEvent`).

Each line records balance before and after and the signed change. The source plugin and class
are found automatically by walking the call stack. Plugins that want a clearer reason tag the
next payment (see below); without a tag the source is used.

## Tagging a reason

A plugin sets a reason and an optional ref before its economy call, on the same thread:

```java
LedgerService.tag("factions:job_reward", "job:" + runId);
vault.deposit(...);   // the next wallet change on this thread carries the tag
```

The tag is single-use: the next wallet change on that thread consumes it. WIIC's own deposit,
withdraw, ore sale, `/pay`, mint, burn and hold all tag their lines this way.

`wiic:test_identity_left` empties the wallet of a test account (`_T` name in the LuckPerms group `testing`, which the proxy
hands out only during maintenance) when it leaves or the server stops.

## Staff commands

See the `/ledger` commands for reading it: `/ledger player <name> [days]`, `/ledger mark <mark>`,
`/ledger today`, `/ledger week`, `/ledger alerts`, `/ledger reconcile`. `/wiic money [days]`
keeps its old by-source summary, now read from the ledger.

## Where coin work runs

Coins leave the inventory on the main thread, are burned, paid and minted on a worker (`CoinDesk`), and the result is
handed over on the main thread. The mint book (`mint-book.json`) changes in memory at once and is written by its own
thread; `MintBook#mint` waits for that write, and `MintBook#awaitSaved` must run before money is paid for burned coins,
so neither may run on the main thread. A player who left before the hand-over gets the value in the wallet, and a server
stop finishes open coin actions, `/pay`, hold releases and receipt payouts first.

After a crash, coins that were already deposited can be back in an inventory. They are burned in the mint book, so
paying them in again holds them as copies: check the player's `BURN` lines before releasing such a hold.

## Safety

The ledger is best-effort recording on top of iConomy's own transaction log; it never blocks or
changes a payment. A crash can only lose the last few unflushed lines (visible as a `n` gap),
never corrupt an earlier one. If the lines do not add up, the daily balance check (see
`/ledger reconcile`) posts an alert naming the accounts that differ.
