# SemiClaim

SemiClaim provides separate Paper/Folia and Bukkit/Spigot builds for Minecraft 26.1–26.3. It includes chunk claims with scheduled raid windows, German/English claim and trade menus that follow the client's Minecraft language, WorldGuard-backed regions, optional PlaceholderAPI placeholders for TAB, and an optional Rust Discord raid notifier.

## Requirements

- Paper/Folia or Bukkit/Spigot 26.1–26.3 with Java 25
- WorldEdit and WorldGuard 7.0.21 (required)
- PlaceholderAPI 2.12.3 or newer (optional, for placeholders)

Install WorldEdit and WorldGuard before SemiClaim. SemiClaim creates a WorldGuard cuboid for each claimed chunk and refuses chunks already protected by another WorldGuard region. WorldGuard's installation guide also lists WorldEdit as a dependency: [WorldGuard installation](https://worldguard.enginehub.org/en/latest/install/).

## What it does

- Claims chunks in the Overworld and Nether. Each new chunk costs four diamonds by default.
- Allows player-versus-player combat inside claims, including against the claim owner. Everyone can activate pressure plates; arrows can activate wooden buttons. Foreign-claim visitors can open ender chests and crafting tables, and trade with villagers and wandering traders, while other denied actions show SemiClaim's red `This is not allowed.` message.
- Reserves a three chunk square radius around the first chunk of each new region; connected claims owned by the same player expand without the distance restriction.
- Protects claims outside the scheduled raid phase. The default windows are Monday–Thursday 20:00–20:30 and Friday–Sunday 19:00–21:00 in `Europe/Berlin` time.
- Limits each player to 350 claimed chunks and 4 regions per world by default. Each chunk costs 4 diamonds, adjacent chunks owned by the same player bypass the square 3-chunk reserve, and every new chunk is refunded when unclaimed.
- Keeps WorldGuard protection active for players without raid mode; raiders receive temporary access only to their current foreign chunk and mine with the configured break chance. Mining Fatigue applies only inside a foreign claim and is removed when the raider leaves. Occupation takes two minutes per chunk and then decays slowly. Raids never remove claim ownership; capturing an extra-protected main chunk disables extra protection until the phase ends and splits vault resources among eligible online attackers by contribution.
- Lets owners grant full claim trust or workstation-only access to anvils in the current chunk. Claim transfers require an online recipient to accept within 60 seconds and are blocked during raid windows. Unknown names are rejected. Private chunk names are visible only to owners and trusted players.
- Shows an entering/leaving message above the hotbar; leaving text is gray, and the entering claim name defaults to green with a configurable color in `claim.region-title-color`.
- Lists every owned chunk with its world, chunk coordinates, block-coordinate range, and private name. Each entry opens controls for naming, trust, main-chunk selection, and unclaiming.
- Automatically unclaims claims after 22 days without the owner or a fully trusted player online. Activity from either one resets that claim's timer; an hourly system task performs cleanup without waiting for a player to return.
- Provides an OP-only `/admin` menu to inspect every claim and its chunk coordinates, and to toggle claim creation, inactivity cleanup, raid phases, homes, horse armor bonuses, combat rules, and Elytras.
- Returns untrusted players who stayed offline for 2 hours after logging out inside a claim to the highest safe spot at that logout location when they rejoin.
- Provides an optional raid-protection mode for qualifying Overworld claims, with a main chunk, occupation, a Region Vault, anonymous defender alerts, and invisibility removal for raiders.
- Shows phase and countdown placeholders when PlaceholderAPI is installed.
- Optionally connects to a Rust Discord bot: `/link` links a Minecraft UUID through a five-minute DM code, and a private raid alert is sent to the owner and fully trusted members only after the first successful block break in a foreign claim.
- Sends each player a private, non-bold Vigil/Truce status two seconds after joining, with the countdown to the next phase and its server-time transition.
- Announces first-time joins globally with the player's all-time join number; the message follows each recipient's German or English language setting.
- Provides a paginated, searchable trade board for selling, wanted items, and services. Listings are contact-only; players arrange and complete every trade in person.
- Turns a successful bed spawn point into the player's persistent single `/home`. `/home` chooses a safe spot beside the bed rather than inside it. The teleport has a 30-second warmup with an actionbar countdown and a subtle particle ring; moving or taking damage does not interrupt it, and the timer pauses during combat.
- Adds a craftable Portable Stable that stores a tamed horse, including its equipment and attributes. Horse armor reduces damage and adds a small speed bonus.
- Applies configurable combat limits: totems do not resurrect, maces are disabled, spear damage is capped and cannot kill a player in one hit, TNT minecart damage cannot one-hit kill players, end crystals and respawn anchors deal at most one heart, and TNT-style blasts destroy at most a small number of blocks.
- Adds a five-second Riptide cooldown above sea level and during combat.
- Disables wearing and gliding with Elytras by default; operators can enable them in `/admin`.

## Commands

| Command | Description |
|---|---|
| `/claim` | Claim the current chunk or expand an adjacent claim you own |
| `/claim menu` | Open the claim menu and claim overview |
| `/claim border` | Toggle a private particle outline of the current claim's outer edge |
| `/claim help` | Show commands, costs, distance, trust, and protection rules |
| `/claim diagnose` | OP-only read-only check of dependencies, configuration, WorldGuard regions, and stored claim data |
| `/claim input <text>` | Command-based fallback for submitting a pending menu prompt |
| `/claim create <name>` | Claim the current chunk, or expand an adjacent claim you own |
| `/claim expand` | Expand an adjacent claim you own |
| `/claim rename <name>` | Rename your claim |
| `/claim chunkname <name|clear>` | Set or clear the private name of this chunk |
| `/region transfer <player>` | Request this claim's transfer; the recipient must use `/accept` or `/deny` within 60 seconds |
| `/claim trust <player>` | Grant full access to your claim |
| `/claim untrust <player>` | Remove full access |
| `/claim workstation <player>` | Allow anvil use in this chunk only |
| `/claim unworkstation <player>` | Remove workstation-only access |
| `/claim main` | Set this chunk as the raid-protection main chunk |
| `/claim protection` | Toggle extra raid protection |
| `/claim delete` | Unclaim only the chunk you are standing in and refund its configured diamond cost |
| `/claim deleteall` | Remove the whole claim, refund every chunk, and return its vault contents |
| `/claim language de|en|auto` | Set a fixed interface language or follow the automatically detected client locale |
| `/raid` | Toggle raid mode once during a raid phase; cancelling locks it until the phase ends |
| `/raidphase start|stop|auto|status` | OP-only raid phase test controls; `auto` restores the configured schedule |
| `/link <code>` | Link your Minecraft UUID to Discord using the bot DM code |
| `/home` | Teleport to the bed where your respawn point was last set |
| `/serverinfo` | Open a guide to claims, raid phases, homes, combat rules, and interactions |
| `/trade` or `/t` | Open the read-only trade board |
| `/trade selling|services|orders` | Open one trade category directly |
| `/trade help` | Show trade commands and supported services |
| `/sell` | List the exact item in your hand at its current amount, negotiable |
| `/sell hand <amount|shulker> [price] [currency]` | List the exact held item, including its properties |
| `/sell <item> [amount|shulker] [price] [currency]` | Advertise a generic item; amount defaults to 1 |
| `/order <item|hand> [amount|shulker] [price] [currency]` | Post a wanted-item request; amount defaults to 1 |
| `/service <service[,service...]> [price|team] [currency]` | Advertise services or look for a team |
| `/trade profile` | Rename or remove your listings and set your meeting point |
| `/trade remove <id>` | Remove one of your listings |
| `/trade setmarket` / `/trade clearmarket` | Set or clear your advertised meeting point |
| `/admin` | Open the OP-only admin menu for claim inspection and feature switches |

Use `/claim` in the chunk you want to claim. Use `/claim menu` to manage claims. The overview lists your regions in pages of 45; left-click a region to view its chunks or right-click it for region settings. In the chunk grid, left-click a chunk for its controls or right-click it to rename it. The detail view can set the main chunk, trust or untrust players, or unclaim that chunk. Stand inside a claim and use `/region transfer <player>` or the emerald in `/claim menu` to request transfer of that whole claim, including all its chunks and WorldGuard ownership. The recipient must be online and accept with `/accept` within 60 seconds; `/deny` declines. Transfers are blocked during raid windows. Other claims are unaffected. `/claim delete` only removes the current chunk and refunds `claim.cost-diamonds`; use `/claim deleteall` to remove the whole claim. The menu also includes claiming, private border particles, language, the Region Vault, and raid protection. Claim-border particles are off by default; owners and fully trusted players can enable or disable their own view in the menu or with `/claim border`, and the preference persists across restarts. When enabled, each player sees the outer border while inside a claim they own or are fully trusted in. Shared edges between adjoining claimed chunks are omitted.

Use `/trade` (or `/t`) to browse active selling, service, and order listings. The emerald cycles categories, the hopper opens filters for players, sorting, and currency, and the green guide book explains the view-only Trade Overview. Ads last 14 days by default. Your profile shows each ad's status and expiry; renewing resets its expiry to 14 days from now, or you can remove it from the market without deleting it. The **Trade Search** spyglass explains its private search for items, services, orders, and players; `/t search <text>` also works. Click a listing to see the advertiser's status and meeting point, then contact them with `/msg`; players complete trades in person. The board never transfers items or currency. `/sell` lists the exact item in your hand; `/sell hand` preserves its enchantments and other properties. Generic `/sell <item>` ads do not require the item to be in your inventory; they are contact-only offers, but creative-only items such as bedrock and end portal frames are rejected. Amounts must fit in one shulker. Manage, renew, deactivate, or remove ads in `/trade profile`. `/trade help` prints the full command guide and available services.

## TAB placeholders

With PlaceholderAPI installed, use these placeholders in TAB or another PAPI-aware plugin:

- `%semiclaim_status%` — `ACTIVE` in red or `TRUCE` in green
- `%semiclaim_phase%` — plain `ACTIVE` or `TRUCE`
- `%semiclaim_countdown%` — time until the next phase transition (`HH:mm:ss`)
- `%semiclaim_truce_time%` — same transition countdown
- `%semiclaim_raid_time%` — time remaining in an active raid

For a line beneath each name in TAB's player list, enable `playerlist-objective` and set `fancy-value` to `%semiclaim_status% &f%semiclaim_countdown%`. See [usage details](docs/usage.md).

## Configuration

Edit `plugins/SemiClaim/config.yml`; most values apply at startup. Discord notifications are enabled by default, but require the Rust bot's HTTPS URL and shared secret before they can send anything. See [usage and configuration](docs/usage.md) for the bot setup and invite instructions. The config controls claim costs and spacing, inactivity decay, raid hours and timezone, home warmup, horse armor bonuses, combat limits, TNT block limits, and fire behavior. The OP-only `/admin` menu can toggle several systems at runtime and saves those switches immediately.

See [usage and configuration](docs/usage.md) for setup details and [releases](docs/releases.md) for versioning.

## Build

Use Java 25 and run:

```text
./gradlew clean build artifactTest
```

The shaded plugin JAR is written to `build/libs/SemiClaim.jar` for stable versions and `build/libs/SemiClaim-<version>.jar` for snapshots. Put it in the server's `plugins/` directory. A live Paper server is needed to verify runtime behavior.
