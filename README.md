# 🪙 WIIC Economy Plugin

<div align="center">

[![Minecraft](https://img.shields.io/badge/Minecraft-1.20+-brightgreen.svg)](https://minecraft.net)
[![Spigot](https://img.shields.io/badge/Spigot-Compatible-orange.svg)](https://spigotmc.org)
[![Paper](https://img.shields.io/badge/Paper-Optimized-blue.svg)](https://papermc.io)

*A comprehensive economy plugin with custom currency system for Minecraft servers*

---

### 🎯 **Features**

</div>

## 💰 **Custom Currency System**
- **🥉 Coppet** - Base currency for everyday trades
- **🥈 Lick** - Mid-tier currency (64 Coppets = 1 Lick)  
- **🥇 VerlDor** - Premium currency (64 Licks = 1 VerlDor)

## 🏪 **Advanced Trading**
- **Smart Villager Integration** - Automatic emerald → coin conversion
- **Discount Support** - Hero of the Village & zombification discounts
- **Dynamic Pricing** - Demand-based market fluctuations
- **Item Appraisal** - Intelligent item valuation system

## 🎒 **Wallet Management**
- **Visual Wallet GUI** - Intuitive currency management
- **Binding System** - Secure item → currency conversion
- **Daily Limits** - Configurable sell restrictions

## ⚙️ **Administration**
- **Hot Reload** - Runtime configuration updates
- **Vault Integration** - Compatible with economy plugins
- **Multi-language** - English and Ukrainian locale support

---

<div align="center">

### 📋 **Commands**

| Command | Description | Permission |
|---------|-------------|------------|
| `/wallet` | Open wallet GUI | `wiic.wallet` |
| `/shatter` | Convert items to coins | `wiic.shatter` |

</div>

## 🔌 **Hooks for other plugins**

`dev.ua.ikeepcalm.wiic.api.event.MarketTradeEvent` fires on the main thread after a paid market trade completes, both for player listings and the curio dealer. Getters: `getBuyerUuid()`, `getSellerUuid()` (null when WIIC was the seller), `getMaterial()`, `getItemBytes()`, `getAmount()`, `getTotalPrice()` and `getCurrency()` (always `coppets`). It is read-only and cannot be cancelled; failed, refunded or reserved purchases do not fire it.

`dev.ua.ikeepcalm.wiic.api.WalletReceipts` is a Bukkit service that pays money once per player and receipt, also after a crash. `pay(...)` waits for the disk and the economy, so call it only off the main thread; `payAsync(...)` does the same work on a WIIC thread and returns a `CompletableFuture<Boolean>`.

`WiicApi` is a second service: `tagged(reason, ref, move)` names the money moved inside `move` in the ledger, and `coins(coin, amount)` creates physical coins. A plugin that holds players' money registers `OwedMoney`, so the nightly reconciliation counts it.

All of these are in the module `api/`, published as `dev.ua.ikeepcalm:wiic-api` on https://nexus.mysterria.net/repository/plugin-releases/. Bump the version in `api/build.gradle` with every change to it.

### 🔧 **Installation**

1. Download the latest release
2. Place `WIIC.jar` in your `plugins/` folder
3. Restart your server
4. Configure `config.yml` to your needs

### 📊 **Requirements**

- **Minecraft**: 1.21+
- **Server**: Spigot/Paper
- **Dependencies**: Vault, iConomy

---

<div align="center">

*Made with ❤️ by [ikeepcalm](https://github.com/ikeepcalm)*

</div>
