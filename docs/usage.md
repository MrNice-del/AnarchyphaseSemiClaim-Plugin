# SemiClaim usage

## Install

1. Run Paper 26.3 on Java 25.
2. Install WorldEdit and WorldGuard 7.0.21.
3. Copy the SemiClaim shaded JAR into `plugins/` and start the server once.
4. Edit `plugins/SemiClaim/config.yml` and restart. PlaceholderAPI is optional; install it to use the TAB placeholders.

WorldGuard integration writes one cuboid region for each claimed chunk and refreshes owner/member domains when permissions change. WorldEdit and WorldGuard must load before SemiClaim.

## Diagnostics

Operators can run /claim diagnose or use the console for a read-only check of required plugins, key configuration values, raid schedule syntax, Discord bridge settings, saved region and chunk consistency, and WorldGuard chunk bounds. It reports errors and warnings without changing data. It cannot simulate gameplay or verify that an external Discord endpoint is reachable.

## Claiming

Use `/serverinfo` in game to open a paginated German or English guide to claims, raids, homes, horse storage, combat limits, and world interactions.

Operators can use `/admin` (also accepted as `/Admin`) to inspect claim owners, worlds, and exact chunk/block coordinates, or to toggle claim creation, 22-day inactivity cleanup, raid phases, homes, horse armor bonuses, combat rules, and Elytras. The menu is only available to server operators.

Operators can use `/raidphase start`, `/raidphase stop`, `/raidphase auto`, and `/raidphase status` to test raid behavior. The override is temporary and returns to the configured schedule after a server restart.

Stand in the chunk and use `/claim` to claim it, `/claim create Harbor Base` to claim it with a name, or the diamond button in `/claim menu`. A first chunk creates the claim; a chunk adjacent to territory you own expands that claim. Each new chunk costs `claim.cost-diamonds` diamonds from the player's inventory. `/claim` now claims or expands directly; `/claim menu` opens the dashboard.

Starting a new region reserves a three chunk radius around its first chunk. Other players' chunks are checked in the same dimension using Chebyshev distance; your own adjacent or connected territory bypasses the gap rule. The denied message gives block coordinates at the nearest available chunk center.

Claims are supported in the Overworld and Nether, and each dimension is checked independently. Owners can change the claim name and give a private name to a chunk with `/claim rename <name>` and `/claim chunkname <name|clear>`. Owners and fully trusted players see custom chunk names when entering; workstation-only players see them only in the relevant chunk. Other players see only the overall claim name. Entering and leaving a claim displays a message above the hotbar; the entire leaving message is gray. `claim.region-title-color` sets the entering claim-name color; it defaults to `GREEN` and accepts named or hex colors.

SemiClaim automatically uses English for every client-language code starting with `en` (including US English and Shakespearean English); all other client languages use German. This also updates an open claim, trade, server-info, or admin menu when the client language changes. Left-click the language book to choose the other language manually; right-click it or run `/claim language auto` to resume automatic detection.

## Homes, horses, and combat rules

Successfully setting a bed as your respawn point also saves it as your one `/home`. `/home` finds a safe, clear position beside the bed so you do not spawn inside it. Beds cannot set a respawn point inside another player's claim unless you are its owner or fully trusted there; this remains enforced during raids. `/home` begins a 30-second warmup with a beacon sound, a two-second glow, an actionbar countdown, and a small pink particle ring. Moving does not cancel the warmup; combat pauses it. Running `/home` again cancels it, and disconnecting ends it. The home is stored in `plugins/SemiClaim/claims.yml` and survives restarts.

The saved home chunk is loaded asynchronously, and its bed and landing blocks are checked on the region that owns them. The warmup and final teleport use the player's entity scheduler. This fixes cross-region `/home` block access on ShreddedPaper; it does not establish ShreddedPaper support for the plugin's other systems.

Craft a Portable Stable with a saddle in the center of a 3×3 crafting grid and diamonds in the other eight slots. Right-click your own tamed horse to store it, then right-click a clear block to deploy it. Its armor, saddle, name, health, and attributes are saved in the item. Horse armor reduces incoming damage by tier (70% leather, 73% copper, 75% iron, 80% gold, 85% diamond, 90% netherite) and gives the horse 10% extra movement speed.

Totems can still be obtained but do not resurrect players. Maces are disabled. Spear damage is capped at eight health points per player per tick by default, and a spear hit cannot kill a player. Explosive bursts, including chains of TNT minecarts, deal at most five hearts total per player within the configured window and cannot kill a player. End crystal and respawn anchor damage is capped at one heart per blast; neither can destroy blocks. TNT destroys up to 12 nearby blocks per explosion. A clustered TNT minecart chain shares a 12-block total limit, with radius set to match TNT; protected claim blocks remain intact outside raid windows. Riptide has a five-second cooldown above sea level and during combat.

Elytras cannot be equipped or used for gliding by default. Operators can enable them in `/admin` or with `elytra.enabled` in `plugins/SemiClaim/config.yml`.

Player-versus-player combat is enabled inside claimed chunks, including against the claim owner. Everyone can activate any pressure plate. Untrusted visitors can activate wooden buttons with player-shot arrows, but cannot use buttons by hand; arrow activation of stone buttons is blocked. Ender chests, crafting tables, and villager/wandering-trader interfaces remain usable in foreign claims. Other denied block actions and inventory/interactions show SemiClaim's red `This is not allowed.` message. Owners, fully trusted players, and admins keep their normal access; workstation-only trust remains limited to anvils.

Claim-border particles are off by default. Owners and fully trusted players can enable or disable the outline for themselves from the border button in `/claim menu`, `/claim border`, or `/borders show|hide`; each player's choice is saved across restarts. Workstation-only trust does not grant this permission. When enabled, the private outline traces the outside edge of the whole claim area, omits edges between adjoining claimed chunks, updates when expanded, and pauses while the player is in another dimension. Claim warning messages can be disabled or restored with `/claim warnings off|on`.

Open `/claim menu` to see your regions in pages of 45. Left-click a region to open its chunk grid, or right-click it for region settings. The chunk grid shows world, chunk coordinates, and block-coordinate ranges. Left-click a chunk for its controls; right-click it to rename it directly. The controls can set the main chunk, trust or untrust a player for the whole claim, or unclaim that single chunk. Trust, untrust, and workstation trust require an exact name for a player who is online or has joined the server before; mistyped and unknown names are rejected. To transfer ownership, stand inside the claim and use `/region transfer <player>` or click the emerald in the claim menu, then enter the target's name. The target must be online and accept with `/accept` within 60 seconds; `/deny` declines. Transfers are blocked during raid windows. All chunks and their WorldGuard regions transfer together, and the owner's other claims stay unchanged. When prompted, type the requested name, player, or `DELETE` directly in chat; SemiClaim consumes that chat event so it is not broadcast. `/claim input <text>` is also available as a command-based fallback, and `/claim input cancel` cancels the pending menu action. `/claim delete` also unclaims only the chunk under you and refunds `claim.cost-diamonds`. `/claim deleteall` removes the entire claim, refunds the configured cost for every chunk, and returns its Region Vault contents.

## Player trade board

`/trade` or `/t` opens a paginated overview with **Selling**, **Services**, and **Orders**; `/trade selling`, `/trade services`, and `/trade orders` open a category directly. Click a listing to see its price, advertiser status, and optional meeting point. The **Trade Search** spyglass shows the search instructions and opens private chat input for items, services, orders, or player names; `/t search <text>` searches directly. The menu gives you a clickable `/msg` prompt; arrange the exchange directly with the other player and meet in game. This board is view-only: SemiClaim does not transfer or escrow items or currency. Only `diamond` and `netherite` currencies are accepted; omitting the currency means `diamond`.

- `/sell` lists the exact main-hand item at its held amount with a negotiable price. `/sell hand <amount|shulker> [price] [currency]` preserves the held item's enchantments and properties. `/sell <item> [amount|shulker] [price] [currency]` creates a generic listing; amount defaults to 1. For example: `/sell diamond` or `/sell DIAMOND 4 12 diamond`. Generic listings do not require the advertised item to be in the seller's inventory, but items unavailable in Survival such as bedrock and end portal frames are rejected.
- `/order <item|hand> [amount|shulker] [price] [currency]` posts a wanted-item request; `hand` uses the exact held item as the example. Amount defaults to 1 and is capped at what fits into one shulker (27 stacks). Listings are contact-only and items are not reserved or transferred automatically.
- `/service <service[,service...]> [price|team] [currency]` advertises supported services, such as `/service builder,miner 10 diamond`. Leave out the price to negotiate, or use `team` to say you are looking for a team.
- `/trade profile` opens your own ads. Click one to manage it; renew it to reset its expiry to 14 days from now or remove it from the market while keeping it in your profile. Open an inactive listing again and use the redstone block to delete it permanently. The single compass uses left-click to set the current location and right-click to remove it.
- `/trade remove <id>` removes one of your own listings. `/trade setmarket` and `/trade clearmarket` set or clear your meeting point without opening the menu.
- The hopper opens filters for player availability, newest/price/highest-amount sorting, and currency. Use the emerald to cycle Selling, Services, and Orders; the green guide book shows the Trade Overview. The search button accepts private input; `/trade search <text>` searches directly. Ads last 14 days by default; `trade.listing-lifetime-days` changes the duration. Expired and inactive ads stay in your profile until removed or renewed. `/trade help` prints the full guide and supported service list.

Each player can create up to `trade.max-listings-per-player` ads (default 30). Listings and meeting points are saved in `plugins/SemiClaim/trades.yml`.

## Trust and workstations

- `/claim trust <player>` grants full access to all chunks in the claim.
- `/claim untrust <player>` removes full access.
- `/claim workstation <player>` allows the player to use anvils in the current chunk, while other claim actions remain blocked.
- `/claim unworkstation <player>` removes that limited access.

These commands apply to the claim containing the owner and, for workstation access, the chunk where the command is run. Players with `semiclaim.admin` bypass SemiClaim protection.

When an untrusted player logs out inside someone else's claim, SemiClaim stores the claim and logout position. If they rejoin after the configured grace period, they are moved to the highest safe spot at the same X/Z. The pending logout survives server restarts. The default grace period is 2 hours (`claim.logout-resurface-minutes`). Owners, fully trusted players, and workstation-only trusted players are exempt.

The first time a player joins, everyone online receives a global announcement with that player's all-time join number. The message is German or English according to each recipient's language setting. The counter and announced first joins are stored in `plugins/SemiClaim/first-joins.yml`; when this file is first created, the counter starts with the server's known returning players.

## Raid phases

The default schedule uses `Europe/Berlin`, so it follows local daylight-saving changes:

- Monday through Thursday: 20:00–20:30
- Friday through Sunday: 19:00–21:00

Two seconds after a player joins, SemiClaim privately shows whether the server is in Vigil or Truce, the countdown to the next transition, and its time in the configured server time zone. The message is not bold.

Outside raid windows, SemiClaim itself blocks unauthorized player actions in foreign claims and sends a red `This is not allowed.` message. Everyone can use pressure plates; player-shot arrows can activate wooden buttons, while arrow activation of stone buttons is blocked. Ender chests and crafting tables are open to visitors. During a raid, an outsider must activate `/raid`. SemiClaim allows an active raider to break blocks only in the current foreign chunk, following the configured break chance; Mining Fatigue I applies only inside another player's claim and is removed as soon as the raider leaves. Occupation progress is separate: a normal chunk and a selected main chunk each take two minutes. Progress slowly decays when raiders leave; a chunk that reaches zero must be occupied again. Extra-protected claims still require every non-main chunk to be fully occupied before the main chunk can be captured. The raid outline marks the current chunk; raiders and online owners/trusted players see a bossbar for total claim progress. Defender alerts show the claim and main-chunk coordinates without exposing the raider's name. Invisibility potion effects are removed while a player has raid mode. Raids never remove claim ownership. Capturing an extra-protected main chunk disables extra protection until the phase ends and splits vault contents among eligible online attackers according to their occupation contributions. TNT block damage is capped by `explosions.tnt-max-blocks`; fire neither spreads nor burns blocks by default. If any fully trusted member of a claim group is online, that claim's inactivity timer resets. Claims with no owner or fully trusted player online are automatically unclaimed after 22 days by an hourly system task.

`/raid` activates raid mode once per phase. Using it again cancels that player's raid mode, and they cannot reactivate it until the next phase. In ordinary claims, block breaking follows the configured chance. In extra-protected claims, raiders must occupy each chunk before mining, ordinary placement, or protected container access at or above `raid.protection.minimum-y` (50 by default); water, cobwebs, ladders, and scaffolding remain allowed to approach. Below that height, occupation is not required. Occupation takes 120 seconds per chunk and progress decays by 0.1 seconds each real second by default while no raider is inside. A chunk must be occupied again if its progress fully returns to zero. Extra-protected claims require all non-main chunks to be occupied before the main chunk can be captured. Defenders can damage attackers to reduce progress. Defender warnings do not identify the raider, and invisibility effects are removed for players in raid mode. Block denials do not send the generic red chat message to active raiders; raid feedback is shown over the hotbar. The public pressure plate, wooden arrow button, ender chest, crafting table, and villager-trading exceptions apply during raids too. The owner opens a region's settings and then its Region Vault to store resources. Raiders do not open the vault or enter a command: in a claim with extra Raid Protection they must fully occupy every non-main chunk, then capture the main chunk. Capturing that main chunk leaves ownership unchanged, disables extra protection until the raid phase ends, and automatically distributes vault contents among eligible online attackers according to their occupation contributions.

Attack noise can alert online owners and fully trusted players in game. Optional private Discord alerts are handled separately by the Rust notifier described below. With the notifier configured, the `Raid alert while mining` action-bar prefix is shown until the first successful break triggers the claim's Discord alert for that raid day; afterward the action bar shows only the break chance.

## PlaceholderAPI / TAB

When PlaceholderAPI is installed, SemiClaim registers its expansion automatically. The supplied TAB source supports PlaceholderAPI placeholders and maps Paper 26.3 to its `paper_26_2` implementation. Put the plugin on the Paper backend; TAB on a proxy needs TAB-Bridge to receive backend PAPI placeholders.

To show the phase and countdown beneath each name in TAB's player list, enable its player-list objective in `plugins/TAB/config.yml`:

```yaml
playerlist-objective:
  enabled: true
  value: "0"
  fancy-value: "%semiclaim_status% &f%semiclaim_countdown%"
  title: ""
  render-type: INTEGER
```

TAB's `fancy-value` supports text placeholders in the player list; the status returns legacy green/red color codes and `phase` returns plain text. `%semiclaim_countdown%` counts down to the next transition, so during a raid it counts down to truce restoration. Check the values with `/papi parse me %semiclaim_status%` and `/papi parse me %semiclaim_countdown%` before configuring TAB.

## Settings

The shipped defaults are documented inline in `src/main/resources/config.yml`. The main settings are:

| Setting | Default | Purpose |
|---|---:|---|
| `claim.creation-enabled` | `true` | Whether players can create or expand claims |
| `claim.decay-enabled` | `true` | Whether inactive claims are automatically removed |
| `claim.cost-diamonds` | `4` | Cost per claimed chunk |
| `claim.minimum-gap-chunks` | `3` | Reserved square radius around a new region |
| `claim.decay-days` | `22` | Days since the owner and all fully trusted players were last online before claim decay |
| `claim.logout-resurface-minutes` | `120` | Offline grace period before relocating an untrusted player to the surface on rejoin |
| `claim.max-chunks-per-world` | `350` | Maximum owned chunks per player in each world; `0` is unlimited |
| `claim.max-regions-per-world` | `4` | Maximum owned regions per player in each world; `0` is unlimited |
| `claim.region-title-color` | `GREEN` | Entering claim-name color above the hotbar; named color or hex |
| `trade.max-listings-per-player` | `30` | Maximum active trade advertisements per player |
| `trade.listing-lifetime-days` | `14` | Days before a trade listing expires |
| `raid.time-zone` | `Europe/Berlin` | Time zone used for raid windows |
| `raid.enabled` | `true` | Whether scheduled raid phases run |
| `raid.windows.*` | Listed above | Raid start and end times |
| `raid.break.*` | See config | Base, block-specific, altitude, and repeat-failure chances |
| `raid.occupation.chunk-seconds` | 120 | Occupation seconds for a normal claim chunk |
| `raid.occupation.main-chunk-seconds` | 120 | Occupation seconds for a claim's selected main chunk |
| `raid.occupation.decay-per-second` | 0.1 | Progress seconds lost per second while no raider is inside |
| `raid.break.claim-fatigue-amplifier` | 0 | Mining Fatigue level while an active raider is inside a foreign claim (0 means Mining Fatigue I) |
| `raid.alert-chance` | `0.25` | Chance for a breaking attempt to alert defenders |
| `raid.protection.*` | 24 chunks / 1 item per chunk (minimum 24) | Extra protection eligibility and activation cost |
| `home.warmup-seconds`, `home.glow-seconds` | 30 / 2 | `/home` warmup and initial glow duration |
| `home.enabled` | `true` | Whether bed homes and `/home` teleports are active |
| `horse-armor.damage-reduction.*`, `speed-bonus` | tiered / 0.10 | Damage reduction by armor tier and horse movement bonus |
| `horse-armor.enabled` | `true` | Whether horse armor bonuses are active |
| `combat.enabled` | `true` | Whether SemiClaim's combat limits are active |
| `combat.mace-disabled` | `true` | Whether mace attacks are disabled |
| `combat.spear-max-damage` | 8.0 | Maximum spear damage points per player per tick; spear damage cannot kill a player |
| `combat.crystal-anchor-max-damage` | 2.0 | Maximum player damage points (one heart) from crystals and anchors |
| `combat.explosion-burst-max-damage` | 10.0 | Maximum explosion damage points per player per burst |
| `combat.explosion-burst-window-ticks` | 1200 | Burst window for chained explosions (60 seconds) |
| `combat.riptide-cooldown-seconds` | 5 | Riptide cooldown above sea level and during combat |
| `elytra.enabled` | `false` | Whether players can equip Elytras and glide; also available in `/admin` |
| `explosions.tnt-max-blocks` | 12 | Maximum nearby blocks destroyed by each TNT block |
| `explosions.tnt-radius` | 4.0 | TNT-sized radius for TNT minecart explosions |
| `explosions.tnt-minecart-chain-max-blocks` | 12 | Total blocks a nearby minecart chain may destroy |
| `explosions.tnt-minecart-chain-window-ticks` | 200 | Window for grouping adjacent minecart blasts |
| `fire.spread`, `fire.block-damage` | `false` | Whether fire may spread or burn blocks |

To change a setting, edit the server's config and restart. `saveDefaultConfig()` preserves existing user files.

## Discord raid alerts and account linking

The Rust notifier sends a private Discord DM to the claim owner and all full-trust members (including Managers and Co-Owners) after the first successfully completed block break in that claim during a raid day. The DM contains only `Raid Alert in Region: <region name>`; it does not identify the raider. A cancelled break, failed break chance, mere presence in a claim, or a block outside a foreign claim does not trigger a Discord alert. Each region is deduplicated for that raid date, including across SemiClaim restarts. The bridge is enabled by default, but sends nothing until its HTTPS bot URL and shared secret are configured.

Players link accounts with Discord `/link`. The bot sends the exact `/link CODE` instruction in a private DM; the code expires after five minutes and can be used once. The player runs `/link CODE` in Minecraft. Each Minecraft UUID and Discord account can be linked only once. The bot stores account links and recently handled raid IDs in its deployment data file.

The Rust bot is a separate application in `C:\Users\msdxt\Desktop\NotifierDiscordBot`. In the [Discord Developer Portal](https://discord.com/developers/applications), create an application, open its **Bot** page, add a bot, and copy its token. In Bot-Hosting, create a **Rust Application**, upload the bot folder, and add these deployment environment variables. Keep them private:

- `DISCORD_TOKEN`: the token copied from the Developer Portal.
- `SEMI_CLAIM_API_SECRET`: a randomly generated secret with at least 32 characters. Use the same value in SemiClaim.

Start the deployment and activate a public HTTPS domain in its **Domains** section. To invite the bot, return to its Developer Portal application, open **OAuth2 → URL Generator**, select scopes `bot` and `applications.commands`, leave bot permissions empty, open the generated URL, choose your Discord server, and authorize. The bot needs no public channel permissions; `/link` and raid alerts use private DMs. Users must allow DMs from the bot or server.

The SemiClaim bridge is enabled by default. Put the Bot-Hosting HTTPS domain and the same API secret in `plugins/SemiClaim/config.yml`, then restart:

```yaml
discord:
  enabled: true
  api-url: "https://YOUR-BOT-HOSTING-DOMAIN"
  api-secret: "SAME_RANDOM_SECRET_AS_SEMI_CLAIM_API_SECRET"
```

The API secret can instead be set on the Minecraft server as `SEMICLAIM_DISCORD_API_SECRET`; `SEMICLAIM_DISCORD_API_URL` can override the URL. Keep the bot token and shared secret private. If Discord DMs are disabled for the bot/server, linking and raid alerts cannot reach that user.
