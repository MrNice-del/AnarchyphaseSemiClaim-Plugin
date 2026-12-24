package de.semiclaim.service;

import de.semiclaim.ClaimMessages;
import de.semiclaim.RaidSchedule;
import de.semiclaim.SemiClaim;
import de.semiclaim.ServerTasks;
import de.semiclaim.model.Claim;
import de.semiclaim.model.ClaimChunk;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Rotatable;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Tracks raid windows, advance warnings, attacker occupation, and raid-mode players. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin and service references are shared only inside SemiClaim.")
public final class RaidService {

  private final SemiClaim plugin;
  private final ClaimService claims;
  private final ClaimMessages messages;
  private final RaidSchedule schedule;
  private final Set<UUID> raidMode = new HashSet<>();
  private final Set<UUID> usedRaidCommand = new HashSet<>();
  private final Set<OccupationProgressKey> occupiedChunks = new HashSet<>();
  private final Map<OccupationProgressKey, Double> occupationSeconds = new HashMap<>();
  private final Map<UUID, FinalStand> finalStands = new HashMap<>();
  private final Set<UUID> pluginGlow = new HashSet<>();
  private final Set<UUID> glowThisTick = new HashSet<>();
  private final Set<OccupationProgressKey> raidProgressKeys = new HashSet<>();
  private final Set<RaidMarkerKey> wantedRaidMarkers = new HashSet<>();
  private final Map<UUID, Map<UUID, Long>> raidContributions = new HashMap<>();
  private final Set<String> warningsSent = new HashSet<>();
  private final Set<UUID> trackedRaidClaims = new HashSet<>();
  private final Set<RaidAlertKey> alertedClaims = new HashSet<>();
  private final Map<UUID, Map<UUID, RaidBar>> raidBars = new HashMap<>();
  private final Map<UUID, Component> raidActionBars = new ConcurrentHashMap<>();
  private final Map<RaidMarkerKey, RaidMarker> raidMarkers = new ConcurrentHashMap<>();
  private final Set<RaidMarkerKey> raidMarkersPending = ConcurrentHashMap.newKeySet();
  private final Map<UUID, BypassPermissionOverride> worldGuardBypassOverrides = new HashMap<>();
  private volatile Boolean manualRaidOverride;
  private boolean previousActive;
  private long nextTickSecond;
  private long nextFatigueRefresh;

  /** Creates the scheduled raid service. */
  public RaidService(SemiClaim plugin, ClaimService claims, ClaimMessages messages,
      RaidSchedule schedule) {
    this.plugin = plugin;
    this.claims = claims;
    this.messages = messages;
    this.schedule = schedule;
    previousActive = isRaidActive();
    if (!previousActive) {
      restoreCapturedProtection();
    }
  }

  public boolean isRaidActive() {
    return isRaidActiveAt(Instant.now());
  }

  /** Returns whether an active raider or remaining occupation progress is tracking this claim. */
  public boolean isClaimBeingRaided(Claim claim) {
    return claim != null && isRaidActive() && trackedRaidClaims.contains(claim.getId());
  }

  private boolean isRaidActiveAt(Instant instant) {
    if (manualRaidOverride != null) {
      return manualRaidOverride;
    }
    return plugin.getConfig().getBoolean("raid.enabled", true)
        && schedule.isRaidActive(instant);
  }

  /** Applies a temporary test override, or clears it when {@code active} is null. */
  public void setManualRaidOverride(Boolean active) {
    manualRaidOverride = active;
    synchronizeRaidState(Instant.now());
  }

  /** Removes temporary raid marker entities when the plugin is disabled. */
  public void shutdown() {
    clearRaidMarkers();
    clearRaidActionBars();
  }

  /** Returns whether the schedule is currently overridden by the test command. */
  public boolean hasManualRaidOverride() {
    return manualRaidOverride != null;
  }

  /** Returns the countdown until the next raid start. */
  public long secondsUntilNextRaid() {
    if (manualRaidOverride != null) {
      return 0;
    }
    return schedule.secondsUntilRaid(Instant.now());
  }

  /** Returns the next scheduled raid or truce transition in the configured server time zone. */
  public ZonedDateTime nextScheduledTransition() {
    Instant now = Instant.now();
    boolean scheduledRaid = plugin.getConfig().getBoolean("raid.enabled", true)
        && schedule.isRaidActive(now);
    Instant transition = scheduledRaid
        ? schedule.currentRaidEnd(now) : schedule.nextRaidStart(now);
    return transition.atZone(schedule.getZone());
  }

  /** Returns the remaining time in the active raid, or zero during truce. */
  public long secondsUntilRaidEnd() {
    if (!isRaidActive() || manualRaidOverride != null) {
      return 0;
    }
    Instant now = Instant.now();
    return Math.max(0, schedule.currentRaidEnd(now).getEpochSecond() - now.getEpochSecond());
  }

  public String getStatus() {
    return isRaidActive() ? "ACTIVE" : "TRUCE";
  }

  /** Toggles this player's raid mode once per active raid phase. */
  public void toggleRaidMode(Player player) {
    UUID playerId = player.getUniqueId();
    if (raidMode.remove(playerId)) {
      clearRaidActionBarState(player, true);
      claims.clearRaidModeAccess(playerId);
      player.removePotionEffect(PotionEffectType.MINING_FATIGUE);
      updateMiningFatigue(player, player.getLocation());
      messages.send(player, "raid-off");
      messages.success(player);
      updateRaidBars();
      return;
    }
    if (!isRaidActive()) {
      messages.send(player, "raid-closed");
      messages.failure(player);
      return;
    }
    if (usedRaidCommand.contains(playerId)) {
      messages.send(player, "raid-used");
      messages.failure(player);
      return;
    }
    usedRaidCommand.add(playerId);
    raidMode.add(playerId);
    showRaidActionBar(player, MiniMessage.miniMessage().deserialize(
        messages.render(player, "raid-mode-actionbar")));
    removeRaidInvisibility(player);
    updateMiningFatigue(player, player.getLocation());
    messages.send(player, "raid-on");
    messages.alert(player);
  }

  /** Returns whether a player has activated raid mode for this phase. */
  public boolean isInRaidMode(Player player) {
    return raidMode.contains(player.getUniqueId());
  }

  /** Shows raid feedback persistently for raiders and normally for everyone else. */
  public void showRaidActionBar(Player player, Component message) {
    if (!isInRaidMode(player)) {
      de.semiclaim.PlatformText.actionBar(player, message);
      return;
    }
    raidActionBars.put(player.getUniqueId(), message);
    de.semiclaim.PlatformText.actionBar(player, message);
  }

  /** Replaces raid alert actionbars for raiders currently inside this claim. */
  public void clearRaidAlertActionBars(Claim alertedClaim) {
    for (Player player : Bukkit.getOnlinePlayers()) {
      if (!isInRaidMode(player)) {
        continue;
      }
      Claim currentClaim = claims.getAt(player.getLocation());
      if (currentClaim != null && currentClaim.getId().equals(alertedClaim.getId())) {
        showRaidActionBar(player, MiniMessage.miniMessage().deserialize(
            messages.render(player, "raid-mode-actionbar")));
      }
    }
  }

  /** Drops action-bar state when a raider disconnects. */
  public void clearRaidActionBar(Player player) {
    raidActionBars.remove(player.getUniqueId());
  }

  /** Restarts the persistent raid label after a raider rejoins. */
  public void resumeRaidActionBar(Player player) {
    if (isRaidActive() && isInRaidMode(player)) {
      showRaidActionBar(player, MiniMessage.miniMessage().deserialize(
          messages.render(player, "raid-mode-actionbar")));
    }
  }

  private void clearRaidActionBarState(Player player, boolean clearClient) {
    raidActionBars.remove(player.getUniqueId());
    if (clearClient) {
      de.semiclaim.PlatformText.actionBar(player, Component.empty());
    }
  }

  private void clearRaidActionBars() {
    for (UUID playerId : Set.copyOf(raidActionBars.keySet())) {
      Player player = Bukkit.getPlayer(playerId);
      if (player != null) {
        de.semiclaim.PlatformText.actionBar(player, Component.empty());
      }
    }
    raidActionBars.clear();
  }

  /** Applies Mining Fatigue only while a raider is inside an untrusted player's claim. */
  public void updateMiningFatigue(Player player, Location location) {
    Claim claim = claims.getAt(location);
    boolean enforceWorldGuard = shouldEnforceWorldGuardProtection(player, claim);
    if (!raidMode.contains(player.getUniqueId())) {
      claims.clearRaidModeAccess(player.getUniqueId());
      if (enforceWorldGuard) {
        denyWorldGuardBypass(player, location.getWorld());
      } else {
        clearWorldGuardBypassOverride(player.getUniqueId());
      }
      return;
    }
    clearWorldGuardBypassOverride(player.getUniqueId());
    updateRaidModeAccess(player, claim, location);
    applyMiningFatigue(player, claim);
  }

  /** Returns whether WorldGuard protection must take precedence over admin bypasses. */
  public boolean shouldEnforceWorldGuardProtection(Player player, Claim claim) {
    ClaimChunk chunk = claim == null ? null : claims.getChunkAt(player.getWorld(),
        player.getLocation().getBlockX() >> 4, player.getLocation().getBlockZ() >> 4);
    return !raidMode.contains(player.getUniqueId()) && claim != null
        && !claims.hasAccess(claim, chunk, player.getUniqueId());
  }

  /** Removes a disconnected player's temporary WorldGuard access and bypass override. */
  public void clearRaidModeAccess(Player player) {
    claims.clearRaidModeAccess(player.getUniqueId());
    clearWorldGuardBypassOverride(player.getUniqueId());
    removeFinalStandDefender(player);
  }

  /** Removes a defender from any active final stand when they die or disconnect. */
  public void removeFinalStandDefender(Player player) {
    UUID playerId = player.getUniqueId();
    for (FinalStand stand : finalStands.values()) {
      stand.participants.remove(playerId);
      stand.leftAt.remove(playerId);
    }
  }

  /** Clears all transient WorldGuard access before the plugin disables. */
  public void clearTemporaryWorldGuardAccess() {
    claims.clearRaidModeAccess();
    for (UUID playerId : Set.copyOf(worldGuardBypassOverrides.keySet())) {
      clearWorldGuardBypassOverride(playerId);
    }
  }

  private void denyWorldGuardBypass(Player player, World world) {
    String permission = "worldguard.region.bypass." + world.getName();
    BypassPermissionOverride current = worldGuardBypassOverrides.get(player.getUniqueId());
    if (current != null && current.permission().equalsIgnoreCase(permission)) {
      return;
    }
    clearWorldGuardBypassOverride(player.getUniqueId());
    PermissionAttachment attachment = player.addAttachment(plugin);
    attachment.setPermission(permission, false);
    worldGuardBypassOverrides.put(player.getUniqueId(),
        new BypassPermissionOverride(permission, attachment));
  }

  private void clearWorldGuardBypassOverride(UUID playerId) {
    BypassPermissionOverride override = worldGuardBypassOverrides.remove(playerId);
    if (override != null) {
      override.attachment().remove();
    }
  }

  private void updateRaidModeAccess(Player player, Claim claim, Location location) {
    UUID playerId = player.getUniqueId();
    ClaimChunk chunk = claim == null ? null : claims.getChunkAt(location.getWorld(),
        location.getBlockX() >> 4, location.getBlockZ() >> 4);
    if (!isRaidActive() || !raidMode.contains(playerId)
        || claim == null || claims.hasAccess(claim, chunk, playerId)) {
      claims.clearRaidModeAccess(playerId);
      return;
    }
    if (chunk == null) {
      claims.clearRaidModeAccess(playerId);
      return;
    }
    claims.setRaidModeAccess(playerId, claim, chunk);
  }

  private void applyMiningFatigue(Player player, Claim claim) {
    if (!isRaidActive()) {
      player.removePotionEffect(PotionEffectType.MINING_FATIGUE);
      return;
    }
    ClaimChunk chunk = claim == null ? null : claims.getChunkAt(player.getWorld(),
        player.getLocation().getBlockX() >> 4, player.getLocation().getBlockZ() >> 4);
    if (claim == null || chunk == null
        || claims.hasAccess(claim, chunk, player.getUniqueId()) || isOccupied(claim, chunk)) {
      player.removePotionEffect(PotionEffectType.MINING_FATIGUE);
      return;
    }
    int amplifier = Math.max(0,
        plugin.getConfig().getInt("raid.break.claim-fatigue-amplifier", 0));
    player.addPotionEffect(
        new PotionEffect(PotionEffectType.MINING_FATIGUE, 60, amplifier, true, false));
  }

  /** Checks whether the raider may build or pour a bucket in this claim. */
  public boolean canBreakOrBuild(Player player, Claim claim, ClaimChunk chunk,
      Material placedType, int y) {
    if (!isRaidActive() || !raidMode.contains(player.getUniqueId())
        || claims.hasAccess(claim, chunk, player.getUniqueId())) {
      return false;
    }
    if (!requiresOccupation(claim, y)) {
      return true;
    }
    if (placedType != null && isAllowedUnoccupiedPlacement(placedType)) {
      return true;
    }
    return isOccupied(claim, chunk);
  }

  /** Returns whether the player may start breaking blocks in this claim during the raid. */
  public boolean canBreakBlocks(Player player, Claim claim, ClaimChunk chunk, int y) {
    if (!isRaidActive() || !raidMode.contains(player.getUniqueId())
        || claims.hasAccess(claim, chunk, player.getUniqueId())) {
      return false;
    }
    return !requiresOccupation(claim, y) || isOccupied(claim, chunk);
  }

  /** Returns whether extra-protected claim controls still require occupation to use. */
  public boolean requiresOccupation(Claim claim) {
    return claim != null && claim.hasRaidProtection() && !claim.isMainCaptured();
  }

  /** Returns whether the occupied-chunk restriction applies at a target block height. */
  public boolean requiresOccupation(Claim claim, int y) {
    return requiresOccupation(claim)
        && y >= plugin.getConfig().getInt("raid.protection.minimum-y", 50);
  }

  /** Returns whether this chunk was fully occupied and has not stabilized back to zero. */
  public boolean isOccupied(Claim claim, ClaimChunk chunk) {
    return occupiedChunks.contains(progressKey(claim, chunk));
  }

  /** Identifies controls that remain locked to attackers during a raid. */
  public boolean isDoorLike(Material material) {
    String name = material.name();
    return name.endsWith("_DOOR") || name.endsWith("_TRAPDOOR") || name.endsWith("_GATE")
        || name.endsWith("_BUTTON") || name.equals("LEVER");
  }

  /** Reduces occupation progress when a claim defender damages an attacker. */
  public void damageAttacker(Player attacker, Player defender) {
    if (!isRaidActive() || !raidMode.contains(attacker.getUniqueId())) {
      return;
    }
    Claim claim = claims.getAt(attacker.getLocation());
    ClaimChunk chunk = claim == null ? null : claims.getChunkAt(attacker.getWorld(),
        attacker.getLocation().getBlockX() >> 4, attacker.getLocation().getBlockZ() >> 4);
    if (claim == null || chunk == null
        || !(claim.getOwnerId().equals(defender.getUniqueId())
        || claim.getTrusted().contains(defender.getUniqueId()))) {
      return;
    }
    OccupationProgressKey key = progressKey(claim, chunk);
    int reduction = Math.max(1, plugin.getConfig().getInt("raid.damage-reduction-seconds", 10));
    double progress = Math.max(0.0, occupationSeconds.getOrDefault(key, 0.0) - reduction);
    setOccupationProgress(key, progress, occupationTimes().duration(claim, chunk));
  }

  /** Advances phase announcements and occupation progress once per second. */
  public void tick() {
    long nowSecond = Instant.now().getEpochSecond();
    if (nowSecond == nextTickSecond) {
      return;
    }
    nextTickSecond = nowSecond;
    Instant now = Instant.ofEpochSecond(nowSecond);
    synchronizeRaidState(now);
    boolean active = isRaidActiveAt(now);
    if (manualRaidOverride == null && plugin.getConfig().getBoolean("raid.enabled", true)) {
      sendWarnings(now, active);
    }
    tickRaiders(nowSecond, active);
  }

  private void synchronizeRaidState(Instant now) {
    boolean active = isRaidActiveAt(now);
    if (active != previousActive) {
      if (active) {
        beginRaid();
      } else {
        endRaid();
      }
      previousActive = active;
      plugin.refreshMinecartSpeeds();
    }
  }

  private void beginRaid() {
    occupiedChunks.clear();
    occupationSeconds.clear();
    raidContributions.clear();
    trackedRaidClaims.clear();
    alertedClaims.clear();
    finalStands.clear();
    warningsSent.clear();
    for (Player player : Bukkit.getOnlinePlayers()) {
      de.semiclaim.PlatformText.title(player,
          MiniMessage.miniMessage().deserialize(messages.render(player, "raid-start-title")),
          MiniMessage.miniMessage().deserialize(messages.render(player, "raid-start-subtitle")),
          6, 100, 16);
      player.playSound(player.getLocation(), Sound.BLOCK_BELL_USE,
          SoundCategory.MASTER, 1.0f, 0.89f);
      updateMiningFatigue(player, player.getLocation());
    }
  }

  private void endRaid() {
    clearRaidMarkers();
    clearTemporaryWorldGuardAccess();
    for (UUID playerId : raidMode) {
      Player player = Bukkit.getPlayer(playerId);
      if (player != null) {
        removeRaidInvisibility(player);
        de.semiclaim.PlatformText.actionBar(player, Component.empty());
      }
    }
    raidMode.clear();
    raidActionBars.clear();
    usedRaidCommand.clear();
    occupiedChunks.clear();
    occupationSeconds.clear();
    raidContributions.clear();
    trackedRaidClaims.clear();
    alertedClaims.clear();
    finalStands.clear();
    warningsSent.clear();
    clearRaidBars();
    clearRaidGlow();
    restoreCapturedProtection();
    for (Player player : Bukkit.getOnlinePlayers()) {
      player.removePotionEffect(PotionEffectType.MINING_FATIGUE);
      de.semiclaim.PlatformText.title(player,
          MiniMessage.miniMessage().deserialize(messages.render(player, "raid-end-title")),
          MiniMessage.miniMessage().deserialize(messages.render(player, "raid-end-subtitle")),
          6, 100, 16);
      player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.75f, 1.2f);
      updateMiningFatigue(player, player.getLocation());
    }
  }

  private void restoreCapturedProtection() {
    boolean protectionRestored = false;
    for (Claim claim : claims.getClaims()) {
      if (claim.isMainCaptured()) {
        claim.setMainCaptured(false);
        claim.setRaidProtection(true);
        protectionRestored = true;
      }
    }
    if (protectionRestored) {
      claims.save();
    }
  }

  private void sendWarnings(Instant now, boolean active) {
    Instant transition = active ? schedule.currentRaidEnd(now) : schedule.nextRaidStart(now);
    long seconds = Math.max(0, transition.getEpochSecond() - now.getEpochSecond());
    String kind = active ? "end" : "start";
    for (int minutes : plugin.getConfig().getIntegerList("raid.warning-minutes")) {
      if (seconds <= minutes * 60L && seconds >= minutes * 60L - 2) {
        String warningKey = transition + ":" + kind + ":" + minutes;
        if (warningsSent.add(warningKey)) {
          String text = formatDuration(seconds);
          for (Player player : Bukkit.getOnlinePlayers()) {
            messages.send(player, active ? "raid-ending" : "raid-warning", text);
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.5f, 1.2f);
          }
        }
      }
    }
    if (seconds > 0 && seconds <= 10) {
      String warningKey = transition + ":" + kind + ":second:" + seconds;
      if (warningsSent.add(warningKey)) {
        for (Player player : Bukkit.getOnlinePlayers()) {
          messages.send(player, active ? "raid-ending" : "raid-warning", formatDuration(seconds));
          player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f,
              (float) (0.8 + (10 - seconds) * 0.08));
        }
      }
    }
  }

  private void tickRaiders(long nowSecond, boolean active) {
    raidProgressKeys.clear();
    wantedRaidMarkers.clear();
    if (raidMode.isEmpty() && occupationSeconds.isEmpty() && trackedRaidClaims.isEmpty()
        && raidBars.isEmpty() && raidMarkers.isEmpty()) {
      return;
    }
    if (!active) {
      clearRaidMarkers();
      updateRaidBars();
      finalStands.clear();
      clearRaidGlow();
      return;
    }
    glowThisTick.clear();
    final OccupationTimes times = occupationTimes();
    Map<OccupationProgressKey, Set<Player>> activeRaiders = new HashMap<>();
    Map<UUID, Boolean> otherChunksOccupiedByClaim = new HashMap<>();
    for (UUID playerId : raidMode) {
      Player player = Bukkit.getPlayer(playerId);
      if (player == null) {
        continue;
      }
      Component actionBar = raidActionBars.get(playerId);
      if (actionBar != null) {
        de.semiclaim.PlatformText.actionBar(player, actionBar);
      }
      removeRaidInvisibility(player);
      Location location = player.getLocation();
      Claim claim = claims.getAt(location);
      ClaimChunk chunk = claim == null ? null : claims.getChunkAt(player.getWorld(),
          location.getBlockX() >> 4, location.getBlockZ() >> 4);
      updateRaidModeAccess(player, claim, location);
      boolean enemyClaim = claim != null && !claims.hasAccess(claim, chunk, playerId);
      if (nowSecond >= nextFatigueRefresh) {
        applyMiningFatigue(player, claim);
      } else if (!enemyClaim) {
        player.removePotionEffect(PotionEffectType.MINING_FATIGUE);
      }
      if (!enemyClaim) {
        continue;
      }
      if (chunk == null) {
        continue;
      }
      trackedRaidClaims.add(claim.getId());
      alertRaidStarted(claim, player);
      boolean mainClaimReady = !claim.hasRaidProtection() || claim.isMainCaptured()
          || !isMainChunk(claim, chunk)
          || otherChunksOccupiedByClaim.computeIfAbsent(claim.getId(),
              ignored -> allOtherChunksOccupied(claim));
      if (!mainClaimReady) {
        if (nowSecond % 5 == 0) {
          messages.send(player, "main-last");
        }
        continue;
      }
      if (requiresOccupation(claim) && !isMainChunk(claim, chunk)
          && !canOccupyFromBorder(claim, chunk)) {
        if (nowSecond % 5 == 0) {
          messages.send(player, "raid-border-first");
        }
        continue;
      }
      OccupationProgressKey progressKey = progressKey(claim, chunk);
      activeRaiders.computeIfAbsent(progressKey, ignored -> new HashSet<>()).add(player);
      if (requiresOccupation(claim) && !isMainChunk(claim, chunk)) {
        RaidMarkerKey markerKey = new RaidMarkerKey(claim.getId(), chunk.getKey());
        wantedRaidMarkers.add(markerKey);
        if (nowSecond % 2 == 0) {
          renderDirectionBanner(claim, chunk, markerKey);
        }
      }
    }
    removeUnwantedRaidMarkers(wantedRaidMarkers);
    wantedRaidMarkers.clear();

    for (Map.Entry<OccupationProgressKey, Set<Player>> entry : activeRaiders.entrySet()) {
      Claim claim = claims.getById(entry.getKey().claimId());
      if (claim == null || !claim.hasRaidProtection() || claim.isMainCaptured()) {
        continue;
      }
      Map<UUID, Long> contributions = raidContributions.computeIfAbsent(
          entry.getKey().claimId(), ignored -> new HashMap<>());
      for (Player raider : entry.getValue()) {
        contributions.merge(raider.getUniqueId(), 1L, Long::sum);
      }
    }

    raidProgressKeys.addAll(occupationSeconds.keySet());
    raidProgressKeys.addAll(activeRaiders.keySet());
    for (OccupationProgressKey key : raidProgressKeys) {
      Claim claim = claims.getById(key.claimId());
      ClaimChunk chunk = claim == null ? null
          : claims.getChunkInClaim(claim, key.worldId(), key.x(), key.z());
      if (claim == null || chunk == null) {
        occupationSeconds.remove(key);
        occupiedChunks.remove(key);
        continue;
      }
      double oldProgress = occupationSeconds.getOrDefault(key, 0.0);
      double needed = times.duration(claim, chunk);
      double nextProgress;
      Set<Player> raiders = activeRaiders.get(key);
      if (raiders != null && !raiders.isEmpty()) {
        nextProgress = Math.min(needed, oldProgress + 1.0);
      } else if (oldProgress >= needed) {
        nextProgress = needed;
      } else {
        nextProgress = Math.max(0.0, oldProgress - times.decay());
      }
      setOccupationProgress(key, nextProgress, needed);
      int progress = (int) Math.floor(nextProgress);
      int neededSeconds = (int) needed;
      if (raiders != null && !raiders.isEmpty()
          && (nowSecond % 5 == 0 || nextProgress >= needed)) {
        for (Player player : raiders) {
          String actionBar = messages.render(player, "occupation",
              Math.min(100, progress * 100 / neededSeconds),
              formatDuration((long) Math.ceil(Math.max(0.0, needed - nextProgress))),
              directionToMain(player, claim));
          showRaidActionBar(player, MiniMessage.miniMessage().deserialize(actionBar));
        }
      }
      if (raiders != null && !raiders.isEmpty()
          && oldProgress < needed && nextProgress >= needed) {
        for (Player raider : raiders) {
          raider.removePotionEffect(PotionEffectType.MINING_FATIGUE);
        }
        Player attacker = raiders.iterator().next();
        alertDefenders(claim, chunk);
        if (claim.hasRaidProtection() && isMainChunk(claim, chunk)) {
          java.util.List<Player> defenders = defendersOnMain(claim, chunk);
          if (defenders.isEmpty()) {
            captureMain(claim, attacker);
          } else {
            FinalStand stand = finalStands.computeIfAbsent(
                claim.getId(), ignored -> new FinalStand());
            for (Player defender : defenders) {
              stand.participants.add(defender.getUniqueId());
              glowThisTick.add(defender.getUniqueId());
              de.semiclaim.PlatformText.sendRich(defender, messages.isEnglish(defender)
                  ? "<red>The attackers reached your main chunk. "
                      + "Stay here to defend the final stand!"
                  : "<red>Die Angreifer haben den Hauptchunk erreicht. "
                      + "Bleib hier, um ihn zu verteidigen!");
            }
          }
        }
      }
    }
    raidProgressKeys.clear();
    tickFinalStands(activeRaiders, nowSecond, times);
    if (nowSecond >= nextFatigueRefresh) {
      nextFatigueRefresh = nowSecond + 2;
    }
    updateRaidBars(times);
    refreshRaidGlow();
  }

  private void tickFinalStands(Map<OccupationProgressKey, Set<Player>> activeRaiders,
      long nowSecond, OccupationTimes times) {
    Iterator<Map.Entry<UUID, FinalStand>> iterator = finalStands.entrySet().iterator();
    while (iterator.hasNext()) {
      Map.Entry<UUID, FinalStand> entry = iterator.next();
      Claim claim = claims.getById(entry.getKey());
      ClaimChunk main = claim == null ? null : claim.getChunk(claim.getMainChunkKey());
      if (claim == null || main == null || !claim.hasRaidProtection()) {
        iterator.remove();
        continue;
      }
      FinalStand stand = entry.getValue();
      Set<Player> attackers = activeRaiders.getOrDefault(progressKey(claim, main), Set.of());
      if (attackers.isEmpty()) {
        if (stand.attackersLeftAt < 0) {
          stand.attackersLeftAt = nowSecond;
        } else if (nowSecond - stand.attackersLeftAt >= 60) {
          setOccupationProgress(progressKey(claim, main), 0.0, times.main());
          iterator.remove();
          for (Player defender : defenders(claim)) {
            de.semiclaim.PlatformText.sendRich(defender, messages.isEnglish(defender)
                ? "<green>The final stand reset because the attackers left for 60 seconds."
                : "<green>Der letzte Stand wurde zurückgesetzt, weil die Angreifer "
                    + "60 Sekunden weg waren.");
          }
          continue;
        }
      } else {
        stand.attackersLeftAt = -1;
      }
      for (Player defender : Bukkit.getOnlinePlayers()) {
        if (!isDefender(claim, defender) || defender.isDead()) {
          continue;
        }
        UUID defenderId = defender.getUniqueId();
        if (stand.eliminated.contains(defenderId)) {
          continue;
        }
        boolean onMain = defender.getWorld().getUID().equals(main.getWorldId())
            && (defender.getLocation().getBlockX() >> 4) == main.getX()
            && (defender.getLocation().getBlockZ() >> 4) == main.getZ();
        if (onMain) {
          stand.participants.add(defenderId);
          stand.leftAt.remove(defenderId);
          glowThisTick.add(defenderId);
          applyFinalStandFatigue(defender);
        } else if (stand.participants.contains(defenderId)) {
          long leftAt = stand.leftAt.computeIfAbsent(defenderId, ignored -> nowSecond);
          if (nowSecond - leftAt >= 5) {
            stand.participants.remove(defenderId);
            stand.leftAt.remove(defenderId);
            stand.eliminated.add(defenderId);
          }
        }
      }
      Iterator<UUID> participantIterator = stand.participants.iterator();
      while (participantIterator.hasNext()) {
        UUID participant = participantIterator.next();
        if (Bukkit.getPlayer(participant) == null) {
          participantIterator.remove();
          stand.leftAt.remove(participant);
          stand.eliminated.add(participant);
        }
      }
      boolean defendersRemain = stand.participants.stream().anyMatch(id -> {
        Long leftAt = stand.leftAt.get(id);
        return leftAt == null || nowSecond - leftAt <= 5;
      });
      if (!defendersRemain && !attackers.isEmpty()) {
        captureMain(claim, attackers.iterator().next());
        iterator.remove();
      }
    }
  }

  private void captureMain(Claim claim, Player attacker) {
    claim.setMainCaptured(true);
    claim.setRaidProtection(false);
    claims.awardVaultByContribution(claim,
        raidContributions.getOrDefault(claim.getId(), Map.of()), attacker);
    raidContributions.remove(claim.getId());
    announceCapture(claim, attacker);
  }

  private java.util.List<Player> defendersOnMain(Claim claim, ClaimChunk main) {
    return Bukkit.getOnlinePlayers().stream().filter(player -> isDefender(claim, player)
        && player.getWorld().getUID().equals(main.getWorldId())
        && (player.getLocation().getBlockX() >> 4) == main.getX()
        && (player.getLocation().getBlockZ() >> 4) == main.getZ())
        .map(player -> (Player) player).toList();
  }

  private java.util.List<Player> defenders(Claim claim) {
    return Bukkit.getOnlinePlayers().stream().filter(player -> isDefender(claim, player))
        .map(player -> (Player) player).toList();
  }

  private boolean isDefender(Claim claim, Player player) {
    return player.getUniqueId().equals(claim.getOwnerId())
        || claim.getTrusted().contains(player.getUniqueId());
  }

  private void refreshRaidGlow() {
    Iterator<UUID> glowIterator = pluginGlow.iterator();
    while (glowIterator.hasNext()) {
      UUID playerId = glowIterator.next();
      if (!glowThisTick.contains(playerId)) {
        Player player = Bukkit.getPlayer(playerId);
        if (player != null) {
          player.removePotionEffect(PotionEffectType.GLOWING);
        }
        glowIterator.remove();
      }
    }
    for (UUID playerId : glowThisTick) {
      Player player = Bukkit.getPlayer(playerId);
      if (player != null && (pluginGlow.contains(playerId)
          || !player.hasPotionEffect(PotionEffectType.GLOWING))) {
        player.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 40, 0, true, false));
        pluginGlow.add(playerId);
      }
    }
  }

  private void applyFinalStandFatigue(Player defender) {
    int amplifier = Math.max(0,
        plugin.getConfig().getInt("raid.break.claim-fatigue-amplifier", 0));
    defender.addPotionEffect(
        new PotionEffect(PotionEffectType.MINING_FATIGUE, 60, amplifier, true, false));
  }

  private void clearRaidGlow() {
    for (UUID playerId : pluginGlow) {
      Player player = Bukkit.getPlayer(playerId);
      if (player != null) {
        player.removePotionEffect(PotionEffectType.GLOWING);
      }
    }
    pluginGlow.clear();
    glowThisTick.clear();
  }

  private void alertDefenders(Claim claim, ClaimChunk chunk) {
    for (Player defender : Bukkit.getOnlinePlayers()) {
      if (defender.getUniqueId().equals(claim.getOwnerId())
          || claim.getTrusted().contains(defender.getUniqueId())) {
        messages.send(defender, "raid-occupied", chunk.getX(), chunk.getZ());
        messages.alert(defender);
      }
    }
  }

  private void alertRaidStarted(Claim claim, Player attacker) {
    RaidAlertKey alertKey = new RaidAlertKey(claim.getId(), attacker.getUniqueId());
    if (!alertedClaims.add(alertKey)) {
      return;
    }
    ClaimChunk main = claim.getChunk(claim.getMainChunkKey());
    if (main == null && !claim.getChunks().isEmpty()) {
      main = claim.getChunks().get(0);
    }
    int x = main == null ? 0 : (main.getX() << 4) + 8;
    int z = main == null ? 0 : (main.getZ() << 4) + 8;
    for (Player defender : Bukkit.getOnlinePlayers()) {
      if (defender.getUniqueId().equals(claim.getOwnerId())
          || claim.getTrusted().contains(defender.getUniqueId())) {
        messages.send(defender, "raid-attacked", claim.getName(), x, z);
        messages.alert(defender);
      }
    }
  }

  private void renderDirectionBanner(Claim claim, ClaimChunk chunk, RaidMarkerKey markerKey) {
    ClaimChunk main = claim.getChunk(claim.getMainChunkKey());
    World world = Bukkit.getWorld(chunk.getWorldId());
    if (main == null || world == null || main.getKey().equals(chunk.getKey())
        || !world.getUID().equals(main.getWorldId())) {
      return;
    }
    int dx = main.getX() - chunk.getX();
    int dz = main.getZ() - chunk.getZ();
    BlockFace facing = Math.abs(dx) >= Math.abs(dz)
        ? dx >= 0 ? BlockFace.EAST : BlockFace.WEST
        : dz >= 0 ? BlockFace.SOUTH : BlockFace.NORTH;
    Location regionLocation = new Location(world, (chunk.getX() << 4) + 8.5,
        world.getMinHeight(), (chunk.getZ() << 4) + 8.5);
    if (!raidMarkersPending.add(markerKey)) {
      return;
    }
    ServerTasks.runAtLocation(plugin, regionLocation, () -> {
      try {
        RaidMarker existing = raidMarkers.get(markerKey);
        if (existing != null) {
          Entity entity = Bukkit.getEntity(existing.entityId());
          if (entity != null && entity.isValid()) {
            return;
          }
          raidMarkers.remove(markerKey, existing);
        }
        int x = (chunk.getX() << 4) + 8;
        int z = (chunk.getZ() << 4) + 8;
        Location markerLocation = new Location(world, x + 0.5,
            world.getHighestBlockYAt(x, z) + 1.0, z + 0.5);
        BlockDisplay banner = world.spawn(markerLocation, BlockDisplay.class);
        BlockData bannerData = Material.RED_BANNER.createBlockData();
        if (bannerData instanceof Rotatable rotatable) {
          rotatable.setRotation(facing);
        }
        banner.setBlock(bannerData);
        banner.setPersistent(false);
        banner.setInvulnerable(true);
        banner.setGlowing(true);
        raidMarkers.put(markerKey, new RaidMarker(banner.getUniqueId(), markerLocation));
      } finally {
        raidMarkersPending.remove(markerKey);
      }
    });
  }

  private void removeUnwantedRaidMarkers(Set<RaidMarkerKey> wanted) {
    for (Map.Entry<RaidMarkerKey, RaidMarker> entry : raidMarkers.entrySet()) {
      if (!wanted.contains(entry.getKey())
          && raidMarkers.remove(entry.getKey(), entry.getValue())) {
        removeRaidMarker(entry.getValue());
      }
    }
  }

  private void clearRaidMarkers() {
    for (RaidMarker marker : raidMarkers.values()) {
      removeRaidMarker(marker);
    }
    raidMarkers.clear();
    raidMarkersPending.clear();
  }

  private void removeRaidMarker(RaidMarker marker) {
    ServerTasks.runAtLocation(plugin, marker.location(), () -> {
      Entity entity = Bukkit.getEntity(marker.entityId());
      if (entity != null && entity.isValid()) {
        entity.remove();
      }
    });
  }

  private void updateRaidBars() {
    updateRaidBars(occupationTimes());
  }

  private void updateRaidBars(OccupationTimes times) {
    if (trackedRaidClaims.isEmpty() && raidBars.isEmpty()) {
      return;
    }
    Map<UUID, Set<UUID>> raidersByClaim = new HashMap<>();
    for (UUID id : raidMode) {
      Player raider = Bukkit.getPlayer(id);
      if (raider != null) {
        Claim current = claims.getAt(raider.getLocation());
        if (current != null && !claims.isOwnerOrTrusted(current, id)) {
          raidersByClaim.computeIfAbsent(current.getId(), ignored -> new HashSet<>()).add(id);
        }
      }
    }
    Map<UUID, Map<UUID, RaidBarView>> wantedBars = new HashMap<>();
    Iterator<UUID> trackedClaimIterator = trackedRaidClaims.iterator();
    while (trackedClaimIterator.hasNext()) {
      UUID claimId = trackedClaimIterator.next();
      Claim claim = claims.getById(claimId);
      if (claim == null || claim.getChunks().isEmpty()) {
        trackedClaimIterator.remove();
        continue;
      }
      int completed = 0;
      double units = 0.0;
      for (ClaimChunk chunk : claim.getChunks()) {
        OccupationProgressKey key = progressKey(claim, chunk);
        double chunkProgress = occupationSeconds.getOrDefault(key, 0.0);
        double chunkDuration = times.duration(claim, chunk);
        if (chunkProgress >= chunkDuration) {
          completed++;
        }
        units += Math.min(1.0, chunkProgress / chunkDuration);
      }
      float progress = (float) Math.max(0.0, Math.min(1.0, units / claim.getChunks().size()));
      boolean hasProgress = units > 0.0;
      Set<UUID> attackers = raidersByClaim.getOrDefault(claimId, Set.of());
      RaidBarView view = new RaidBarView(claim, progress, completed, claim.getChunks().size());
      for (UUID id : attackers) {
        wantedBars.computeIfAbsent(id, ignored -> new HashMap<>()).put(claimId, view);
      }
      if (hasProgress) {
        addDefenderBar(wantedBars, claim.getOwnerId(), view);
        for (UUID id : claim.getTrusted()) {
          addDefenderBar(wantedBars, id, view);
        }
      } else if (attackers.isEmpty()) {
        trackedClaimIterator.remove();
      }
    }

    for (Map.Entry<UUID, Map<UUID, RaidBar>> viewerBars : raidBars.entrySet()) {
      UUID viewerId = viewerBars.getKey();
      Player viewer = Bukkit.getPlayer(viewerId);
      Map<UUID, RaidBarView> wanted = wantedBars.getOrDefault(viewerId, Map.of());
      Iterator<Map.Entry<UUID, RaidBar>> iterator = viewerBars.getValue().entrySet().iterator();
      while (iterator.hasNext()) {
        Map.Entry<UUID, RaidBar> entry = iterator.next();
        if (viewer == null || !wanted.containsKey(entry.getKey())) {
          if (viewer == null) {
            entry.getValue().bar.removeAll();
          } else {
            entry.getValue().bar.removePlayer(viewer);
          }
          iterator.remove();
        }
      }
    }
    raidBars.values().removeIf(Map::isEmpty);

    for (Map.Entry<UUID, Map<UUID, RaidBarView>> viewerEntry : wantedBars.entrySet()) {
      Player viewer = Bukkit.getPlayer(viewerEntry.getKey());
      if (viewer == null) {
        continue;
      }
      Map<UUID, RaidBar> bars = raidBars.computeIfAbsent(viewer.getUniqueId(),
          ignored -> new HashMap<>());
      String language = messages.language(viewer);
      for (Map.Entry<UUID, RaidBarView> claimEntry : viewerEntry.getValue().entrySet()) {
        RaidBar display = bars.computeIfAbsent(claimEntry.getKey(), ignored -> new RaidBar(viewer));
        display.update(viewer, language, claimEntry.getValue());
      }
    }
  }

  private void addDefenderBar(Map<UUID, Map<UUID, RaidBarView>> wanted, UUID id,
      RaidBarView view) {
    if (id != null && Bukkit.getPlayer(id) != null) {
      wanted.computeIfAbsent(id, ignored -> new HashMap<>()).put(view.claim().getId(), view);
    }
  }

  private void clearRaidBars() {
    for (Map<UUID, RaidBar> playerBars : raidBars.values()) {
      for (RaidBar display : playerBars.values()) {
        display.bar.removeAll();
      }
    }
    raidBars.clear();
  }

  private void announceCapture(Claim claim, Player attacker) {
    messages.send(attacker, "captured", claim.getName());
    attacker.playSound(attacker.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.55f, 1.15f);
    for (Player player : Bukkit.getOnlinePlayers()) {
      if (player.getUniqueId().equals(claim.getOwnerId())
          || claim.getTrusted().contains(player.getUniqueId())) {
        messages.send(player, "captured", claim.getName());
        player.playSound(player.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.55f, 1.15f);
      }
    }
  }

  private void removeRaidInvisibility(Player player) {
    player.removePotionEffect(PotionEffectType.INVISIBILITY);
  }

  private void setOccupationProgress(OccupationProgressKey key, double progress, double needed) {
    if (progress <= 0.0) {
      occupationSeconds.remove(key);
    } else {
      occupationSeconds.put(key, progress);
    }
    if (progress >= needed) {
      occupiedChunks.add(key);
    } else if (progress <= 0.0) {
      occupiedChunks.remove(key);
    }
  }

  private OccupationTimes occupationTimes() {
    var config = plugin.getConfig();
    return new OccupationTimes(Math.max(5, config.getInt("raid.occupation.chunk-seconds", 120)),
        Math.max(5, config.getInt("raid.occupation.main-chunk-seconds", 120)),
        Math.max(0.0, config.getDouble("raid.occupation.decay-per-second", 0.1)));
  }

  private record OccupationTimes(int normal, int main, double decay) {
    int duration(Claim claim, ClaimChunk chunk) {
      return isMainChunk(claim, chunk) ? main : normal;
    }
  }

  private static boolean isMainChunk(Claim claim, ClaimChunk chunk) {
    return chunk.getKey().equals(claim.getMainChunkKey());
  }

  private boolean allOtherChunksOccupied(Claim claim) {
    for (ClaimChunk chunk : claim.getChunks()) {
      if (!isMainChunk(claim, chunk) && !isOccupied(claim, chunk)) {
        return false;
      }
    }
    return true;
  }

  private boolean canOccupyFromBorder(Claim claim, ClaimChunk chunk) {
    int x = chunk.getX();
    int z = chunk.getZ();
    UUID worldId = chunk.getWorldId();
    return isOpenSide(claim, worldId, x, z - 1) || isOpenSide(claim, worldId, x, z + 1)
        || isOpenSide(claim, worldId, x - 1, z) || isOpenSide(claim, worldId, x + 1, z);
  }

  private boolean isOpenSide(Claim claim, UUID worldId, int x, int z) {
    ClaimChunk neighbor = claims.getChunkInClaim(claim, worldId, x, z);
    return neighbor == null || isOccupied(claim, neighbor);
  }

  private boolean isAllowedUnoccupiedPlacement(Material material) {
    return material == Material.WATER || material == Material.COBWEB
        || material == Material.LADDER || material == Material.SCAFFOLDING;
  }

  private String directionToMain(Player player, Claim claim) {
    ClaimChunk main = claim.getChunk(claim.getMainChunkKey());
    if (main == null) {
      return "?";
    }
    Location location = player.getLocation();
    int x = main.getX() - (location.getBlockX() >> 4);
    int z = main.getZ() - (location.getBlockZ() >> 4);
    boolean english = messages.isEnglish(player);
    if (Math.abs(x) > Math.abs(z)) {
      return x > 0 ? (english ? "East →" : "Ost →") : "← West";
    }
    if (z == 0) {
      return english ? "Here" : "Hier";
    }
    return z > 0 ? (english ? "South ↓" : "Süd ↓")
        : (english ? "↑ North" : "↑ Nord");
  }

  private OccupationProgressKey progressKey(Claim claim, ClaimChunk chunk) {
    return new OccupationProgressKey(claim.getId(), chunk.getWorldId(),
        chunk.getX(), chunk.getZ());
  }

  private record OccupationProgressKey(UUID claimId, UUID worldId, int x, int z) {}

  private record RaidAlertKey(UUID claimId, UUID attackerId) {}

  private static final class FinalStand {
    private final Set<UUID> participants = new HashSet<>();
    private final Set<UUID> eliminated = new HashSet<>();
    private final Map<UUID, Long> leftAt = new HashMap<>();
    private long attackersLeftAt = -1;
  }

  private record RaidMarkerKey(UUID claimId, String chunkKey) {
  }

  private record RaidMarker(UUID entityId, Location location) {
  }

  private record BypassPermissionOverride(String permission, PermissionAttachment attachment) {}

  private record RaidBarView(Claim claim, float progress, int completedChunks, int totalChunks) {}

  private final class RaidBar {
    private final BossBar bar = Bukkit.createBossBar("", BarColor.RED, BarStyle.SOLID);
    private String name;
    private String language;
    private int percent;
    private int completed;
    private int total;

    private RaidBar(Player viewer) {
      bar.addPlayer(viewer);
    }

    private void update(Player viewer, String locale, RaidBarView view) {
      String currentName = view.claim().getName();
      int currentPercent = Math.round(view.progress() * 100);
      if (!locale.equals(language) || !currentName.equals(name) || currentPercent != percent
          || completed != view.completedChunks() || total != view.totalChunks()) {
        String title = messages.render(viewer, "raid-bossbar", currentName, currentPercent,
            view.completedChunks(), view.totalChunks());
        bar.setTitle(LegacyComponentSerializer.legacySection().serialize(
            MiniMessage.miniMessage().deserialize(title)));
        name = currentName;
        language = locale;
        percent = currentPercent;
        completed = view.completedChunks();
        total = view.totalChunks();
      }
      if (Double.compare(bar.getProgress(), view.progress()) != 0) {
        bar.setProgress(view.progress());
      }
    }
  }

  private String formatDuration(long seconds) {
    long hours = seconds / 3600;
    long minutes = (seconds % 3600) / 60;
    long remainingSeconds = seconds % 60;
    return String.format("%02d:%02d:%02d", hours, minutes, remainingSeconds);
  }
}
