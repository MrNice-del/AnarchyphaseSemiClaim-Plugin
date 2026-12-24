package de.semiclaim.listener;

import de.semiclaim.SemiClaim;
import de.semiclaim.service.CombatTagService;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.player.PlayerRiptideEvent;

/** Applies SemiClaim's global combat and explosive limits. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin reference is an internal service dependency.")
public final class CombatRulesListener implements Listener {

  private final SemiClaim plugin;
  private final CombatTagService combatTags;
  private final Map<UUID, BurstBudget> minecartBudgets = new HashMap<>();
  private final Map<UUID, TickBudget> spearBudgets = new HashMap<>();
  private final List<MinecartBlast> minecartBlasts = new java.util.ArrayList<>();
  private long lastBurstBudgetCleanupTick = Long.MIN_VALUE;
  private long lastSpearBudgetCleanupTick = Long.MIN_VALUE;
  private long lastMinecartBlastCleanupTick = Long.MIN_VALUE;

  /** Creates the combat rules listener. */
  public CombatRulesListener(SemiClaim plugin, CombatTagService combatTags) {
    this.plugin = plugin;
    this.combatTags = combatTags;
  }

  /** Prevents totems from activating while leaving them obtainable and usable as items. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onResurrect(EntityResurrectEvent event) {
    if (isEnabled() && event.getEntity() instanceof Player) {
      event.setCancelled(true);
    }
  }

  /** Applies damage caps to spears, crystal/anchor blasts, and explosion bursts. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onDamage(EntityDamageEvent event) {
    if (!isEnabled()) {
      return;
    }
    DamageType damageType = event.getDamageSource().getDamageType();
    Entity direct = event.getDamageSource().getDirectEntity();
    Entity causing = event.getDamageSource().getCausingEntity();
    if (event.getEntity() instanceof Player && damageType.equals(DamageType.SPEAR)) {
      capSpearDamage(event);
      return;
    }
    if (event.getEntity() instanceof Player
        && (direct instanceof EnderCrystal || causing instanceof EnderCrystal
        || damageType.equals(DamageType.PLAYER_EXPLOSION)
        || damageType.equals(DamageType.BAD_RESPAWN_POINT))) {
      double maximum = Math.max(0.0, Math.min(2.0,
          plugin.getConfig().getDouble("combat.crystal-anchor-max-damage", 2.0)));
      event.setDamage(Math.min(maximum, event.getDamage()));
      return;
    }
    if (plugin.getConfig().getBoolean("combat.mace-disabled", true)
        && (damageType.equals(DamageType.MACE_SMASH) || attackerUses(event, Material.MACE))) {
      event.setCancelled(true);
      return;
    }
    boolean minecartSource = direct instanceof ExplosiveMinecart
        || causing instanceof ExplosiveMinecart;
    if (event.getEntity() instanceof Player
        && (minecartSource || damageType.equals(DamageType.EXPLOSION))) {
      double configuredMaximum = plugin.getConfig().getDouble("combat.explosion-burst-max-damage",
          plugin.getConfig().getDouble("combat.tnt-minecart-max-damage", 10.0));
      capBurstDamage(event, Math.max(0.0, Math.min(10.0, configuredMaximum)), minecartBudgets);
    }
  }

  private void capSpearDamage(EntityDamageEvent event) {
    Player victim = (Player) event.getEntity();
    long currentTick = de.semiclaim.ServerTasks.currentTick();
    if (lastSpearBudgetCleanupTick != currentTick) {
      spearBudgets.entrySet().removeIf(entry -> currentTick - entry.getValue().tick() >= 1);
      lastSpearBudgetCleanupTick = currentTick;
    }
    TickBudget budget = spearBudgets.compute(victim.getUniqueId(), (id, existing) ->
        existing == null || existing.tick() != currentTick
            ? new TickBudget(currentTick, 0.0) : existing);
    double maximum = Math.max(0.0,
        Math.min(5.0, plugin.getConfig().getDouble("combat.spear-max-damage", 5.0)));
    double damageRemaining = Math.max(0.0, maximum - budget.used());
    double nonLethalLimit = Math.max(0.0, victim.getHealth() - 1.0);
    double applied = Math.min(Math.max(0.0, event.getDamage()),
        Math.min(damageRemaining, nonLethalLimit));
    event.setDamage(applied);
    spearBudgets.put(victim.getUniqueId(), new TickBudget(currentTick, budget.used() + applied));
  }

  /** Removes explosion block damage from End Crystals and caps TNT/minecart blast blocks. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onEntityExplosion(EntityExplodeEvent event) {
    if (event.getEntity() instanceof Creeper) {
      clearBlockDamage(event);
      return;
    }
    if (!isEnabled()) {
      return;
    }
    if (event.getEntity() instanceof EnderCrystal) {
      clearBlockDamage(event);
      return;
    }
    if (event.getEntity() instanceof ExplosiveMinecart) {
      limitMinecartChainBlocks(event);
    } else if (event.getEntity() instanceof TNTPrimed) {
      limitBlocks(event.blockList(), event.getLocation());
    } else {
      return;
    }
  }

  /** Enforces the nearby-block limit on explosive minecart primes. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onMinecartPrime(ExplosionPrimeEvent event) {
    if (isEnabled() && event.getEntity() instanceof ExplosiveMinecart) {
      float radius = (float) Math.max(0.0,
          plugin.getConfig().getDouble("explosions.tnt-radius", 4.0));
      event.setRadius(radius);
    }
  }

  /** Stops respawn-anchor block destruction at both ends of block-explosion handling. */
  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void onAnchorExplosionStart(BlockExplodeEvent event) {
    stopAnchorBlockDamage(event);
  }

  /** Clears anchor blocks again after other regular-priority explosion listeners ran. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onAnchorExplosionEnd(BlockExplodeEvent event) {
    stopAnchorBlockDamage(event);
  }

  /** Adds the configured Riptide delay above sea level and during combat. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onRiptide(PlayerRiptideEvent event) {
    if (!isEnabled()) {
      return;
    }
    Player player = event.getPlayer();
    if (player.getLocation().getY() > player.getWorld().getSeaLevel()
        || combatTags.isTagged(player)) {
      int seconds = Math.max(0, plugin.getConfig().getInt("combat.riptide-cooldown-seconds", 5));
      player.setCooldown(Material.TRIDENT, seconds * 20);
    }
  }

  private void capBurstDamage(EntityDamageEvent event, double configuredMaximum,
      Map<UUID, BurstBudget> budgets) {
    Player victim = (Player) event.getEntity();
    long currentTick = de.semiclaim.ServerTasks.currentTick();
    long windowTicks = Math.max(1, plugin.getConfig().getLong("combat.explosion-burst-window-ticks",
        plugin.getConfig().getLong("combat.tnt-minecart-damage-window-ticks", 1200L)));
    if (lastBurstBudgetCleanupTick != currentTick) {
      budgets.entrySet().removeIf(entry -> currentTick - entry.getValue().lastDamageTick()
          >= windowTicks);
      lastBurstBudgetCleanupTick = currentTick;
    }
    BurstBudget budget = budgets.compute(victim.getUniqueId(), (id, existing) ->
        existing == null || currentTick - existing.lastDamageTick() >= windowTicks
            ? new BurstBudget(currentTick, 0.0) : existing);
    double burstRemaining = Math.max(0.0, configuredMaximum - budget.used());
    double nonLethalLimit = Math.max(0.0, victim.getHealth() - 1.0);
    double applied = Math.min(event.getDamage(), Math.min(burstRemaining, nonLethalLimit));
    event.setDamage(applied);
    budgets.put(victim.getUniqueId(),
        new BurstBudget(currentTick, budget.used() + applied));
  }

  private void limitMinecartChainBlocks(EntityExplodeEvent event) {
    long currentTick = de.semiclaim.ServerTasks.currentTick();
    long windowTicks = Math.max(1,
        plugin.getConfig().getLong("explosions.tnt-minecart-chain-window-ticks", 200L));
    if (lastMinecartBlastCleanupTick != currentTick) {
      minecartBlasts.removeIf(blast -> currentTick - blast.lastTick >= windowTicks);
      lastMinecartBlastCleanupTick = currentTick;
    }
    org.bukkit.Location origin = event.getLocation();
    MinecartBlast blast = minecartBlasts.stream()
        .filter(candidate -> candidate.location.getWorld().equals(origin.getWorld())
            && currentTick - candidate.lastTick < windowTicks
            && candidate.location.distanceSquared(origin) <= 64.0)
        .min(Comparator.comparingDouble(candidate -> candidate.location.distanceSquared(origin)))
        .orElseGet(() -> {
          MinecartBlast created = new MinecartBlast(origin, currentTick);
          minecartBlasts.add(created);
          return created;
        });
    blast.location = origin.clone();
    blast.lastTick = currentTick;
    int maxChainBlocks = Math.max(0,
        plugin.getConfig().getInt("explosions.tnt-minecart-chain-max-blocks", 12));
    event.blockList().sort(Comparator.comparingDouble(block -> distanceSquared(block, origin)));
    Iterator<org.bukkit.block.Block> blocks = event.blockList().iterator();
    while (blocks.hasNext()) {
      org.bukkit.block.Block block = blocks.next();
      BlockPosition position = new BlockPosition(block.getWorld().getUID(), block.getX(),
          block.getY(), block.getZ());
      if (blast.blocks.contains(position) || blast.blocks.size() >= maxChainBlocks) {
        blocks.remove();
      } else {
        blast.blocks.add(position);
      }
    }
  }

  private void stopAnchorBlockDamage(BlockExplodeEvent event) {
    if (isEnabled() && event.getExplodedBlockState().getType() == Material.RESPAWN_ANCHOR) {
      event.setCancelled(true);
      event.blockList().clear();
      event.setYield(0.0f);
    }
  }

  private void limitBlocks(java.util.List<org.bukkit.block.Block> blocks,
      org.bukkit.Location origin) {
    int maxBlocks = Math.max(0, plugin.getConfig().getInt("explosions.tnt-max-blocks", 12));
    blocks.sort(Comparator.comparingDouble(block -> distanceSquared(block, origin)));
    while (blocks.size() > maxBlocks) {
      blocks.remove(blocks.size() - 1);
    }
  }

  private static double distanceSquared(org.bukkit.block.Block block, org.bukkit.Location origin) {
    double dx = block.getX() - origin.getX();
    double dy = block.getY() - origin.getY();
    double dz = block.getZ() - origin.getZ();
    return dx * dx + dy * dy + dz * dz;
  }

  private void clearBlockDamage(EntityExplodeEvent event) {
    event.blockList().clear();
    event.setYield(0.0f);
  }

  private boolean isEnabled() {
    return plugin.getConfig().getBoolean("combat.enabled", true);
  }

  private boolean attackerUses(EntityDamageEvent event, Material material) {
    Entity attacker = event.getDamageSource().getCausingEntity();
    if (!(attacker instanceof LivingEntity living)) {
      return false;
    }
    org.bukkit.inventory.EntityEquipment equipment = living.getEquipment();
    return equipment != null && (equipment.getItemInMainHand().getType() == material
        || equipment.getItemInOffHand().getType() == material);
  }

  private record BurstBudget(long lastDamageTick, double used) {}

  private record TickBudget(long tick, double used) {}

  private record BlockPosition(UUID worldId, int x, int y, int z) {}

  private static final class MinecartBlast {
    private org.bukkit.Location location;
    private final Set<BlockPosition> blocks = new HashSet<>();
    private long lastTick;

    private MinecartBlast(org.bukkit.Location location, long tick) {
      this.location = location;
      this.lastTick = tick;
    }
  }
}
