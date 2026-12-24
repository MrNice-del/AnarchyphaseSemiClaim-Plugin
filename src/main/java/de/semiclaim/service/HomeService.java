package de.semiclaim.service;

import de.semiclaim.ClaimMessages;
import de.semiclaim.SemiClaim;
import de.semiclaim.ServerTasks;
import de.semiclaim.model.Claim;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Bed;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSpawnChangeEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Stores bed homes and runs the delayed /home teleport effect. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin, claim service, and messages are internal dependencies.")
public final class HomeService implements Listener {

  private static final int PARTICLE_COUNT = 8;
  private static final double PARTICLE_RADIUS = 0.58;
  private static final double[] RING_X = new double[PARTICLE_COUNT];
  private static final double[] RING_Z = new double[PARTICLE_COUNT];

  static {
    for (int point = 0; point < PARTICLE_COUNT; point++) {
      double angle = (Math.PI * 2.0 * point) / PARTICLE_COUNT;
      RING_X[point] = Math.cos(angle) * PARTICLE_RADIUS;
      RING_Z[point] = Math.sin(angle) * PARTICLE_RADIUS;
    }
  }

  private static final Particle.DustOptions HOME_DUST =
      new Particle.DustOptions(Color.fromRGB(255, 90, 190), 0.7f);

  private final SemiClaim plugin;
  private final ClaimService claims;
  private final ClaimMessages messages;
  private final CombatTagService combatTags;
  private static final long CANCEL_COOLDOWN_NANOS = 10_000_000_000L;
  private final Map<UUID, PendingHome> pending = new HashMap<>();
  private final ConcurrentMap<UUID, Long> cancelCooldowns = new ConcurrentHashMap<>();
  private boolean paperSpawnEventRegistered;

  /** Removes only elapsed cooldowns, including those of disconnected players. */
  public void purgeExpiredCooldowns() {
    long now = System.nanoTime();
    cancelCooldowns.values().removeIf(until -> until - now <= 0);
  }

  /** Creates the home service. */
  public HomeService(SemiClaim plugin, ClaimService claims, ClaimMessages messages,
      CombatTagService combatTags) {
    this.plugin = plugin;
    this.claims = claims;
    this.messages = messages;
    this.combatTags = combatTags;
  }

  /** Rejects bed spawn points inside claims that the player cannot use. */
  @EventHandler(priority = EventPriority.HIGHEST)
  public void onSpawnChange(PlayerSpawnChangeEvent event) {
    if (paperSpawnEventRegistered) {
      return;
    }
    Location spawn = event.getNewSpawn();
    if (event.getCause() != PlayerSpawnChangeEvent.Cause.BED || spawn == null) {
      return;
    }
    if (rejectBedSpawn(event.getPlayer(), spawn)) {
      event.setCancelled(true);
    }
  }

  /** Saves only successfully accepted bed spawn changes as the player's single home. */
  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void onBedSpawnAccepted(PlayerSpawnChangeEvent event) {
    if (paperSpawnEventRegistered) {
      return;
    }
    Location spawn = event.getNewSpawn();
    if (event.getCause() != PlayerSpawnChangeEvent.Cause.BED || spawn == null
        || !plugin.getConfig().getBoolean("home.enabled", true)) {
      return;
    }
    saveBedSpawn(event.getPlayer(), spawn);
  }

  /** Sets whether Paper's spawn event replaces the Bukkit spawn-change fallback. */
  public void setPaperSpawnEventRegistered(boolean registered) {
    paperSpawnEventRegistered = registered;
  }

  /** Rejects a bed respawn point inside a claim unless its player has claim access. */
  public boolean rejectBedSpawn(Player player, Location spawn) {
    if (spawn == null) {
      return false;
    }
    Claim claim = claims.getAt(spawn);
    if (claim == null || isAdmin(player)
        || claims.isOwnerOrTrusted(claim, player.getUniqueId())) {
      return false;
    }
    messages.send(player, "bed-foreign-claim");
    messages.failure(player);
    return true;
  }

  /** Saves the accepted bed location after safely loading its chunk. */
  public void saveBedSpawn(Player player, Location spawn) {
    if (spawn == null || !plugin.getConfig().getBoolean("home.enabled", true)) {
      return;
    }
    findSafeBedLocations(spawn, locations -> runForPlayer(player, () -> {
      if (!player.isOnline()) {
        return;
      }
      Location home = firstAllowedLocation(player, locations);
      if (home == null) {
        showHomeError(player);
        return;
      }
      plugin.getStore().setHome(player.getUniqueId(), home);
      plugin.getStore().save();
      de.semiclaim.PlatformText.actionBar(player, MiniMessage.miniMessage().deserialize(
          messages.render(player, "home-saved")));
    }));
  }

  /** Begins or cancels the player's pending home teleport. */
  public void teleportHome(Player player) {
    UUID playerId = player.getUniqueId();
    if (pending.containsKey(playerId)) {
      cancel(player, true);
      cancelCooldowns.put(playerId, System.nanoTime() + CANCEL_COOLDOWN_NANOS);
      messages.send(player, "home-cancel-cooldown-start", 10);
      return;
    }
    Long cooldownUntil = cancelCooldowns.get(playerId);
    if (cooldownUntil != null) {
      long remainingNanos = cooldownUntil - System.nanoTime();
      if (remainingNanos > 0) {
        int remainingSeconds = (int) ((remainingNanos + 999_999_999L) / 1_000_000_000L);
        messages.send(player, "home-cancel-cooldown", remainingSeconds);
        return;
      }
      cancelCooldowns.remove(playerId, cooldownUntil);
    }
    if (!plugin.getConfig().getBoolean("home.enabled", true)) {
      messages.send(player, "feature-disabled");
      messages.failure(player);
      return;
    }

    Location target = plugin.getStore().getHome(playerId);
    if (target == null) {
      messages.send(player, "home-not-set");
      messages.failure(player);
      return;
    }
    if (!canUseHomeLocation(player, target)) {
      messages.send(player, "home-foreign-claim");
      messages.failure(player);
      return;
    }

    int seconds = Math.max(1, plugin.getConfig().getInt("home.warmup-seconds", 30));
    PendingHome action = new PendingHome(seconds * 20);
    pending.put(playerId, action);
    runForPlayer(player, () -> {
      if (pending.get(playerId) == action && player.isOnline()) {
        beginWarmup(player, action, target, seconds);
      }
    });
  }

  private void beginWarmup(Player player, PendingHome action, Location target, int seconds) {
    action.target = target;
    int glowSeconds = Math.max(0, plugin.getConfig().getInt("home.glow-seconds", 2));
    if (glowSeconds > 0) {
      player.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, glowSeconds * 20,
          0, false, false, true));
    }
    player.getWorld().playSound(player.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.75f, 1.1f);
    TeleportParticleEffects.start(player);
    de.semiclaim.PlatformText.actionBar(player, countdown(player, seconds));
    action.task = ServerTasks.runForEntityTimer(plugin, player,
        () -> tick(player, action), null, 4L, 4L);
    if (action.task == null) {
      pending.remove(player.getUniqueId(), action);
      de.semiclaim.PlatformText.actionBar(player, Component.empty());
    }
  }

  /** Cancels a pending teleport when its player leaves. */
  @EventHandler
  public void onQuit(PlayerQuitEvent event) {
    cancel(event.getPlayer(), false);
  }

  private void tick(Player player, PendingHome action) {
    if (!player.isOnline() || pending.get(player.getUniqueId()) != action) {
      cancelTask(action);
      return;
    }
    if (!plugin.getConfig().getBoolean("home.enabled", true)) {
      cancel(player, true);
      return;
    }
    if (combatTags.isTagged(player)) {
      return;
    }
    action.elapsedTicks += 4;
    if (action.elapsedTicks >= action.totalTicks) {
      cancelTask(action);
      findSafeBedLocations(action.target, locations -> runForPlayer(player, () -> {
        if (pending.get(player.getUniqueId()) != action || !player.isOnline()) {
          return;
        }
        Location target = firstAllowedLocation(player, locations);
        if (target == null) {
          pending.remove(player.getUniqueId(), action);
          showHomeError(player);
          return;
        }
        pending.remove(player.getUniqueId(), action);
        HorseTeleportService.teleport(player, target, plugin)
            .whenComplete((success, error) -> runForPlayer(player, () -> {
              if (error != null || !Boolean.TRUE.equals(success)) {
                showHomeError(player);
                return;
              }
              TeleportParticleEffects.arrival(player);
              de.semiclaim.PlatformText.actionBar(player, Component.empty());
            }));
      }));
      return;
    }
    int secondsRemaining = (action.totalTicks - action.elapsedTicks + 19) / 20;
    if (secondsRemaining != action.lastShownSeconds) {
      de.semiclaim.PlatformText.actionBar(player, countdown(player, secondsRemaining));
      action.lastShownSeconds = secondsRemaining;
    }
    spawnRing(player);
    TeleportParticleEffects.progress(player, action.elapsedTicks);
  }

  private void spawnRing(Player player) {
    Location location = player.getLocation();
    double centerX = location.getX();
    double centerY = location.getY() + 0.95;
    double centerZ = location.getZ();
    for (int point = 0; point < PARTICLE_COUNT; point++) {
      player.spawnParticle(Particle.DUST, centerX + RING_X[point], centerY,
          centerZ + RING_Z[point], 1, 0, 0, 0, HOME_DUST);
    }
  }

  private Component countdown(Player player, int seconds) {
    String rendered = messages.render(player, "home-countdown", seconds);
    return MiniMessage.miniMessage().deserialize(rendered);
  }

  private void cancel(Player player, boolean notify) {
    PendingHome action = pending.remove(player.getUniqueId());
    if (action == null) {
      return;
    }
    cancelTask(action);
    if (player.isOnline()) {
      de.semiclaim.PlatformText.actionBar(player, notify ? MiniMessage.miniMessage().deserialize(
          messages.render(player, "home-cancelled")) : Component.empty());
    }
  }

  private boolean isAdmin(Player player) {
    return player.hasPermission("semiclaim.admin");
  }

  private boolean canUseHomeLocation(Player player, Location location) {
    Claim claim = claims.getAt(location);
    return claim == null || isAdmin(player)
        || claims.isOwnerOrTrusted(claim, player.getUniqueId());
  }

  private void findSafeBedLocations(Location reference,
      java.util.function.Consumer<List<Location>> callback) {
    if (reference.getWorld() == null) {
      callback.accept(List.of());
      return;
    }
    Location snapshot = reference.clone();
    int chunkX = snapshot.getBlockX() >> 4;
    int chunkZ = snapshot.getBlockZ() >> 4;
    if (loadBedChunkAsync(snapshot, chunkX, chunkZ, callback)) {
      return;
    }
    ServerTasks.runAtLocation(plugin, snapshot, () -> {
      snapshot.getWorld().getChunkAt(chunkX, chunkZ);
      callback.accept(safeBedLocations(snapshot));
    });
  }

  private boolean loadBedChunkAsync(Location snapshot, int chunkX, int chunkZ,
      java.util.function.Consumer<List<Location>> callback) {
    try {
      Method loadChunk = snapshot.getWorld().getClass().getMethod("getChunkAtAsync",
          int.class, int.class, boolean.class);
      Object result = loadChunk.invoke(snapshot.getWorld(), chunkX, chunkZ, true);
      if (!(result instanceof CompletableFuture<?> future)) {
        return false;
      }
      future.whenComplete((chunk, error) -> {
        if (error != null || chunk == null) {
          callback.accept(List.of());
        } else {
          ServerTasks.runAtLocation(plugin, snapshot,
              () -> callback.accept(safeBedLocations(snapshot)));
        }
      });
      return true;
    } catch (ReflectiveOperationException exception) {
      return false;
    }
  }

  private List<Location> safeBedLocations(Location reference) {
    Block bed = findBed(reference);
    if (bed == null) {
      return isSafeLanding(reference) ? List.of(reference.clone()) : List.of();
    }

    List<Location> candidates = new ArrayList<>();
    int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    for (int[] side : sides) {
      for (int deltaY = -1; deltaY <= 1; deltaY++) {
        Block candidate = bed.getWorld().getBlockAt(bed.getX() + side[0],
            bed.getY() + deltaY, bed.getZ() + side[1]);
        if (isSafeLanding(candidate)) {
          candidates.add(new Location(reference.getWorld(), candidate.getX() + 0.5,
              candidate.getY(), candidate.getZ() + 0.5, reference.getYaw(),
              reference.getPitch()));
        }
      }
    }
    candidates.sort(Comparator.comparingDouble(candidate -> candidate.distanceSquared(reference)));
    return candidates;
  }

  private Location firstAllowedLocation(Player player, List<Location> candidates) {
    for (Location candidate : candidates) {
      if (canUseHomeLocation(player, candidate)) {
        return candidate;
      }
    }
    return null;
  }

  private void runForPlayer(Player player, Runnable action) {
    ServerTasks.runForEntity(plugin, player, action, null);
  }

  private void showHomeError(Player player) {
    de.semiclaim.PlatformText.actionBar(player, MiniMessage.miniMessage().deserialize(
        messages.render(player, "home-no-safe-location")));
  }

  private void cancelTask(PendingHome action) {
    if (action.task != null) {
      action.task.cancel();
      action.task = null;
    }
  }

  private Block findBed(Location reference) {
    Block nearest = null;
    double nearestDistance = Double.MAX_VALUE;
    for (int x = reference.getBlockX() - 2; x <= reference.getBlockX() + 2; x++) {
      for (int y = reference.getBlockY() - 1; y <= reference.getBlockY() + 1; y++) {
        for (int z = reference.getBlockZ() - 2; z <= reference.getBlockZ() + 2; z++) {
          Block candidate = reference.getWorld().getBlockAt(x, y, z);
          if (candidate.getBlockData() instanceof Bed) {
            double distance = candidate.getLocation().distanceSquared(reference);
            if (distance < nearestDistance) {
              nearest = candidate;
              nearestDistance = distance;
            }
          }
        }
      }
    }
    return nearest;
  }

  private boolean isSafeLanding(Location location) {
    if (location.getWorld() == null) {
      return false;
    }
    return isSafeLanding(location.getBlock());
  }

  private boolean isSafeLanding(Block feet) {
    Block floor = feet.getRelative(0, -1, 0);
    Block head = feet.getRelative(0, 1, 0);
    Material floorType = floor.getType();
    return floorType.isSolid() && !isHazard(floorType) && !floor.isLiquid()
        && feet.isPassable() && head.isPassable() && !feet.isLiquid() && !head.isLiquid()
        && !isHazard(feet.getType()) && !isHazard(head.getType());
  }

  private boolean isHazard(Material material) {
    return material == Material.LAVA || material == Material.FIRE || material == Material.SOUL_FIRE
        || material == Material.CACTUS || material == Material.MAGMA_BLOCK
        || material == Material.CAMPFIRE || material == Material.SOUL_CAMPFIRE
        || material == Material.POWDER_SNOW || material == Material.WITHER_ROSE
        || material == Material.SWEET_BERRY_BUSH;
  }

  private static final class PendingHome {
    private Location target;
    private final int totalTicks;
    private ServerTasks.TaskHandle task;
    private int elapsedTicks;
    private int lastShownSeconds;

    private PendingHome(int totalTicks) {
      this.totalTicks = totalTicks;
      this.lastShownSeconds = (totalTicks + 19) / 20;
    }
  }
}
