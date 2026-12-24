package de.semiclaim.listener;

import de.semiclaim.ClaimMessages;
import de.semiclaim.SemiClaim;
import de.semiclaim.ServerTasks;
import de.semiclaim.data.ClaimStore.PendingLogout;
import de.semiclaim.model.Claim;
import de.semiclaim.model.ClaimArea;
import de.semiclaim.model.ClaimChunk;
import de.semiclaim.service.ClaimBorderService;
import de.semiclaim.service.ClaimService;
import de.semiclaim.service.DiscordBridgeService;
import de.semiclaim.service.RaidService;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Duration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockRedstoneEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.potion.PotionEffectType;

/** WorldGuard-aware protection and player feedback for SemiClaim chunks. */
@SuppressFBWarnings(value = {"EI_EXPOSE_REP2", "PREDICTABLE_RANDOM"},
    justification = "Internal services; randomness is for gameplay, not secrets.")
@SuppressWarnings("checkstyle:MissingJavadocMethod")
public final class ClaimListener implements Listener {

  private final SemiClaim plugin;
  private final ClaimService claims;
  private final ClaimBorderService borders;
  private final RaidService raids;
  private final DiscordBridgeService discord;
  private final ClaimMessages messages;
  private final Map<UUID, RegionMessageState> lastRegionState = new HashMap<>();
  private final Map<BlockBreakKey, Integer> failedBreaks = new HashMap<>();
  private final Map<AlertCooldownKey, Long> alertCooldowns = new ConcurrentHashMap<>();
  private final Map<UUID, Long> denialMessageCooldowns = new HashMap<>();
  private boolean paperBeaconEventRegistered;

  /** Creates the protection event listener. */
  public ClaimListener(SemiClaim plugin, ClaimService claims, ClaimBorderService borders,
      RaidService raids, DiscordBridgeService discord, ClaimMessages messages) {
    this.plugin = plugin;
    this.claims = claims;
    this.borders = borders;
    this.raids = raids;
    this.discord = discord;
    this.messages = messages;
  }

  @EventHandler
  public void onJoin(PlayerJoinEvent event) {
    Player player = event.getPlayer();
    claims.updateOwnerOnline(player.getUniqueId(), System.currentTimeMillis());
    updateRegionMessage(player, true);
    processPendingLogout(player);
    raids.updateMiningFatigue(player, player.getLocation());
    raids.resumeRaidActionBar(player);
  }

  @EventHandler
  public void onQuit(PlayerQuitEvent event) {
    Player player = event.getPlayer();
    Claim claim = claims.getAt(player.getLocation());
    UUID playerId = player.getUniqueId();
    if (claim != null) {
      int x = player.getLocation().getBlockX();
      int z = player.getLocation().getBlockZ();
      ClaimChunk chunk = claims.getChunkAt(player.getWorld(), x >> 4, z >> 4);
      if (!isTrustedAt(playerId, claim, chunk)) {
        plugin.getStore().setPendingLogout(playerId, new PendingLogout(claim.getId(),
            player.getWorld().getUID(), x, z, System.currentTimeMillis()));
      } else {
        plugin.getStore().clearPendingLogout(playerId);
      }
    } else {
      plugin.getStore().clearPendingLogout(playerId);
    }
    claims.updateOwnerOnline(playerId, System.currentTimeMillis());
    claims.stopAutoClaim(playerId);
    raids.clearRaidModeAccess(player);
    raids.clearRaidActionBar(player);
    player.removePotionEffect(PotionEffectType.MINING_FATIGUE);
    lastRegionState.remove(playerId);
    denialMessageCooldowns.remove(playerId);
  }

  @EventHandler
  public void onWorldChange(PlayerChangedWorldEvent event) {
    Player player = event.getPlayer();
    updateRegionMessage(player, true);
    raids.updateMiningFatigue(player, player.getLocation());
  }

  @EventHandler(ignoreCancelled = true)
  public void onMove(PlayerMoveEvent event) {
    if (event.getTo() == null
        || (event.getFrom().getBlockX() >> 4) == (event.getTo().getBlockX() >> 4)
        && (event.getFrom().getBlockZ() >> 4) == (event.getTo().getBlockZ() >> 4)
        && event.getFrom().getWorld().equals(event.getTo().getWorld())) {
      return;
    }
    raids.updateMiningFatigue(event.getPlayer(), event.getTo());
    updateRegionMessage(event.getPlayer(), event.getTo(), false);
    Player player = event.getPlayer();
    if (claims.isAutoClaimEnabled(player.getUniqueId())
        && claims.getAt(event.getTo()) == null) {
      claims.createOrExpand(player, null);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onBlockDamage(BlockDamageEvent event) {
    Player player = event.getPlayer();
    Claim claim = claims.getAt(event.getBlock().getLocation());
    if (claim == null) {
      return;
    }
    if (isAdmin(player) && !raids.shouldEnforceWorldGuardProtection(player, claim)) {
      event.setCancelled(false);
      return;
    }
    if (isAdmin(player)) {
      return;
    }
    ClaimChunk chunk = claims.getChunkAt(event.getBlock().getWorld(), event.getBlock().getX() >> 4,
        event.getBlock().getZ() >> 4);
    if (claims.hasAccess(claim, chunk, player.getUniqueId())) {
      return;
    }
    if (chunk.getWorkstationTrusted().contains(player.getUniqueId())) {
      deny(player, event);
      return;
    }
    if (!raids.isRaidActive() || !raids.isInRaidMode(player)) {
      deny(player, event);
      return;
    }
    boolean allowed = raids.canBreakBlocks(player, claim, chunk, event.getBlock().getY());
    event.setCancelled(!allowed);
    if (!allowed) {
      if (raids.requiresOccupation(claim, event.getBlock().getY())) {
        sendRaidActionBar(player, "occupy-first");
      }
    } else {
      Block block = event.getBlock();
      BlockBreakKey key = new BlockBreakKey(player.getUniqueId(), block.getWorld().getUID(),
          block.getX(), block.getY(), block.getZ());
      int percent = (int) Math.round(breakChance(block, key) * 100);
      sendBreakChance(player, claim, percent);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onBlockBreak(BlockBreakEvent event) {
    Player player = event.getPlayer();
    Block block = event.getBlock();
    Claim claim = claims.getAt(block.getLocation());
    if (claim == null) {
      return;
    }
    if (isAdmin(player) && !raids.shouldEnforceWorldGuardProtection(player, claim)) {
      event.setCancelled(false);
      return;
    }
    if (isAdmin(player)) {
      return;
    }
    ClaimChunk chunk = claims.getChunkAt(block.getWorld(), block.getX() >> 4, block.getZ() >> 4);
    if (claims.hasAccess(claim, chunk, player.getUniqueId())) {
      return;
    }
    if (chunk.getWorkstationTrusted().contains(player.getUniqueId())) {
      deny(player, event);
      return;
    }
    if (!raids.isRaidActive() || !raids.isInRaidMode(player)) {
      deny(player, event);
      return;
    }
    if (raids.requiresOccupation(claim, block.getY())
        && !raids.isOccupied(claim, chunk)) {
      event.setCancelled(true);
      sendRaidActionBar(player, "occupy-first");
      return;
    }
    BlockBreakKey key = new BlockBreakKey(player.getUniqueId(), block.getWorld().getUID(),
        block.getX(), block.getY(), block.getZ());
    double chance = breakChance(block, key);
    int percent = (int) Math.round(chance * 100);
    sendBreakChance(player, claim, percent);
    alertDefenders(claim, player, block);
    if (ThreadLocalRandom.current().nextDouble() <= chance) {
      failedBreaks.remove(key);
      event.setCancelled(false);
    } else {
      failedBreaks.merge(key, 1, Integer::sum);
      event.setCancelled(true);
      player.playSound(player.getLocation(), org.bukkit.Sound.BLOCK_NOTE_BLOCK_PLING, 0.25f, 0.65f);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onBlockPlace(BlockPlaceEvent event) {
    Player player = event.getPlayer();
    Claim claim = claims.getAt(event.getBlockPlaced().getLocation());
    if (claim == null) {
      return;
    }
    ClaimChunk chunk = claims.getChunkAt(event.getBlockPlaced().getWorld(),
        event.getBlockPlaced().getX() >> 4, event.getBlockPlaced().getZ() >> 4);
    if (isAdmin(player)) {
      event.setCancelled(false);
      return;
    }
    if (claims.hasAccess(claim, chunk, player.getUniqueId())) {
      return;
    }
    if (chunk.getWorkstationTrusted().contains(player.getUniqueId())) {
      deny(player, event);
      return;
    }
    if (raids.isRaidActive() && raids.isInRaidMode(player)
        && isRaidRestrictedMaterial(event.getBlockPlaced().getType())) {
      deny(player, event);
      return;
    }
    boolean allowed = raids.canBreakOrBuild(player, claim, chunk,
        event.getBlockPlaced().getType(), event.getBlockPlaced().getY());
    if (!allowed) {
      deny(player, event);
      if (raids.isRaidActive()) {
        sendRaidActionBar(player, raids.isInRaidMode(player)
            ? "occupy-first" : "raid-mode-required");
      }
    } else {
      event.setCancelled(false);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onPistonExtend(BlockPistonExtendEvent event) {
    if (movesBlocksAcrossClaims(event.getBlocks(), event.getDirection())) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onPistonRetract(BlockPistonRetractEvent event) {
    if (movesBlocksAcrossClaims(event.getBlocks(), event.getDirection().getOppositeFace())) {
      event.setCancelled(true);
    }
  }

  private boolean movesBlocksAcrossClaims(java.util.List<Block> movedBlocks,
      org.bukkit.block.BlockFace movement) {
    for (Block block : movedBlocks) {
      Claim source = claims.getAt(block.getLocation());
      Claim destination = claims.getAt(block.getRelative(movement).getLocation());
      if (source != destination) {
        return true;
      }
    }
    return false;
  }

  private boolean isRaidRestrictedMaterial(Material material) {
    return material == Material.OBSIDIAN || material == Material.PISTON
        || material == Material.STICKY_PISTON;
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onBucketEmpty(PlayerBucketEmptyEvent event) {
    Player player = event.getPlayer();
    Block placed = event.getBlockClicked().getRelative(event.getBlockFace());
    Claim claim = claims.getAt(placed.getLocation());
    if (claim == null) {
      return;
    }
    ClaimChunk chunk = claims.getChunkAt(placed.getWorld(), placed.getX() >> 4, placed.getZ() >> 4);
    if (isAdmin(player)) {
      event.setCancelled(false);
      return;
    }
    if (claims.hasAccess(claim, chunk, player.getUniqueId())) {
      return;
    }
    if (chunk.getWorkstationTrusted().contains(player.getUniqueId())) {
      deny(player, event);
      return;
    }
    boolean allowed = raids.canBreakOrBuild(player, claim, chunk,
        event.getBucket() == Material.WATER_BUCKET ? Material.WATER : event.getBucket(),
        placed.getY());
    if (!allowed) {
      deny(player, event);
    } else {
      event.setCancelled(false);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onInteract(PlayerInteractEvent event) {
    Block block = event.getClickedBlock();
    if (block == null) {
      return;
    }
    Player player = event.getPlayer();
    Claim claim = claims.getAt(block.getLocation());
    if (claim == null) {
      return;
    }
    if (isPressurePlate(block.getType())) {
      event.setCancelled(false);
      return;
    }
    if (isAdmin(player)) {
      event.setCancelled(false);
      return;
    }
    ClaimChunk chunk = claims.getChunkAt(block.getWorld(), block.getX() >> 4, block.getZ() >> 4);
    if (claims.hasAccess(claim, chunk, player.getUniqueId())) {
      return;
    }
    if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
      // Mining and raid block breaking are decided by BlockDamageEvent/BlockBreakEvent.
      return;
    }
    if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
      deny(player, event);
      return;
    }
    if (isPublicClaimWorkstation(block.getType())) {
      event.setCancelled(false);
      return;
    }
    boolean stationOnly = chunk != null
        && chunk.getWorkstationTrusted().contains(player.getUniqueId());
    if (stationOnly && !isAnvil(block.getType())) {
      deny(player, event);
      return;
    }
    if (stationOnly) {
      event.setCancelled(false);
      return;
    }
    if (raids.isRaidActive() && raids.isInRaidMode(player)
        && raids.requiresOccupation(claim, block.getY())
        && !raids.isOccupied(claim, chunk)) {
      deny(player, event);
      sendRaidActionBar(player, "occupy-first");
      return;
    }
    deny(player, event);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onInventoryOpen(InventoryOpenEvent event) {
    if (!(event.getPlayer() instanceof Player player)) {
      return;
    }
    if (event.getInventory().getType() == InventoryType.MERCHANT
        && event.getInventory() instanceof MerchantInventory merchantInventory
        && merchantInventory.getMerchant() instanceof AbstractVillager villager) {
      Claim merchantClaim = claims.getAt(villager.getLocation());
      if (isForeignClaim(player, merchantClaim)) {
        event.setCancelled(false);
      }
      return;
    }
    org.bukkit.Location location = event.getInventory().getLocation();
    if (location == null) {
      return;
    }
    Claim claim = claims.getAt(location);
    if (claim == null) {
      return;
    }
    if (isPublicInventory(event.getInventory().getType())) {
      event.setCancelled(false);
      return;
    }
    if (isAdmin(player)) {
      event.setCancelled(false);
      return;
    }
    ClaimChunk chunk = claims.getChunkAt(location.getWorld(), location.getBlockX() >> 4,
        location.getBlockZ() >> 4);
    if (claims.hasAccess(claim, chunk, player.getUniqueId())) {
      return;
    }
    boolean stationOnly = chunk != null
        && chunk.getWorkstationTrusted().contains(player.getUniqueId());
    if (stationOnly && event.getInventory().getType() != InventoryType.ANVIL) {
      deny(player, event);
      return;
    }
    if (stationOnly) {
      event.setCancelled(false);
      return;
    }
    if (raids.isRaidActive() && raids.isInRaidMode(player)
        && raids.requiresOccupation(claim, location.getBlockY())
        && !raids.isOccupied(claim, chunk)) {
      deny(player, event);
      sendRaidActionBar(player, "occupy-first");
      return;
    }
    deny(player, event);
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onVillagerTrade(PlayerInteractEntityEvent event) {
    if (!(event.getRightClicked() instanceof AbstractVillager villager)) {
      return;
    }
    Claim claim = claims.getAt(villager.getLocation());
    if (isForeignClaim(event.getPlayer(), claim)) {
      event.setCancelled(false);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void onForeignButtonPower(BlockRedstoneEvent event) {
    Block block = event.getBlock();
    if (event.getNewCurrent() <= event.getOldCurrent() || !isButton(block.getType())) {
      return;
    }
    Claim claim = claims.getAt(block.getLocation());
    if (claim == null) {
      return;
    }
    AbstractArrow projectile = findArrow(block);
    if (projectile == null) {
      return;
    }
    Player shooter = projectile.getShooter() instanceof Player player ? player : null;
    if (shooter != null) {
      ClaimChunk chunk = claims.getChunkAt(block.getWorld(), block.getX() >> 4,
          block.getZ() >> 4);
      if (isAdmin(shooter) || claims.hasAccess(claim, chunk, shooter.getUniqueId())) {
        return;
      }
      if (chunk != null && chunk.getWorkstationTrusted().contains(shooter.getUniqueId())) {
        event.setNewCurrent(event.getOldCurrent());
        sendDeniedMessage(shooter);
        return;
      }
    }
    if (isWoodenButton(block.getType()) && projectile instanceof Arrow) {
      return;
    }
    event.setNewCurrent(event.getOldCurrent());
    if (shooter != null) {
      sendDeniedMessage(shooter);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onBeaconEffect(EntityPotionEffectEvent event) {
    if (paperBeaconEventRegistered || event.getCause() != EntityPotionEffectEvent.Cause.BEACON
        || !(event.getEntity() instanceof Player player)) {
      return;
    }
    if (shouldCancelBeaconEffect(player.getLocation().getBlock(), player)) {
      event.setCancelled(true);
    }
  }

  /** Sets whether the platform-specific beacon event is active instead of the Bukkit fallback. */
  public void setPaperBeaconEventRegistered(boolean registered) {
    paperBeaconEventRegistered = registered;
  }

  /** Checks beacon access using the beacon block rather than the receiver's current position. */
  public boolean shouldCancelBeaconEffect(Block beacon, Player player) {
    Claim claim = claims.getAt(beacon.getLocation());
    if (claim == null || isAdmin(player)) {
      return false;
    }
    ClaimChunk chunk = claims.getChunkAt(beacon.getWorld(), beacon.getX() >> 4,
        beacon.getZ() >> 4);
    return !claims.hasAccess(claim, chunk, player.getUniqueId());
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onDefenderDamage(EntityDamageByEntityEvent event) {
    if (!(event.getEntity() instanceof Player victim)) {
      return;
    }
    Player attacker = null;
    if (event.getDamager() instanceof Player directAttacker) {
      attacker = directAttacker;
    } else if (event.getDamager() instanceof org.bukkit.entity.Projectile projectile
        && projectile.getShooter() instanceof Player shooter) {
      attacker = shooter;
    }
    if (attacker != null) {
      raids.damageAttacker(attacker, victim);
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onFinalStandDeath(PlayerDeathEvent event) {
    raids.removeFinalStandDefender(event.getEntity());
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onTntExplosion(EntityExplodeEvent event) {
    if ((event.getEntity() instanceof TNTPrimed || event.getEntity() instanceof ExplosiveMinecart)
        && !raids.isRaidActive()) {
      event.blockList().removeIf(block ->
          claims.getAt(block.getWorld(), block.getX() >> 4, block.getZ() >> 4) != null);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onBlockBurn(BlockBurnEvent event) {
    if (!plugin.getConfig().getBoolean("fire.block-damage", false)) {
      event.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
  public void onFireSpread(BlockSpreadEvent event) {
    if (event.getSource().getType() == Material.FIRE
        && !plugin.getConfig().getBoolean("fire.spread", false)) {
      event.setCancelled(true);
    }
  }

  private void updateRegionMessage(Player player, boolean force) {
    updateRegionMessage(player, player.getLocation(), force);
  }

  private void updateRegionMessage(Player player, Location location, boolean force) {
    Claim current = claims.getAt(location);
    borders.track(player, current, location.getWorld());
    ClaimChunk currentChunk = current == null ? null : claims.getChunkAt(location.getWorld(),
        location.getBlockX() >> 4, location.getBlockZ() >> 4);
    UUID playerId = player.getUniqueId();
    RegionMessageState previous = lastRegionState.put(playerId,
        current == null ? null : new RegionMessageState(current.getId(), current.getName(),
            currentChunk));
    String messageMode = plugin.getStore().getEnterLeaveMode(player.getUniqueId());
    if ("none".equals(messageMode)) {
      return;
    }
    if (current == null) {
      Claim previousClaim = previous == null ? null : claims.getById(previous.claimId());
      if (previous != null && previousClaim != null
          && showRegionMessage(player, messageMode, previousClaim, previous.chunk())) {
        showRegionActionBar(player, false, previous.regionName(), null);
      }
      return;
    }
    boolean sameRegion = previous != null && previous.claimId().equals(current.getId());
    boolean sameChunk = sameRegion && sameChunk(previous.chunk(), currentChunk);
    if (!sameRegion && previous != null) {
      Claim previousClaim = claims.getById(previous.claimId());
      if (previousClaim != null
          && showRegionMessage(player, messageMode, previousClaim, previous.chunk())) {
        showRegionActionBar(player, false, previous.regionName(), null);
      }
    }
    if ((force || !sameRegion)
        && showRegionMessage(player, messageMode, current, currentChunk)) {
      String name = current.getName();
      TextColor color = claims.hasChunkOnlyAccess(current, currentChunk, playerId)
          ? NamedTextColor.RED : claimTitleColor(player, current, currentChunk);
      showRegionActionBar(player, true, name, color);
    } else if (sameRegion && !sameChunk
        && claims.hasChunkOnlyAccess(current, currentChunk, playerId)
        && showRegionMessage(player, messageMode, current, currentChunk)) {
      showRegionActionBar(player, true, claims.displayName(player, current, currentChunk),
          NamedTextColor.YELLOW);
    }
  }

  private boolean showRegionMessage(Player player, String mode, Claim claim,
      ClaimChunk chunk) {
    if ("all".equals(mode)) {
      return true;
    }
    return claim != null && (claims.isOwner(player, claim)
        || claim.getMemberRole(player.getUniqueId()) != null
        || claims.hasChunkOnlyAccess(claim, chunk, player.getUniqueId()));
  }

  private boolean sameChunk(ClaimChunk first, ClaimChunk second) {
    return first == second || first != null && second != null
        && first.getWorldId().equals(second.getWorldId())
        && first.getX() == second.getX() && first.getZ() == second.getZ();
  }

  private void showRegionActionBar(Player player, boolean entering, String name,
      TextColor titleColor) {
    Component message = entering
        ? Component.text("Entering Region ", NamedTextColor.WHITE)
            .append(Component.text(name, titleColor))
        : Component.text("Leaving Region " + name, NamedTextColor.GRAY);
    de.semiclaim.PlatformText.actionBar(player, message);
  }

  private TextColor claimTitleColor(Player player, Claim claim, ClaimChunk chunk) {
    String configured = plugin.getConfig().getString("claim.region-title-color", "GREEN");
    UUID playerId = player.getUniqueId();
    String role = null;
    if (claims.isOwner(player, claim)) {
      role = "owner";
    } else if (claim.getMemberRole(playerId)
        == de.semiclaim.model.MemberRole.CO_OWNER) {
      role = "co-owner";
    } else if (claim.getMemberRole(playerId)
        == de.semiclaim.model.MemberRole.MANAGER) {
      role = "manager";
    } else if (claim.getTrusted().contains(playerId)
        || chunk != null && (chunk.getWorkstationTrusted().contains(playerId)
            || areaTrustedBy(claim, chunk, playerId))) {
      role = "trusted";
    }
    if (role == null) {
      return NamedTextColor.RED;
    }
    configured = plugin.getConfig().getString("claim.region-title-colors." + role,
        defaultRoleColor(role, configured));
    return parseTitleColor(configured);
  }

  private boolean areaTrustedBy(Claim claim, ClaimChunk chunk, UUID playerId) {
    ClaimArea area = claim.getAreaForChunk(chunk.getKey());
    return area != null && area.getTrusted().contains(playerId);
  }

  private String defaultRoleColor(String role, String fallback) {
    return switch (role) {
      case "owner" -> "GREEN";
      case "co-owner" -> "LIGHT_PURPLE";
      case "manager" -> "AQUA";
      case "trusted" -> "BLUE";
      default -> fallback;
    };
  }

  private TextColor parseTitleColor(String configured) {
    if (configured == null || configured.isBlank()) {
      return NamedTextColor.GREEN;
    }
    NamedTextColor named = NamedTextColor.NAMES.value(configured.toLowerCase(Locale.ROOT));
    if (named != null) {
      return named;
    }
    TextColor hex = TextColor.fromHexString(configured);
    return hex == null ? NamedTextColor.GREEN : hex;
  }

  private void processPendingLogout(Player player) {
    UUID playerId = player.getUniqueId();
    PendingLogout pending = plugin.getStore().getPendingLogout(playerId);
    if (pending == null) {
      return;
    }
    long graceMillis = Duration.ofMinutes(Math.max(0,
        plugin.getConfig().getLong("claim.logout-resurface-minutes", 120))).toMillis();
    if (System.currentTimeMillis() - pending.loggedOutAtMillis() < graceMillis) {
      plugin.getStore().clearPendingLogout(playerId);
      claims.save();
      return;
    }
    ServerTasks.runForEntityLater(plugin, player, () -> {
      if (!player.isOnline() || !pending.equals(plugin.getStore().getPendingLogout(playerId))) {
        return;
      }
      World world = plugin.getServer().getWorld(pending.worldId());
      Claim claim = world == null ? null : claims.getAt(world,
          pending.blockX() >> 4, pending.blockZ() >> 4);
      ClaimChunk chunk = world == null ? null : claims.getChunkAt(world,
          pending.blockX() >> 4, pending.blockZ() >> 4);
      plugin.getStore().clearPendingLogout(playerId);
      if (claim != null && claim.getId().equals(pending.claimId())
          && !isTrustedAt(playerId, claim, chunk)) {
        Location target = highestSafeLocation(world, pending.blockX(), pending.blockZ(),
            player.getLocation().getYaw(), player.getLocation().getPitch());
        if (player.teleport(target, PlayerTeleportEvent.TeleportCause.PLUGIN)) {
          messages.send(player, "logout-resurface");
          messages.success(player);
        }
      }
      claims.save();
    }, null, 1L);
  }

  private Location highestSafeLocation(World world, int x, int z, float yaw, float pitch) {
    int highestY = world.getHighestBlockYAt(x, z);
    int firstFeetY = Math.min(highestY + 1, world.getMaxHeight() - 2);
    for (int feetY = firstFeetY; feetY >= world.getMinHeight() + 1; feetY--) {
      Block floor = world.getBlockAt(x, feetY - 1, z);
      Block feet = world.getBlockAt(x, feetY, z);
      Block head = world.getBlockAt(x, feetY + 1, z);
      Material floorType = floor.getType();
      boolean safeFloor = floorType.isSolid() && !floor.isLiquid()
          && floorType != Material.MAGMA_BLOCK && floorType != Material.CACTUS
          && floorType != Material.CAMPFIRE && floorType != Material.SOUL_CAMPFIRE;
      if (safeFloor && feet.isPassable() && head.isPassable()
          && !feet.isLiquid() && !head.isLiquid()) {
        return new Location(world, x + 0.5, feetY, z + 0.5, yaw, pitch);
      }
    }
    int fallbackY = Math.max(world.getMinHeight() + 1, firstFeetY);
    return new Location(world, x + 0.5, fallbackY, z + 0.5, yaw, pitch);
  }

  private boolean isTrustedAt(UUID playerId, Claim claim, ClaimChunk chunk) {
    return claims.hasAccess(claim, chunk, playerId)
        || chunk != null && chunk.getWorkstationTrusted().contains(playerId);
  }

  private double breakChance(Block block, BlockBreakKey key) {
    int failed = failedBreaks.getOrDefault(key, 0);
    double base = plugin.getConfig().getDouble("raid.break.base-chance", 0.40);
    if (block.getType() == Material.OBSIDIAN || block.getType() == Material.CRYING_OBSIDIAN
        || block.getType() == Material.ANCIENT_DEBRIS
        || block.getType() == Material.REINFORCED_DEEPSLATE) {
      base = plugin.getConfig().getDouble("raid.break.hard-block-chance", 0.32);
    } else if (block.getType().name().contains("PLANKS") || block.getType().name().contains("LOG")
        || block.getType().name().contains("DOOR")) {
      base = plugin.getConfig().getDouble("raid.break.wood-chance", 0.55);
    }
    double altitudeMultiplier = 1.0;
    if (block.getWorld().getEnvironment() == World.Environment.NORMAL
        && block.getY() >= block.getWorld().getSeaLevel()) {
      altitudeMultiplier = plugin.getConfig().getDouble(
          "raid.break.above-sea-level-multiplier", 0.65);
    }
    double chance = base * altitudeMultiplier
        + failed * plugin.getConfig().getDouble("raid.break.increase-per-failure", 0.20);
    double max = plugin.getConfig().getDouble("raid.break.maximum-chance", 1.0);
    return Math.min(1.0, Math.max(0.01, Math.min(max, chance)));
  }

  private void sendBreakChance(Player player, Claim claim, int percent) {
    String key = discord.hasAlertedClaim(claim.getId())
        ? "break-chance-after-alert" : "break-chance";
    sendRaidActionBar(player, key, percent);
  }

  private void sendRaidActionBar(Player player, String key, Object... values) {
    String rendered = messages.render(player, key, values);
    raids.showRaidActionBar(player,
        net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().deserialize(rendered));
  }

  /** Retains active alert cooldowns across disconnects. */
  public void purgeExpiredAlerts() {
    long now = System.currentTimeMillis();
    long cooldown = plugin.getConfig().getLong("raid.alert-cooldown-seconds", 30) * 1000;
    alertCooldowns.values().removeIf(start -> now - start >= cooldown);
  }

  private void alertDefenders(Claim claim, Player attacker, Block block) {
    AlertCooldownKey alertKey = new AlertCooldownKey(claim.getId(), attacker.getUniqueId());
    long now = System.currentTimeMillis();
    long cooldown = plugin.getConfig().getLong("raid.alert-cooldown-seconds", 30) * 1000;
    if (now - alertCooldowns.getOrDefault(alertKey, 0L) < cooldown) {
      return;
    }
    double alertChance = plugin.getConfig().getDouble("raid.alert-chance", 0.25);
    if (ThreadLocalRandom.current().nextDouble() > alertChance) {
      return;
    }
    alertCooldowns.put(alertKey, now);
    for (Player defender : plugin.getServer().getOnlinePlayers()) {
      if (plugin.getStore().areClaimWarningsEnabled(defender.getUniqueId())
          && (defender.getUniqueId().equals(claim.getOwnerId())
          || claim.getTrusted().contains(defender.getUniqueId()))) {
        messages.send(defender, "noise-alert", claim.getName(), block.getX(), block.getY(),
            block.getZ());
        messages.alert(defender);
      }
    }
  }

  private boolean isAnvil(Material material) {
    return material == Material.ANVIL || material == Material.CHIPPED_ANVIL
        || material == Material.DAMAGED_ANVIL;
  }

  private boolean isPressurePlate(Material material) {
    return material.name().endsWith("_PRESSURE_PLATE");
  }

  private boolean isButton(Material material) {
    return material.name().endsWith("_BUTTON");
  }

  private boolean isWoodenButton(Material material) {
    return Tag.WOODEN_BUTTONS.isTagged(material);
  }

  private boolean isPublicClaimWorkstation(Material material) {
    return material == Material.ENDER_CHEST || material == Material.CRAFTING_TABLE;
  }

  private boolean isPublicInventory(InventoryType type) {
    return type == InventoryType.ENDER_CHEST || type == InventoryType.WORKBENCH;
  }

  private AbstractArrow findArrow(Block block) {
    return block.getWorld().getNearbyEntities(block.getLocation().add(0.5, 0.5, 0.5),
        1.0, 1.0, 1.0).stream()
        .filter(AbstractArrow.class::isInstance)
        .map(AbstractArrow.class::cast)
        .findFirst().orElse(null);
  }

  private void deny(Player player, Cancellable event) {
    event.setCancelled(true);
    sendDeniedMessage(player);
  }

  private void sendDeniedMessage(Player player) {
    // Keep protection checks active, but raid mode uses its own action-bar feedback.
    if (raids.isInRaidMode(player)) {
      return;
    }
    long now = System.currentTimeMillis();
    long previous = denialMessageCooldowns.getOrDefault(player.getUniqueId(), 0L);
    if (now - previous < 1000L) {
      return;
    }
    denialMessageCooldowns.put(player.getUniqueId(), now);
    de.semiclaim.PlatformText.send(player,
        Component.text("This is not allowed.", NamedTextColor.RED));
  }

  private boolean isAdmin(Player player) {
    return player.hasPermission("semiclaim.admin");
  }

  private boolean isForeignClaim(Player player, Claim claim) {
    return claim != null && !isAdmin(player)
        && !claims.isOwnerOrTrusted(claim, player.getUniqueId());
  }

  private record BlockBreakKey(UUID playerId, UUID worldId, int x, int y, int z) {}

  private record AlertCooldownKey(UUID claimId, UUID playerId) {}

  private record RegionMessageState(UUID claimId, String regionName, ClaimChunk chunk) {}
}
