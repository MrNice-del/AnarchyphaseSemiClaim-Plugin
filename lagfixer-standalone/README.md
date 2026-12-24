# VigilLagFixer

A separate Paper 26.3 / ShreddedPaper plugin containing only the three selected LagFixer modules:
MobAiReducer, EntityLimiter, and RedstoneLimiter. It is not part of SemiClaim.

## Build

Use Java 25 and run gradlew.bat build. The plugin artifact is
build/libs/VigilLagFixer-1.0.0.jar.

## Install

1. Remove the old LagFixer jar from the server plugins folder so its modules do not run twice.
2. Copy VigilLagFixer-1.0.0.jar to plugins.
3. Start the server. Settings are written to plugins/VigilLagFixer/config.yml.

The EntityLimiter defaults match the supplied LagFixer config, including the villager whitelist
and limits of 15 creatures, 3 vehicles, and 5 projectiles per chunk. Items are unlimited.
Redstone thresholds and cooldown also match the source defaults. Overflow purging remains disabled.

Mob AI optimization is enabled for villagers because they were requested. The entity limiter still
whitelists villagers, so it will not cap their spawn counts. Mob AI can be turned off for villagers
with MobAiReducer.values.entities.villagers: false if server behavior needs it.

The uploaded LagFixer warning showed WorldCleanerModule removing entities from a global task
on ShreddedPaper. This plugin does not include that module. Entity-sensitive work in the included
modules is scheduled on the owning region/entity scheduler.