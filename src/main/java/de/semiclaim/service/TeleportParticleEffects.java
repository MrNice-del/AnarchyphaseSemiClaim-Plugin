package de.semiclaim.service;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

/** Small particle cues for delayed player teleports. */
public final class TeleportParticleEffects {

  private static final long PORTAL_INTERVAL_TICKS = 20L;

  private TeleportParticleEffects() {}

  /** Emits a brief, light end-rod burst when the warmup starts. */
  public static void start(Player player) {
    Location center = player.getLocation().add(0.0, 0.95, 0.0);
    player.spawnParticle(Particle.END_ROD, center, 10, 0.32, 0.48, 0.32, 0.08);
  }

  /** Emits a small pair of portal particle sprays above the player once per second. */
  public static void progress(Player player, long elapsedTicks) {
    if (elapsedTicks > 0L && elapsedTicks % PORTAL_INTERVAL_TICKS == 0L) {
      spawnPortalSpray(player, 4);
    }
  }

  /** Emits a slightly larger portal spray after a successful teleport. */
  public static void arrival(Player player) {
    spawnPortalSpray(player, 6);
  }

  private static void spawnPortalSpray(Player player, int countPerAxis) {
    Location above = player.getLocation().add(0.0, 2.0, 0.0);
    // Bukkit exposes Java's portal particle as one type; the two low-count sprays
    // use perpendicular offsets to create the requested east-west/north-south look.
    player.spawnParticle(Particle.PORTAL, above, countPerAxis, 0.22, 0.04, 0.0, 0.01);
    player.spawnParticle(Particle.PORTAL, above, countPerAxis, 0.0, 0.04, 0.22, 0.01);
  }
}
