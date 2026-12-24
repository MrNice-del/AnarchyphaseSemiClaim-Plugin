# Server customization

SemiClaim's server settings live in `plugins/SemiClaim/config.yml`. Change most values there, then restart the server. The OP-only `/admin` menu changes feature switches at runtime and saves them immediately.

## Economy and claim boundaries

```yaml
claim:
  creation-enabled: true
  decay-enabled: true
  cost-diamonds: 4
  minimum-gap-chunks: 3
  decay-days: 22
  logout-resurface-minutes: 120
  max-chunks-per-world: 350
  max-regions-per-world: 4
  region-title-color: GREEN
```

The cost applies to every new chunk, including expansions. A new region reserves a three chunk radius around its first chunk. The gap is measured in chunk coordinates with Chebyshev distance and applies only to chunks owned by other players in the same world. An owner can freely expand into adjacent chunks.

Claims are automatically removed after 22 days with no owner or fully trusted player online. Online activity from either group member resets the claim's inactivity timestamp. SemiClaim checks this hourly, so players do not need to rejoin for cleanup to occur. `claim.decay-enabled` can disable automatic cleanup, and `claim.decay-days` changes the interval. Each player can own at most 350 chunks and 4 regions in each world by default; set either limit to `0` for no limit. Operators can toggle claim creation and cleanup from `/admin`.

On upgrade, the previous 14-day default migrates to 22 days; custom values are otherwise preserved. The previous 30-minute logout relocation default migrates to 120 minutes.

`/claim` claims the chunk where the player stands, or expands an adjacent claim they own. `/claim menu` opens the claim dashboard. Private border particles are off by default. The owner and fully trusted players can each enable or disable their own view with `/claim border` or the dashboard button; each player's preference is saved across restarts. Workstation-only trust does not grant this permission. Shared edges between adjoining claimed chunks are not drawn. Entering and leaving messages appear above the hotbar; leaving text is entirely gray. `claim.region-title-color` controls the claim-name color on entry; use a named color such as `GREEN` or a hex value such as `#55FF55`. Invalid values fall back to green.

To transfer a whole claim, stand in one of its chunks and use `/region transfer <player>` or the emerald in `/claim menu`. The recipient must be online and accept with `/accept` within 60 seconds; `/deny` declines. Transfers are blocked during raid windows. All chunks in that claim and their managed WorldGuard owner domains are updated together; the owner's other claims are unaffected. Trusted members, the vault, and claim settings remain with the transferred claim, while the former owner loses access and receives no refund.

## Player trade board

`/trade` (alias `/t`) opens a paginated overview for active selling ads, services, and wanted-item orders. The board is view-only and never transfers or escrows items or currency; players contact each other and complete trades in person. `/sell` lists the exact held stack at a negotiable price, while `/sell hand <amount|shulker> [price] [currency]` preserves its properties. `/sell <item> [amount|shulker] [price] [currency]`, `/order <item|hand> [amount|shulker] [price] [currency]`, and `/service <service[,service...]> [price|team] [currency]` create listings. An omitted amount defaults to one. The profile menu lets owners renew or remove ads from the market. Generic sell ads do not require the advertised item to be in the player's inventory; creative-only items such as bedrock and end portal frames are rejected. Listings are contact-only and do not reserve items.

```yaml
trade:
  max-listings-per-player: 30
  listing-lifetime-days: 14
```

Expired or manually deactivated listings are hidden from the market but remain in the owner's profile until renewed or permanently removed. Reopen an inactive listing and use its redstone block to delete it permanently. Renewing resets the expiry to `trade.listing-lifetime-days` from the current time; repeated clicks never stack extra days. Only `diamond` and `netherite` currency are accepted; omitting a currency defaults to `diamond`. Item amounts are capped at 27 stacks (one shulker). `/sell` copies the held item including its properties; `/sell hand <amount|shulker>` and `/order hand <amount|shulker>` use the held item as an exact example. Listings and meeting points are persisted in `plugins/SemiClaim/trades.yml`.

`/trade help` prints the player guide and the supported service names. The OP-only `/admin` menu lists claims by owner and shows worlds, chunk-coordinate ranges, and each exact chunk's block coordinates. Its feature page can also toggle raid phases, home teleports, horse armor bonuses, combat rules, and Elytras at runtime; those switches are saved to `config.yml`.

The dashboard lists owned regions in pages of 45. Left-click a region to open its paginated chunk grid; right-click it for region settings. The chunk grid shows world, chunk coordinates, block-coordinate ranges, and custom names. Left-click a chunk for main-chunk selection, trust changes, and unclaiming; right-click it to rename it. Pending values typed in chat are consumed and handled privately; `/claim input <text>` remains available as a command-based fallback, and `/claim input cancel` cancels the prompt. `/claim delete` unclaims only the chunk under the player and refunds `claim.cost-diamonds`; `/claim deleteall` removes all chunks in the current claim, refunds each chunk cost, and returns the vault contents.

Player targets for trust, untrust, and workstation trust must match a player who is online or has joined this server before. Claim transfer recipients must be online so they can accept or decline the request; unknown names and typos are rejected.

Managed WorldGuard regions allow player-versus-player combat and the required vanilla control events. SemiClaim handles claim decisions directly and sends a red `This is not allowed.` message for denied player actions. Everyone can activate pressure plates; player-shot arrows can activate wooden buttons, but hand activation and arrow activation of stone buttons are blocked for untrusted visitors. Ender chests, crafting tables, and villager/wandering-trader interfaces are open to visitors. Other inventories and block interactions remain protected. Full trust, admin access, and workstation-only anvil access retain their separate rules.

`logout-resurface-minutes` is the offline grace period before an untrusted player who logged out in another player's claim is moved to the highest safe spot at their saved X/Z on rejoin. The default is 120 minutes. Set it to `0` to apply the relocation on the first rejoin.

## Raid schedule

```yaml
raid:
  time-zone: Europe/Berlin
  occupation:
    chunk-seconds: 120
    main-chunk-seconds: 120
    decay-per-second: 0.1
  break:
    claim-fatigue-amplifier: 0
  windows:
    weekday:
      start: "20:00"
      end: "20:30"
    weekend:
      start: "19:00"
      end: "21:00"
```

Weekday means Monday through Thursday; weekend means Friday through Sunday. Use an IANA time-zone ID so daylight-saving changes are applied by Java's time-zone database.

Two seconds after joining, players see the current Vigil/Truce state and a countdown to the next scheduled transition, formatted in this configured time zone. The message uses regular weight text.

Operators can test phases with `/raidphase start`, `/raidphase stop`, and `/raidphase status`. `/raidphase auto` clears the temporary override and returns to this schedule; the override is not saved across restarts.

## Protection tuning

`raid.break` contains the base, wood, and hard-block break chances; the per-failure increase; maximum chance; and above-sea-level multiplier. Each failed attempt increases the chance for the same block, up to the configured maximum. `raid.warning-minutes` controls the advance chat warnings.

`raid.protection` controls the minimum Overworld claim size and the resources consumed from the Region Vault when extra raid protection is enabled. The default minimum is 24 chunks, and the cost is one diamond or netherite ingot per chunk with a minimum of 24. The owner sets a main chunk with `/claim main`; extra protection is not available in the Nether.

During each raid window, players must activate `/raid`. Active raiders can break blocks only in their current foreign chunk, following the configured chance. Extra-protected claims require occupation before mining, ordinary placement, or protected container access at or above `raid.protection.minimum-y` (50 by default); water, cobwebs, ladders, and scaffolding remain allowed for approach. Below that height, the occupation restriction does not apply. Mining Fatigue I applies only while raiders are inside foreign claims. Players without raid mode see the red denial message for blocked actions; active raiders receive raid action-bar feedback without that chat message. The pressure plate, wooden arrow button, ender chest, crafting table, and villager-trading exceptions apply during raids too. Occupation takes 120 seconds per chunk and progress decays by 0.1 seconds per second while no raider is inside. A chunk must be occupied again if its progress returns to zero. Extra-protected claims require all non-main chunks to reach full occupation before the main chunk can be captured. Raids never remove claim ownership. Capturing an extra-protected main chunk splits vault contents among eligible online attackers according to occupation contributions and disables extra protection until the raid phase ends. Defender alerts do not reveal the raider's name, and invisibility effects are removed while raid mode is active. Repeating `/raid` cancels that player's mode for the remainder of the phase. The current chunk outline is private to the raider, while a claim-wide progress bossbar is shown to raiders in the claim and online owners/trusted players.

Raid starts alert online owners and fully trusted players with the claim name and main-chunk coordinates. `raid.alert-chance` and `raid.alert-cooldown-seconds` continue to tune the separate in-game mining-noise alerts. Optional private Discord alerts are handled by the Rust notifier; see the Discord notifier section below. When configured, the raider's `Raid alert while mining` action-bar prefix is removed after the first successful break triggers that claim's Discord alert for the raid day.

`explosions.tnt-max-blocks` limits each TNT block blast. A cluster of TNT minecarts shares `explosions.tnt-minecart-chain-max-blocks` and uses the TNT-sized `explosions.tnt-radius`; this keeps chain explosions from multiplying block damage. Claimed blocks remain protected outside raids. `fire.spread` and `fire.block-damage` remain `false` by default.

## Homes, horses, and combat

Beds set a player's one persistent `/home` when the respawn point is successfully accepted. `/home` resolves a clear, safe landing beside the bed instead of teleporting into its occupied space. Beds in another player's claim are blocked unless the player owns the claim or has full trust. `/home` defaults to a 30-second warmup and two seconds of glow. Combat pauses the warmup; movement and damage do not cancel it. Running `/home` again cancels it, and disconnecting ends it. Countdown and particles appear only to the player; the beacon activation sound is audible nearby.

Home block checks run on the target region after loading the saved chunk asynchronously, and the warmup and teleport run through the player's entity scheduler. This is a Home-specific multithreaded-server fix, not a claim of full ShreddedPaper/Folia compatibility; other plugin systems still use the regular Paper scheduler model.

The Portable Stable recipe uses one saddle in the center of eight diamonds. It stores a tamed horse in a horse spawn egg item, including its entity snapshot. Horse armor reduces incoming damage by tier: leather 70%, copper 73%, iron 75%, gold 80%, diamond 85%, and netherite 90%. Its movement speed bonus defaults to `0.10`.

Totem activation is disabled. Mace attacks are disabled. `combat.spear-max-damage` defaults to `8.0` health points per player per tick, and a spear hit cannot kill a player. End crystal and respawn anchor damage is capped at `2.0` health points (one heart) and their explosions cannot destroy blocks. Explosive damage, including TNT minecart chains, is capped at `10.0` health points (five hearts) per player within `combat.explosion-burst-window-ticks`, defaulting to 1200 ticks. Riptide cooldown defaults to five seconds above sea level and during combat.

Elytras are disabled by default. While disabled, players cannot equip an Elytra or glide with one. Toggle them from `/admin` or set:

```yaml
elytra:
  enabled: false
```

Claim-menu text input is cancelled before regular chat formatting and is processed privately, so other players do not see rename, trust, or delete confirmations.

These defaults are in `src/main/resources/config.yml`. Existing server config files are preserved by SemiClaim on upgrade; version 10 migrates the default inactivity timer, logout relocation delay, raid occupation duration, raid protection requirements, armor reductions, and combat settings to the current server guide values.

## Language and placeholders

SemiClaim reads Paper's current client locale: every language code starting with `en` uses English, including US, Australian, Canadian, British, and New Zealand English as well as Shakespearean English. Every other client language uses German. It reads the locale on join and listens for `PlayerLocaleChangeEvent`, so an open claim, trade, server-info, or admin menu refreshes when the player changes client language. This requires no PlaceholderAPI or extra plugin.

Automatic detection is the default. A fixed choice from the language book's left-click or `/claim language de|en` is saved in `plugins/SemiClaim/claims.yml`; right-click the language book or use `/claim language auto` to follow the client again. Legacy saved language values without a `language-mode: fixed` marker are treated as automatic, which clears old default-German values that could override client detection. New fixed choices are stored with that marker.

PlaceholderAPI is optional. When installed, SemiClaim exposes `%semiclaim_status%`, `%semiclaim_phase%`, `%semiclaim_countdown%`, `%semiclaim_truce_time%`, and `%semiclaim_raid_time%` for TAB or other PlaceholderAPI consumers.

## Discord notifier

```yaml
discord:
  enabled: true
  api-url: ""
  api-secret: ""
```

`discord.enabled` turns on the Rust notifier and is enabled by default. `discord.api-url` is its public HTTPS domain, without a trailing slash. `discord.api-secret` must match the bot's `SEMI_CLAIM_API_SECRET`; prefer the Minecraft server environment variable `SEMICLAIM_DISCORD_API_SECRET` so the value is not stored in `config.yml`. The bot reads its Discord token from `DISCORD_TOKEN`. Keep both secrets private. Config files are upgraded to version 14, which enables the bridge. It sends nothing until the URL and shared secret are configured.


## Configuration diagnostics

Operators can run /claim diagnose to inspect key configuration values, required plugin availability, stored claim records, and managed WorldGuard chunk boundaries. The command is read-only and does not change settings or claim data. It does not test live gameplay or external network connectivity.
