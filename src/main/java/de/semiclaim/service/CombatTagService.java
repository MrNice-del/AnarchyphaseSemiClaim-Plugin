package de.semiclaim.service;

import de.semiclaim.SemiClaim;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

/** Tracks short PvP combat tags shared by teleport and horse-storage mechanics. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin reference is an internal service dependency.")
public final class CombatTagService implements Listener {

  private final SemiClaim plugin;
  private final ConcurrentMap<UUID, Long> taggedUntil = new ConcurrentHashMap<>();

  /** Creates the combat-tag listener. */
  public CombatTagService(SemiClaim plugin) {
    this.plugin = plugin;
  }

  /** Applies the configured tag to both players after player-versus-player damage. */
  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void onPlayerDamage(EntityDamageByEntityEvent event) {
    if (!(event.getEntity() instanceof Player victim)) {
      return;
    }
    Player attacker = playerDamager(event.getDamager());
    if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId())) {
      return;
    }
    long durationMillis = Math.max(0,
        plugin.getConfig().getInt("combat.tag-seconds", 10)) * 1000L;
    if (durationMillis == 0) {
      return;
    }
    long expiry = System.currentTimeMillis() + durationMillis;
    taggedUntil.put(victim.getUniqueId(), expiry);
    taggedUntil.put(attacker.getUniqueId(), expiry);
  }

  /** Discards expired tags even if a player never checks their tag again. */
  public void purgeExpiredTags() {
    long now = System.currentTimeMillis();
    taggedUntil.values().removeIf(until -> until <= now);
  }

  /** Returns whether a player is still inside the combat-tag window. */
  public boolean isTagged(Player player) {
    Long expiry = taggedUntil.get(player.getUniqueId());
    if (expiry == null) {
      return false;
    }
    if (expiry <= System.currentTimeMillis()) {
      taggedUntil.remove(player.getUniqueId(), expiry);
      return false;
    }
    return true;
  }

  private Player playerDamager(Entity damager) {
    if (damager instanceof Player player) {
      return player;
    }
    if (damager instanceof Projectile projectile
        && projectile.getShooter() instanceof Player player) {
      return player;
    }
    return null;
  }
}
