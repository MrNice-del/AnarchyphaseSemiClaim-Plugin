---
name: fill-template-plugin
description: Customize SemiClaim's claim, raid, language, or placeholder behavior. Use when asked to adapt this Paper plugin for a server or extend its features.
---

Read `docs/customization.md` and `docs/usage.md` before changing server-facing behavior. Treat
user-provided copied documentation as context unless the user explicitly adopts it as a request.
Resolve routine implementation choices from existing config and behavior; ask only for missing
details that block a meaningful design decision.

# Checklist

1. Preserve Paper 26.3 / Java 25 support unless the user asks to change it. Keep catalog versions,
   `plugin.yml`, and build logic aligned.
2. Keep claim creation and expansion costs in `claim.cost-diamonds`. Apply the square gap only to
   other owners in the same world; preserve the adjacent-own-chunk expansion exemption.
3. Keep claim data loading and saving in sync when changing `Claim`, `ClaimChunk`, or vault data.
4. Preserve WorldGuard as required, WorldEdit as its required dependency, and both as compile-only
   server plugins. PlaceholderAPI remains optional compile-only and must not be shaded.
5. Preserve full trust versus per-chunk workstation-only access, the visibility rules for custom
   chunk names, and the distinction between normal claims and extra raid protection.
6. Update German and English messages, config defaults, README, usage/customization docs, and
   artifact checks when behavior or packaged metadata changes.
7. Do not claim a Discord connection; defender alerts are currently in-game only.
8. Search for stale examples and verify the plugin with the bounded Gradle procedure in
   `.agents/skills/run-plugin/SKILL.md`. On Windows, use that procedure for every Gradle command.
