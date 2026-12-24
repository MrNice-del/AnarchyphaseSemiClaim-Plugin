package de.semiclaim.service;

import de.semiclaim.ClaimMessages;
import de.semiclaim.SemiClaim;
import de.semiclaim.data.ClaimStore;
import de.semiclaim.model.Claim;
import de.semiclaim.model.ClaimArea;
import de.semiclaim.model.ClaimChunk;
import de.semiclaim.model.MemberRole;
import de.semiclaim.protection.WorldGuardService;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Claim creation, trust, vault, decay, and lookups. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin, store, and WorldGuard bridge are internal service dependencies.")
public final class ClaimService {

  private final SemiClaim plugin;
  private final ClaimStore store;
  private final ClaimMessages messages;
  private final WorldGuardService worldGuard;
  private final Map<ChunkKey, LocatedChunk> chunks = new HashMap<>();
  private final Map<UUID, PendingTransfer> pendingTransfers = new HashMap<>();
  private final Map<UUID, PendingUnclaim> pendingUnclaims = new HashMap<>();
  private final Set<UUID> autoClaimEnabled = new HashSet<>();
  private Predicate<Claim> claimBeingRaided = claim -> false;

  /** Creates the claim service and indexes persisted chunk records. */
  public ClaimService(SemiClaim plugin, ClaimStore store, ClaimMessages messages,
      WorldGuardService worldGuard) {
    this.plugin = plugin;
    this.store = store;
    this.messages = messages;
    this.worldGuard = worldGuard;
    rebuildIndex();
  }

  private void rebuildIndex() {
    chunks.clear();
    for (Claim claim : store.getClaims().values()) {
      for (ClaimChunk chunk : claim.getChunks()) {
        chunks.put(key(chunk.getWorldId(), chunk.getX(), chunk.getZ()),
            new LocatedChunk(claim, chunk));
      }
    }
  }

  /** Finds a claim by dimension and chunk coordinates. */
  public Claim getAt(World world, int chunkX, int chunkZ) {
    LocatedChunk located = chunks.get(key(world.getUID(), chunkX, chunkZ));
    return located == null ? null : located.claim();
  }

  /** Finds the chunk record at a Bukkit location. */
  public Claim getAt(org.bukkit.Location location) {
    return getAt(location.getWorld(), location.getBlockX() >> 4, location.getBlockZ() >> 4);
  }

  /** Finds the chunk record by dimension and chunk coordinates. */
  public ClaimChunk getChunkAt(World world, int chunkX, int chunkZ) {
    LocatedChunk located = chunks.get(key(world.getUID(), chunkX, chunkZ));
    return located == null ? null : located.chunk();
  }

  ClaimChunk getChunkInClaim(Claim claim, UUID worldId, int x, int z) {
    LocatedChunk located = chunks.get(key(worldId, x, z));
    return located != null && located.claim() == claim ? located.chunk() : null;
  }

  /** Checks whether a player owns or has full access to a claim. */
  public boolean isOwnerOrTrusted(Claim claim, UUID playerId) {
    return claim != null
        && (claim.getOwnerId().equals(playerId) || claim.getTrusted().contains(playerId));
  }

  /** Checks whether a player has access through a private area, but not to the full region. */
  public boolean hasChunkOnlyAccess(Claim claim, ClaimChunk chunk, UUID playerId) {
    if (claim == null || chunk == null || playerId == null
        || claim.getOwnerId().equals(playerId) || claim.getMemberRole(playerId) != null) {
      return false;
    }
    if (chunk.getTrusted().contains(playerId)) {
      return true;
    }
    ClaimArea area = claim.getAreaForChunk(chunk.getKey());
    return area != null && area.getTrusted().contains(playerId);
  }

  /** Checks full-claim access and any private area restriction on the selected chunk. */
  public boolean hasAccess(Claim claim, ClaimChunk chunk, UUID playerId) {
    if (claim == null || playerId == null) {
      return false;
    }
    if (claim.getOwnerId().equals(playerId)) {
      return true;
    }
    MemberRole role = claim.getMemberRole(playerId);
    if (role == MemberRole.MANAGER || role == MemberRole.CO_OWNER || chunk == null) {
      return role == MemberRole.MANAGER || role == MemberRole.CO_OWNER
          || claim.getTrusted().contains(playerId);
    }
    if (chunk.getTrusted().contains(playerId)) {
      return true;
    }
    ClaimArea area = claim.getAreaForChunk(chunk.getKey());
    if (area != null) {
      return area.getTrusted().contains(playerId);
    }
    if (role == MemberRole.TRUSTED) {
      return true;
    }
    return false;
  }

  /** Returns whether the player can manage region-wide settings. */
  public boolean canManageClaim(Player player, Claim claim) {
    return claim != null && (isOwner(player, claim)
        || claim.getMemberRole(player.getUniqueId()) == MemberRole.CO_OWNER);
  }

  /** Returns whether the player can manage members and private areas. */
  public boolean canManageMembers(Player player, Claim claim) {
    if (claim == null) {
      return false;
    }
    if (isOwner(player, claim)) {
      return true;
    }
    MemberRole role = claim.getMemberRole(player.getUniqueId());
    return role == MemberRole.MANAGER || role == MemberRole.CO_OWNER;
  }

  /** Promotes a known member, enforcing owner and co-owner appointment rules. */
  public boolean promote(Player actor, String playerName) {
    return promote(actor, getAt(actor.getLocation()), playerName);
  }

  /** Promotes a known member in the selected region. */
  public boolean promote(Player actor, Claim claim, String playerName) {
    if (!canManageMembers(actor, claim)) {
      return fail(actor, claim == null ? "no-claim" : "not-owner");
    }
    OfflinePlayer target = findKnownPlayer(playerName);
    if (target == null) {
      return fail(actor, "player-unknown");
    }
    UUID targetId = target.getUniqueId();
    MemberRole current = claim.getMemberRole(targetId);
    MemberRole next;
    if (current == MemberRole.TRUSTED) {
      if (!canAppointManager(actor, claim)) {
        return fail(actor, "not-owner");
      }
      next = MemberRole.MANAGER;
    } else if (current == MemberRole.MANAGER && isOwner(actor, claim)) {
      next = MemberRole.CO_OWNER;
    } else {
      return fail(actor, "role-cannot-promote");
    }
    if (targetId.equals(claim.getOwnerId())) {
      return fail(actor, "already-trusted");
    }
    claim.setMemberRole(targetId, next);
    worldGuard.updateClaim(claim);
    save();
    String targetName = target.getName() == null ? playerName : target.getName();
    messages.send(actor, "role-promoted", targetName, roleLabel(actor, next));
    messages.success(actor);
    Player targetPlayer = target.getPlayer();
    if (target.isOnline() && targetPlayer != null) {
      messages.send(targetPlayer, "role-received", roleLabel(targetPlayer, next), claim.getName());
      messages.success(targetPlayer);
    }
    return true;
  }

  /** Demotes a known member, enforcing that only owners can change co-owner roles. */
  public boolean demote(Player actor, String playerName) {
    return demote(actor, getAt(actor.getLocation()), playerName);
  }

  /** Demotes a known member in the selected region. */
  public boolean demote(Player actor, Claim claim, String playerName) {
    if (!canManageMembers(actor, claim)) {
      return fail(actor, claim == null ? "no-claim" : "not-owner");
    }
    OfflinePlayer target = findKnownPlayer(playerName);
    if (target == null) {
      return fail(actor, "player-unknown");
    }
    MemberRole current = claim.getMemberRole(target.getUniqueId());
    if (current == MemberRole.CO_OWNER) {
      if (!isOwner(actor, claim)) {
        return fail(actor, "not-owner");
      }
      claim.setMemberRole(target.getUniqueId(), MemberRole.MANAGER);
    } else if (current == MemberRole.MANAGER) {
      if (!canAppointManager(actor, claim)) {
        return fail(actor, "not-owner");
      }
      claim.setMemberRole(target.getUniqueId(), MemberRole.TRUSTED);
    } else {
      return fail(actor, "role-cannot-demote");
    }
    worldGuard.updateClaim(claim);
    save();
    String targetName = target.getName() == null ? playerName : target.getName();
    messages.send(actor, "role-demoted", targetName, roleLabel(actor,
        claim.getMemberRole(target.getUniqueId())));
    messages.success(actor);
    Player onlineTarget = target.getPlayer();
    if (onlineTarget != null) {
      messages.send(onlineTarget, "role-lost", claim.getName());
      messages.success(onlineTarget);
    }
    return true;
  }

  /** Removes a member's own access from the region they are standing in. */
  public boolean leaveRegion(Player player) {
    return leaveRegion(player, getAt(player.getLocation()));
  }

  /** Removes membership from the selected region. */
  public boolean leaveRegion(Player player, Claim claim) {
    if (claim == null) {
      return fail(player, "no-claim");
    }
    if (isOwner(player, claim) || !claim.removeMember(player.getUniqueId())) {
      return fail(player, "not-trusted");
    }
    for (ClaimChunk chunk : claim.getChunks()) {
      chunk.getWorkstationTrusted().remove(player.getUniqueId());
    }
    worldGuard.updateClaim(claim);
    save();
    messages.send(player, "region-left", claim.getName());
    messages.success(player);
    return true;
  }

  /** Creates a private area containing the current chunk. */
  public boolean createArea(Player player, String rawName) {
    Claim claim = getAt(player.getLocation());
    ClaimChunk chunk = getChunkAt(player.getWorld(), player.getLocation().getBlockX() >> 4,
        player.getLocation().getBlockZ() >> 4);
    if (!canManageMembers(player, claim) || chunk == null) {
      return areaFailure(player, claim == null ? "Stand in one of your regions first."
          : "Only the owner, managers, and co-owners can manage areas.",
          "Stand in one of your regions first.",
          "Only the owner, managers, and co-owners can manage areas.");
    }
    String name = cleanName(rawName == null || rawName.isBlank()
        ? "Area " + (claim.getAreas().size() + 1) : rawName);
    String key = areaKey(name);
    if (claim.getAreaForChunk(chunk.getKey()) != null) {
      return areaFailure(player, "This chunk is already assigned to an area.",
          "This chunk is already assigned to an area.",
          "Dieser Chunk ist bereits einem Bereich zugeordnet.");
    }
    if (claim.getAreas().containsKey(key)) {
      return areaFailure(player, "An area with that name already exists.",
          "An area with that name already exists.",
          "Ein Bereich mit diesem Namen existiert bereits.");
    }
    ClaimArea area = new ClaimArea(name);
    area.getChunkKeys().add(chunk.getKey());
    claim.getAreas().put(key, area);
    save();
    return areaSuccess(player, "Created area " + name + ".", "Bereich " + name + " erstellt.");
  }

  /** Adds the current claim chunk to an existing named area. */
  public boolean extendArea(Player player, String rawName) {
    Claim claim = getAt(player.getLocation());
    ClaimChunk chunk = getChunkAt(player.getWorld(), player.getLocation().getBlockX() >> 4,
        player.getLocation().getBlockZ() >> 4);
    if (!canManageMembers(player, claim) || chunk == null) {
      return areaFailure(player, "Stand in one of your regions first.",
          "Stand in one of your regions first.", "Stelle dich zuerst in eine deiner Regionen.");
    }
    ClaimArea area = rawName == null || rawName.isBlank()
        ? claim.getAreaForChunk(chunk.getKey()) : claim.getArea(rawName);
    if (area == null) {
      return areaFailure(player, "Area not found. Use /area create <name> first.",
          "Area not found. Use /area create <name> first.",
          "Bereich nicht gefunden. Nutze zuerst /area create <Name>.");
    }
    ClaimArea existing = claim.getAreaForChunk(chunk.getKey());
    if (existing != null && existing != area) {
      return areaFailure(player, "This chunk belongs to another area.",
          "This chunk belongs to another area.", "Dieser Chunk gehoert zu einem anderen Bereich.");
    }
    if (existing == null && !areaTouchesChunk(claim, area, chunk)) {
      return areaFailure(player, "An area can only grow into an adjacent chunk.",
          "An area can only grow into an adjacent chunk.",
          "Ein Bereich kann nur auf einen angrenzenden Chunk erweitert werden.");
    }
    area.getChunkKeys().add(chunk.getKey());
    save();
    return areaSuccess(player, "Added this chunk to " + area.getName() + ".",
        "Chunk zu " + area.getName() + " hinzugefuegt.");
  }

  /** Removes the current chunk from an area, or deletes a named area entirely. */
  public boolean removeArea(Player player, String rawName) {
    Claim claim = getAt(player.getLocation());
    ClaimChunk chunk = getChunkAt(player.getWorld(), player.getLocation().getBlockX() >> 4,
        player.getLocation().getBlockZ() >> 4);
    if (!canManageMembers(player, claim) || chunk == null) {
      return areaFailure(player, "Stand in one of your regions first.",
          "Stand in one of your regions first.", "Stelle dich zuerst in eine deiner Regionen.");
    }
    ClaimArea area = rawName == null || rawName.isBlank()
        ? claim.getAreaForChunk(chunk.getKey()) : claim.getArea(rawName);
    if (area == null) {
      return areaFailure(player, "Area not found.", "Area not found.",
          "Bereich nicht gefunden.");
    }
    if (rawName == null || rawName.isBlank()) {
      area.getChunkKeys().remove(chunk.getKey());
      if (area.getChunkKeys().isEmpty()) {
        claim.getAreas().remove(areaKey(area.getName()));
      }
      save();
      return areaSuccess(player, "Removed this chunk from " + area.getName() + ".",
          "Chunk aus " + area.getName() + " entfernt.");
    }
    claim.getAreas().remove(areaKey(area.getName()));
    save();
    return areaSuccess(player, "Deleted area " + area.getName() + ".",
        "Bereich " + area.getName() + " geloescht.");
  }

  /** Deletes one named area from a selected region without depending on the player's location. */
  public boolean deleteArea(Player player, Claim claim, String rawName) {
    if (!canManageMembers(player, claim)) {
      return areaFailure(player, "Only region managers can manage area access.",
          "Only region managers can manage area access.",
          "Nur die Regionsverwaltung kann Bereiche verwalten.");
    }
    ClaimArea area = claim.getArea(rawName);
    if (area == null) {
      return areaFailure(player, "Area not found.", "Area not found.",
          "Bereich nicht gefunden.");
    }
    claim.getAreas().remove(areaKey(area.getName()));
    worldGuard.updateClaim(claim);
    save();
    return areaSuccess(player, "Deleted area " + area.getName() + ".",
        "Bereich " + area.getName() + " geloescht.");
  }

  /** Renames an area selected by its current chunk or by name. */
  public boolean renameArea(Player player, String oldName, String newName) {
    Claim claim = getAt(player.getLocation());
    ClaimChunk chunk = getChunkAt(player.getWorld(), player.getLocation().getBlockX() >> 4,
        player.getLocation().getBlockZ() >> 4);
    if (!canManageMembers(player, claim) || chunk == null) {
      return areaFailure(player, "Stand in one of your regions first.",
          "Stand in one of your regions first.", "Stelle dich zuerst in eine deiner Regionen.");
    }
    ClaimArea area = oldName == null || oldName.isBlank()
        ? claim.getAreaForChunk(chunk.getKey()) : claim.getArea(oldName);
    if (area == null) {
      return areaFailure(player, "Area not found.", "Area not found.",
          "Bereich nicht gefunden.");
    }
    String cleanName = cleanName(newName);
    String newKey = areaKey(cleanName);
    if (claim.getAreas().containsKey(newKey) && claim.getAreas().get(newKey) != area) {
      return areaFailure(player, "An area with that name already exists.",
          "An area with that name already exists.",
          "Ein Bereich mit diesem Namen existiert bereits.");
    }
    claim.getAreas().remove(areaKey(area.getName()));
    area.setName(cleanName);
    claim.getAreas().put(newKey, area);
    save();
    return areaSuccess(player, "Renamed area to " + cleanName + ".",
        "Bereich in " + cleanName + " umbenannt.");
  }

  /** Merges the area containing the current chunk into a named area in the same region. */
  public boolean mergeAreas(Player player, String targetName) {
    Claim claim = getAt(player.getLocation());
    ClaimChunk chunk = getChunkAt(player.getWorld(), player.getLocation().getBlockX() >> 4,
        player.getLocation().getBlockZ() >> 4);
    if (!canManageMembers(player, claim) || chunk == null) {
      return areaFailure(player, "Stand in one of your regions first.",
          "Stand in one of your regions first.", "Stelle dich zuerst in eine deiner Regionen.");
    }
    ClaimArea source = claim.getAreaForChunk(chunk.getKey());
    ClaimArea target = claim.getArea(targetName);
    if (source == null || target == null || source == target) {
      return areaFailure(player, "Stand in an area and name a different target area.",
          "Stand in an area and name a different target area.",
          "Stelle dich in einen Bereich und nenne einen anderen Zielbereich.");
    }
    boolean adjacent = source.getChunkKeys().stream()
        .map(claim::getChunk)
        .filter(java.util.Objects::nonNull)
        .anyMatch(sourceChunk -> areaTouchesChunk(claim, target, sourceChunk));
    if (!adjacent) {
      return areaFailure(player, "Areas can only be merged when they share a border.",
          "Areas can only be merged when they share a border.",
          "Bereiche können nur zusammengeführt werden, wenn sie aneinandergrenzen.");
    }
    target.getChunkKeys().addAll(source.getChunkKeys());
    target.getTrusted().addAll(source.getTrusted());
    claim.getAreas().remove(areaKey(source.getName()));
    save();
    return areaSuccess(player, "Merged " + source.getName() + " into " + target.getName() + ".",
        source.getName() + " wurde mit " + target.getName() + " verbunden.");
  }

  private boolean areaTouchesChunk(Claim claim, ClaimArea area, ClaimChunk candidate) {
    for (String areaChunkKey : area.getChunkKeys()) {
      ClaimChunk areaChunk = claim.getChunk(areaChunkKey);
      if (areaChunk != null && areaChunk.getWorldId().equals(candidate.getWorldId())
          && Math.abs(areaChunk.getX() - candidate.getX())
              + Math.abs(areaChunk.getZ() - candidate.getZ()) == 1) {
        return true;
      }
    }
    return false;
  }

  /** Grants or removes access to an area without changing region-wide membership. */
  public boolean trustArea(Player actor, String playerName, String areaName, boolean grant) {
    Claim claim = getAt(actor.getLocation());
    if (!canManageMembers(actor, claim)) {
      return areaFailure(actor, "Only region managers can manage area access.",
          "Only region managers can manage area access.",
          "Nur die Regionsverwaltung kann Bereichszugriffe verwalten.");
    }
    ClaimChunk chunk = getChunkAt(actor.getWorld(), actor.getLocation().getBlockX() >> 4,
        actor.getLocation().getBlockZ() >> 4);
    ClaimArea area = areaName == null || areaName.isBlank()
        ? chunk == null ? null : claim.getAreaForChunk(chunk.getKey()) : claim.getArea(areaName);
    if (area == null) {
      return areaFailure(actor, "Area not found.", "Area not found.",
          "Bereich nicht gefunden.");
    }
    return trustArea(actor, claim, playerName, area.getName(), grant);
  }

  /** Grants or removes access to a named area in a selected region. */
  public boolean trustArea(Player actor, Claim claim, String playerName, String areaName,
      boolean grant) {
    if (!canManageMembers(actor, claim)) {
      return areaFailure(actor, "Only region managers can manage area access.",
          "Only region managers can manage area access.",
          "Nur die Regionsverwaltung kann Bereichszugriffe verwalten.");
    }
    ClaimArea area = claim.getArea(areaName);
    if (area == null) {
      return areaFailure(actor, "Area not found.", "Area not found.",
          "Bereich nicht gefunden.");
    }
    OfflinePlayer target = findKnownPlayer(playerName);
    if (target == null) {
      return fail(actor, "player-unknown");
    }
    if (target.getUniqueId().equals(claim.getOwnerId())
        || claim.getMemberRole(target.getUniqueId()) == MemberRole.MANAGER
        || claim.getMemberRole(target.getUniqueId()) == MemberRole.CO_OWNER) {
      return areaFailure(actor, "Owners and managers already have access to every area.",
          "Owners and managers already have access to every area.",
          "Owner und Verwaltung haben bereits Zugriff auf alle Bereiche.");
    }
    boolean changed = grant ? area.getTrusted().add(target.getUniqueId())
        : area.getTrusted().remove(target.getUniqueId());
    if (!changed) {
      String englishError = grant ? "Player already has access to this area."
          : "Player does not have access to this area.";
      return areaFailure(actor, grant ? "Player already has access to this area."
              : "Player does not have access to this area.", englishError,
          grant ? "Der Spieler hat bereits Zugriff auf diesen Bereich."
              : "Der Spieler hat keinen Zugriff auf diesen Bereich.");
    }
    save();
    String displayName = target.getName() == null ? playerName : target.getName();
    return areaSuccess(actor, (grant ? "Granted " : "Removed ") + displayName + " access to "
        + area.getName() + ".", (grant ? displayName + " hat jetzt Zugriff auf "
            : "Zugriff für " + displayName + " auf ") + area.getName() + ".");
  }

  private String areaKey(String name) {
    return name.trim().toLowerCase(java.util.Locale.ROOT);
  }

  private boolean areaFailure(Player player, String english, String englishFallback,
      String german) {
    de.semiclaim.PlatformText.sendRich(player,
        "<red>" + (messages.isEnglish(player) ? englishFallback : german));
    messages.failure(player);
    return false;
  }

  private boolean areaSuccess(Player player, String english, String german) {
    de.semiclaim.PlatformText.sendRich(player,
        "<green>" + (messages.isEnglish(player) ? english : german));
    messages.success(player);
    return true;
  }

  private boolean canAppointManager(Player actor, Claim claim) {
    return isOwner(actor, claim)
        || claim.getMemberRole(actor.getUniqueId()) == MemberRole.CO_OWNER;
  }

  private String roleLabel(org.bukkit.command.CommandSender sender, MemberRole role) {
    boolean english = sender instanceof Player player && messages.isEnglish(player);
    return switch (role) {
      case TRUSTED -> english ? "Trusted" : "Vertraut";
      case MANAGER -> "Manager";
      case CO_OWNER -> english ? "Co-Owner" : "Mitbesitzer";
    };
  }

  /** Returns all persistent claim records. */
  public List<Claim> getClaims() {
    return new ArrayList<>(store.getClaims().values());
  }

  /** Returns the configured diamond price for adding one chunk. */
  public int getChunkCost() {
    return Math.max(0, plugin.getConfig().getInt("claim.cost-diamonds", 4));
  }

  /** Returns the configured square distance from other owners' chunks. */
  public int getMinimumGapChunks() {
    return Math.max(0, plugin.getConfig().getInt("claim.minimum-gap-chunks", 3));
  }

  /** Returns the configured maximum number of owned chunks in one world, or zero if unlimited. */
  public int getMaximumChunksPerWorld() {
    return Math.max(0, plugin.getConfig().getInt("claim.max-chunks-per-world", 350));
  }

  /** Returns the configured maximum number of owned regions in one world, or zero if unlimited. */
  public int getMaximumRegionsPerWorld() {
    return Math.max(0, plugin.getConfig().getInt("claim.max-regions-per-world", 4));
  }

  /** Adds temporary WorldGuard member access for a raider in one foreign claim chunk. */
  public void setRaidModeAccess(UUID playerId, Claim claim, ClaimChunk chunk) {
    worldGuard.setRaidModeAccess(playerId, claim, chunk);
  }

  /** Removes one raider's temporary WorldGuard member access. */
  public void clearRaidModeAccess(UUID playerId) {
    worldGuard.clearRaidModeAccess(playerId);
  }

  /** Removes every temporary WorldGuard member grant. */
  public void clearRaidModeAccess() {
    worldGuard.clearRaidModeAccess();
  }

  /** Supplies the current-claim raid state used to prevent ownership transfers mid-raid. */
  public void setClaimRaidPredicate(Predicate<Claim> predicate) {
    claimBeingRaided = predicate;
  }

  /** Toggles automatic claiming of unclaimed chunks entered by the player. */
  public void toggleAutoClaim(Player player) {
    UUID id = player.getUniqueId();
    boolean enabled;
    if (autoClaimEnabled.remove(id)) {
      enabled = false;
    } else {
      autoClaimEnabled.add(id);
      enabled = true;
    }
    String message;
    if (messages.isEnglish(player)) {
      message = enabled ? "<green>Automatic claiming enabled."
          : "<yellow>Automatic claiming disabled.";
    } else {
      message = enabled ? "<green>Automatisches Claimen aktiviert."
          : "<yellow>Automatisches Claimen deaktiviert.";
    }
    de.semiclaim.PlatformText.sendRich(player, message);
    messages.success(player);
  }

  /** Returns whether automatic claiming is enabled for the player's current session. */
  public boolean isAutoClaimEnabled(UUID playerId) {
    return autoClaimEnabled.contains(playerId);
  }

  /** Clears the session-only automatic claim preference when its player leaves. */
  public void stopAutoClaim(UUID playerId) {
    autoClaimEnabled.remove(playerId);
  }

  /** Starts a short confirmation window for a chunk, region, or current-world unclaim. */
  public boolean requestUnclaim(Player player, String scope) {
    String normalized = scope == null ? "chunk" : scope.toLowerCase(java.util.Locale.ROOT);
    World world = player.getWorld();
    List<UUID> ids = new ArrayList<>();
    Claim current = getAt(player.getLocation());
    if (normalized.equals("chunk")) {
      if (!isOwner(player, current)) {
        return fail(player, current == null ? "no-claim" : "not-owner");
      }
      ids.add(current.getId());
    } else if (normalized.equals("region")) {
      if (!isOwner(player, current)) {
        return fail(player, current == null ? "no-claim" : "not-owner");
      }
      ids.add(current.getId());
    } else if (normalized.equals("all")) {
      for (Claim claim : store.getClaims().values()) {
        if (isOwner(player, claim) && claim.getChunks().stream()
            .anyMatch(chunk -> chunk.getWorldId().equals(world.getUID()))) {
          ids.add(claim.getId());
        }
      }
      if (ids.isEmpty()) {
        return fail(player, "no-claim");
      }
    } else {
      de.semiclaim.PlatformText.sendRich(player, messages.isEnglish(player)
          ? "<red>Use /unclaim [region|all]." : "<red>Nutze /unclaim [region|all].");
      messages.failure(player);
      return false;
    }
    int chunks = ids.stream().map(this::getById).filter(java.util.Objects::nonNull)
        .mapToInt(claim -> normalized.equals("chunk") ? 1 : (int) claim.getChunks().stream()
            .filter(chunk -> chunk.getWorldId().equals(world.getUID())).count()).sum();
    pendingUnclaims.put(player.getUniqueId(), new PendingUnclaim(normalized, ids,
        world.getUID(), normalized.equals("chunk") ? player.getLocation().getBlockX() >> 4 : 0,
        normalized.equals("chunk") ? player.getLocation().getBlockZ() >> 4 : 0,
        System.currentTimeMillis() + Duration.ofSeconds(30).toMillis()));
    String prompt = messages.isEnglish(player)
        ? "<yellow>This will unclaim " + chunks
            + " chunk(s). Type <white>/unclaim confirm</white> within 30 seconds, "
            + "or <white>/unclaim decline</white>."
        : "<yellow>Es werden " + chunks
            + " Chunk(s) entclaimt. Tippe innerhalb von 30 Sekunden "
            + "<white>/unclaim confirm</white> oder <white>/unclaim decline</white>.";
    de.semiclaim.PlatformText.sendRich(player, prompt);
    messages.alert(player);
    return true;
  }

  /** Applies a pending unclaim request after revalidating ownership and its dimension. */
  public boolean confirmUnclaim(Player player) {
    PendingUnclaim request = pendingUnclaims.remove(player.getUniqueId());
    if (request == null || request.expiresAtMillis() < System.currentTimeMillis()) {
      de.semiclaim.PlatformText.sendRich(player, messages.isEnglish(player)
          ? "<red>No unclaim confirmation is waiting."
          : "<red>Es wartet keine Entclaim-Bestätigung.");
      messages.failure(player);
      return false;
    }
    int removedChunks = 0;
    int refunded = 0;
    Map<Claim, List<ClaimChunk>> batch = new LinkedHashMap<>();
    for (UUID claimId : request.claimIds()) {
      Claim claim = getById(claimId);
      if (!isOwner(player, claim)) {
        continue;
      }
      if (request.scope().equals("chunk")) {
        ClaimChunk chunk = getChunkInClaim(claim, request.worldId(), request.chunkX(),
            request.chunkZ());
        if (chunk != null && unclaimChunk(player, claim, chunk)) {
          removedChunks++;
          refunded += chunkCost();
        }
      } else {
        List<ClaimChunk> worldChunks = claim.getChunks().stream()
            .filter(chunk -> chunk.getWorldId().equals(request.worldId())).toList();
        if (!worldChunks.isEmpty()) {
          batch.put(claim, worldChunks);
        }
      }
    }
    if (!batch.isEmpty()) {
      if (!worldGuard.removeChunks(request.worldId(), batch)) {
        return fail(player, "unclaim-failed");
      }
      for (var entry : batch.entrySet()) {
        for (ClaimChunk chunk : entry.getValue()) {
          finishChunkRemoval(player, entry.getKey(), chunk);
          removedChunks++;
          refunded += chunkCost();
        }
      }
      save();
    }
    if (removedChunks == 0) {
      return fail(player, "unclaim-failed");
    }
    String result = messages.isEnglish(player)
        ? "<green>Unclaimed " + removedChunks + " chunk(s). <aqua>" + refunded
            + " diamonds</aqua> refunded."
        : "<green>" + removedChunks + " Chunk(s) entclaimt. <aqua>" + refunded
            + " Diamanten</aqua> erstattet.";
    de.semiclaim.PlatformText.sendRich(player, result);
    messages.success(player);
    return true;
  }

  /** Cancels a pending unclaim confirmation. */
  public void declineUnclaim(Player player) {
    if (pendingUnclaims.remove(player.getUniqueId()) == null) {
      de.semiclaim.PlatformText.sendRich(player, messages.isEnglish(player)
          ? "<red>No unclaim confirmation is waiting."
          : "<red>Es wartet keine Entclaim-Bestätigung.");
      messages.failure(player);
      return;
    }
    messages.send(player, "action-cancelled");
    messages.success(player);
  }

  /** Claims the player's current chunk or expands an edge-adjacent owned claim. */
  public boolean createOrExpand(Player player, String rawName) {
    if (!plugin.getConfig().getBoolean("claim.creation-enabled", true)) {
      return fail(player, "claim-creation-disabled");
    }
    World world = player.getWorld();
    if (!isClaimWorld(world)) {
      return fail(player, "dimension");
    }
    int x = player.getLocation().getBlockX() >> 4;
    int z = player.getLocation().getBlockZ() >> 4;
    if (getAt(world, x, z) != null) {
      return fail(player, "already-claimed");
    }
    List<Claim> adjacentOwned = adjacentOwnedClaims(player.getUniqueId(), world, x, z);
    if (!adjacentOwned.isEmpty()) {
      Claim region = adjacentOwned.getFirst();
      return addChunk(player, region, world, x, z,
          connectedRegionRecords(region, world, x, z));
    }
    int regionLimit = getMaximumRegionsPerWorld();
    if (regionLimit > 0 && countOwnedRegions(player.getUniqueId(), world) >= regionLimit) {
      return fail(player, "claim-region-limit", regionLimit, world.getName());
    }
    if (!isFarEnoughFromOtherOwners(player.getUniqueId(), world, x, z)) {
      int[] nearest = findNearestAvailable(player.getUniqueId(), world, x, z);
      return fail(player, "too-close", nearest[0], nearest[1]);
    }
    if (!worldGuard.isChunkAvailable(world, x, z)) {
      return fail(player, "already-claimed");
    }
    int cost = chunkCost();
    if (!chargeDiamonds(player, cost)) {
      return fail(player, "not-enough", cost);
    }
    String name = rawName == null || rawName.isBlank()
        ? nextRegionName(player.getUniqueId(), world) : cleanName(rawName);
    Claim claim = new Claim(UUID.randomUUID(), player.getUniqueId(), player.getName(), name,
        System.currentTimeMillis());
    ClaimChunk chunk = new ClaimChunk(world.getUID(), world.getName(), x, z);
    claim.getChunks().add(chunk);
    claim.setMainChunkKey(chunk.getKey());
    store.getClaims().put(claim.getId(), claim);
    if (!worldGuard.addChunk(claim, chunk, world)) {
      store.getClaims().remove(claim.getId());
      refundDiamonds(player, cost);
      return fail(player, "already-claimed");
    }
    chunks.put(key(world.getUID(), x, z), new LocatedChunk(claim, chunk));
    save();
    messages.send(player, "created", name, cost);
    messages.success(player);
    return true;
  }

  /** Adds the player's current chunk to an edge-adjacent claim they own. */
  public boolean expand(Player player) {
    if (!plugin.getConfig().getBoolean("claim.creation-enabled", true)) {
      return fail(player, "claim-creation-disabled");
    }
    World world = player.getWorld();
    if (!isClaimWorld(world)) {
      return fail(player, "dimension");
    }
    int x = player.getLocation().getBlockX() >> 4;
    int z = player.getLocation().getBlockZ() >> 4;
    if (getAt(world, x, z) != null) {
      return fail(player, "already-claimed");
    }
    List<Claim> adjacentOwned = adjacentOwnedClaims(player.getUniqueId(), world, x, z);
    if (adjacentOwned.isEmpty()) {
      return fail(player, "not-connected");
    }
    Claim region = adjacentOwned.getFirst();
    return addChunk(player, region, world, x, z,
        connectedRegionRecords(region, world, x, z));
  }

  private boolean addChunk(Player player, Claim claim, World world, int x, int z,
      List<Claim> mergeSources) {
    int chunkLimit = getMaximumChunksPerWorld();
    if (chunkLimit > 0 && countOwnedChunks(claim.getOwnerId(), world) >= chunkLimit) {
      return fail(player, "claim-chunk-limit", chunkLimit, world.getName());
    }
    for (Claim source : mergeSources) {
      if (claimBeingRaided.test(claim) || claimBeingRaided.test(source)) {
        return fail(player, "region-merge-raid");
      }
    }
    ItemStack[] mergedVault = mergeVaultContents(claim, mergeSources);
    if (mergedVault == null) {
      return fail(player, "region-vault-merge-full");
    }
    int cost = chunkCost();
    if (!chargeDiamonds(player, cost)) {
      return fail(player, "not-enough", cost);
    }
    ClaimChunk chunk = new ClaimChunk(world.getUID(), world.getName(), x, z);
    if (!worldGuard.addAndMergeChunk(claim, chunk, world, mergeSources)) {
      refundDiamonds(player, cost);
      return fail(player, "already-claimed");
    }
    claim.getChunks().add(chunk);
    chunks.put(key(world.getUID(), x, z), new LocatedChunk(claim, chunk));
    for (Claim source : mergeSources) {
      mergeClaimData(claim, source, mergedVault);
      for (ClaimChunk sourceChunk : source.getChunks()) {
        chunks.put(key(sourceChunk.getWorldId(), sourceChunk.getX(), sourceChunk.getZ()),
            new LocatedChunk(claim, sourceChunk));
      }
      store.getClaims().remove(source.getId());
    }
    System.arraycopy(mergedVault, 0, claim.getVault(), 0, mergedVault.length);
    save();
    messages.send(player, "expanded", claim.getName(), cost);
    messages.success(player);
    return true;
  }

  /** Renames the claim containing the player. */
  public boolean rename(Player player, String name) {
    Claim claim = getAt(player.getLocation());
    return rename(player, claim, name);
  }

  /** Renames a claim selected in the owner menu. */
  public boolean rename(Player player, Claim claim, String name) {
    if (!canManageClaim(player, claim)) {
      return fail(player, claim == null ? "no-claim" : "not-owner");
    }
    claim.setName(cleanName(name));
    save();
    messages.send(player, "created-name", claim.getName());
    messages.success(player);
    return true;
  }

  /** Sets a private custom display name on the current claim chunk. */
  public boolean renameChunk(Player player, String name) {
    Claim claim = getAt(player.getLocation());
    ClaimChunk chunk = getChunkAt(player.getWorld(), player.getLocation().getBlockX() >> 4,
        player.getLocation().getBlockZ() >> 4);
    return renameChunk(player, claim, chunk, name);
  }

  /** Sets a private custom display name on a selected chunk. */
  public boolean renameChunk(Player player, Claim claim, ClaimChunk chunk, String name) {
    if (!canManageClaim(player, claim)) {
      return fail(player, claim == null ? "no-claim" : "not-owner");
    }
    if (!claim.getChunks().contains(chunk)) {
      return fail(player, "no-claim");
    }
    chunk.setCustomName(name.equalsIgnoreCase("clear") ? "" : cleanName(name));
    save();
    messages.send(player, "chunk-name", claim.getChunkDisplayName(chunk));
    messages.success(player);
    return true;
  }

  /** Grants full claim access or workstation-only access in the current chunk. */
  public boolean trust(Player player, String name, boolean workstationOnly) {
    Claim claim = getAt(player.getLocation());
    ClaimChunk chunk = getChunkAt(player.getWorld(), player.getLocation().getBlockX() >> 4,
        player.getLocation().getBlockZ() >> 4);
    return trustMember(player, claim, chunk, name, workstationOnly);
  }

  /** Resolves a named region the player can manage, or their current region when omitted. */
  public Claim findManagedRegion(Player player, String identifier) {
    if (identifier == null || identifier.isBlank()) {
      Claim current = getAt(player.getLocation());
      return canManageMembers(player, current) ? current : null;
    }
    String query = identifier.trim();
    Claim found = null;
    for (Claim claim : store.getClaims().values()) {
      boolean inCurrentWorld = claim.getChunks().stream()
          .anyMatch(chunk -> chunk.getWorldId().equals(player.getWorld().getUID()));
      if (!inCurrentWorld || !canManageMembers(player, claim)) {
        continue;
      }
      boolean matches = matchesRegionName(claim, query);
      if (matches) {
        if (found != null) {
          return null;
        }
        found = claim;
      }
    }
    return found;
  }

  /** Resolves a region the player belongs to for leave commands. */
  public Claim findMemberRegion(Player player, String identifier) {
    if (identifier == null || identifier.isBlank()) {
      return getAt(player.getLocation());
    }
    String query = identifier.trim();
    return store.getClaims().values().stream()
        .filter(claim -> claim.getChunks().stream()
            .anyMatch(chunk -> chunk.getWorldId().equals(player.getWorld().getUID())))
        .filter(claim -> matchesRegionName(claim, query))
        .filter(claim -> claim.getMemberRole(player.getUniqueId()) != null)
        .findFirst().orElse(null);
  }

  private boolean matchesRegionName(Claim claim, String query) {
    return matchesRegionName(claim, claim.getName(), query)
        || claim.getAliases().stream().anyMatch(alias -> matchesRegionName(claim, alias, query));
  }

  private boolean matchesRegionName(Claim claim, String name, String query) {
    return name.equalsIgnoreCase(query)
        || (claim.getOwnerName() + ":" + name).equalsIgnoreCase(query);
  }

  /** Stores an enter and leave region message preference. */
  public void setEnterLeaveMode(Player player, String mode) {
    store.setEnterLeaveMode(player.getUniqueId(), mode);
    save();
    String displayMode = mode.toLowerCase(java.util.Locale.ROOT);
    de.semiclaim.PlatformText.sendRich(player, messages.isEnglish(player)
        ? "<green>Region entry messages: <white>" + displayMode + "</white>."
        : "<green>Regionsmeldungen: <white>" + displayMode + "</white>.");
    messages.success(player);
  }

  /** Grants full claim access or workstation-only access in a selected chunk. */
  public boolean trustMember(Player player, Claim claim, ClaimChunk chunk, String name,
      boolean workstationOnly) {
    if (!canManageMembers(player, claim)) {
      return fail(player, claim == null ? "no-claim" : "not-owner");
    }
    if (!claim.getChunks().contains(chunk)) {
      return fail(player, "no-claim");
    }
    OfflinePlayer target = findKnownPlayer(name);
    if (target == null) {
      return fail(player, "player-unknown");
    }
    if (target.getUniqueId().equals(claim.getOwnerId())) {
      return fail(player, "already-trusted");
    }
    String displayName = target.getName();
    if (displayName == null) {
      displayName = name.trim();
    }
    if (workstationOnly) {
      if (claim.getTrusted().contains(target.getUniqueId())) {
        return fail(player, "already-trusted");
      }
      chunk.getWorkstationTrusted().add(target.getUniqueId());
      messages.send(player, "station-trusted", displayName);
    } else {
      if (claim.getTrusted().contains(target.getUniqueId())) {
        return fail(player, "already-trusted");
      }
      claim.setMemberRole(target.getUniqueId(), MemberRole.TRUSTED);
      messages.send(player, "trusted", displayName);
    }
    worldGuard.updateClaim(claim);
    save();
    messages.success(player);
    return true;
  }

  /** Grants full access to one chunk without changing region membership. */
  public boolean trustChunkMember(Player player, Claim claim, ClaimChunk chunk, String name) {
    if (!canManageMembers(player, claim)) {
      return fail(player, claim == null ? "no-claim" : "not-owner");
    }
    if (chunk == null || !claim.getChunks().contains(chunk)) {
      return fail(player, "no-claim");
    }
    OfflinePlayer target = findKnownPlayer(name);
    if (target == null) {
      return fail(player, "player-unknown");
    }
    UUID targetId = target.getUniqueId();
    if (targetId.equals(claim.getOwnerId()) || claim.getTrusted().contains(targetId)
        || chunk.getTrusted().contains(targetId)) {
      return fail(player, "already-trusted");
    }
    chunk.getTrusted().add(targetId);
    worldGuard.updateClaim(claim);
    save();
    String displayName = target.getName() == null ? name.trim() : target.getName();
    messages.send(player, "chunk-trusted", displayName, chunkName(claim, chunk));
    messages.success(player);
    return true;
  }

  /** Removes trust from one chunk without changing region membership. */
  public boolean untrustChunkMember(Player player, Claim claim, ClaimChunk chunk, String name) {
    if (!canManageMembers(player, claim)) {
      return fail(player, claim == null ? "no-claim" : "not-owner");
    }
    if (chunk == null || !claim.getChunks().contains(chunk)) {
      return fail(player, "no-claim");
    }
    OfflinePlayer target = findKnownPlayer(name);
    if (target == null) {
      return fail(player, "player-unknown");
    }
    if (!chunk.getTrusted().remove(target.getUniqueId())) {
      return fail(player, "not-trusted");
    }
    worldGuard.updateClaim(claim);
    save();
    String displayName = target.getName() == null ? name.trim() : target.getName();
    messages.send(player, "chunk-untrusted", displayName, chunkName(claim, chunk));
    messages.success(player);
    return true;
  }

  private String chunkName(Claim claim, ClaimChunk chunk) {
    return claim.getChunkDisplayName(chunk);
  }

  /** Removes full-claim or workstation-only access from a player. */
  public boolean untrust(Player player, String name, boolean workstationOnly) {
    Claim claim = getAt(player.getLocation());
    ClaimChunk chunk = getChunkAt(player.getWorld(), player.getLocation().getBlockX() >> 4,
        player.getLocation().getBlockZ() >> 4);
    return untrust(player, claim, chunk, name, workstationOnly);
  }

  /** Removes full-claim or workstation-only access from a selected chunk. */
  public boolean untrust(Player player, Claim claim, ClaimChunk chunk, String name,
      boolean workstationOnly) {
    if (!canManageMembers(player, claim)) {
      return fail(player, claim == null ? "no-claim" : "not-owner");
    }
    if (!claim.getChunks().contains(chunk)) {
      return fail(player, "no-claim");
    }
    OfflinePlayer knownPlayer = findKnownPlayer(name);
    if (knownPlayer == null) {
      return fail(player, "player-unknown");
    }
    UUID target = knownPlayer.getUniqueId();
    MemberRole targetRole = claim.getMemberRole(target);
    if (!workstationOnly && !isOwner(player, claim)
        && (targetRole == MemberRole.CO_OWNER || targetRole == MemberRole.MANAGER
            && claim.getMemberRole(player.getUniqueId()) != MemberRole.CO_OWNER)) {
      return fail(player, "not-owner");
    }
    boolean removed = workstationOnly ? chunk.getWorkstationTrusted().remove(target)
        : claim.removeMember(target);
    if (!removed) {
      return fail(player, "not-trusted");
    }
    worldGuard.updateClaim(claim);
    save();
    String displayName = knownPlayer.getName();
    messages.send(player, "untrusted", displayName == null ? name.trim() : displayName);
    messages.success(player);
    return true;
  }

  /** Sets the current chunk as the claim's final defense point. */
  public boolean setMainChunk(Player player) {
    Claim claim = getAt(player.getLocation());
    ClaimChunk chunk = getChunkAt(player.getWorld(), player.getLocation().getBlockX() >> 4,
        player.getLocation().getBlockZ() >> 4);
    return setMainChunk(player, claim, chunk);
  }

  /** Sets a selected chunk as the claim's final defense point. */
  public boolean setMainChunk(Player player, Claim claim, ClaimChunk chunk) {
    if (!canManageClaim(player, claim)) {
      return fail(player, claim == null ? "no-claim" : "not-owner");
    }
    if (!claim.getChunks().contains(chunk)) {
      return fail(player, "no-claim");
    }
    claim.setMainChunkKey(chunk.getKey());
    claim.setMainCaptured(false);
    save();
    messages.send(player, "main-set");
    messages.success(player);
    return true;
  }

  /** Enables or disables the additional occupation protection for a claim. */
  public boolean toggleRaidProtection(Player player) {
    return toggleRaidProtection(player, getAt(player.getLocation()));
  }

  /** Enables or disables the additional occupation protection for a selected claim. */
  public boolean toggleRaidProtection(Player player, Claim claim) {
    if (!canManageClaim(player, claim)) {
      return fail(player, claim == null ? "no-claim" : "not-owner");
    }
    ClaimChunk representative = claim.getChunks().stream().findFirst().orElse(null);
    World claimWorld = representative == null ? null : Bukkit.getWorld(representative.getWorldId());
    if (claimWorld != null && claimWorld.getEnvironment() == World.Environment.NETHER) {
      return fail(player, "nether-protection");
    }
    if (claim.hasRaidProtection()) {
      claim.setRaidProtection(false);
      messages.send(player, "protection-disabled");
    } else {
      if (claim.isMainCaptured()) {
        return fail(player, "protection-captured");
      }
      int minimumChunks = plugin.getConfig().getInt("raid.protection.minimum-chunks", 24);
      if (claim.getChunks().size() < minimumChunks) {
        return fail(player, "protection-size", minimumChunks);
      }
      if (claim.getMainChunkKey() == null || claim.getMainChunkKey().isBlank()) {
        return fail(player, "main-required");
      }
      int costPerChunk = Math.max(0, plugin.getConfig().getInt(
          "raid.protection.activation-cost-per-chunk", 1));
      int minimumCost = Math.max(0, plugin.getConfig().getInt(
          "raid.protection.activation-minimum-cost", 24));
      int cost = Math.max(minimumCost, claim.getChunks().size() * costPerChunk);
      if (!removeVaultRaidResources(claim, cost)) {
        return fail(player, "vault-cost", cost,
            messages.isEnglish(player) ? "Diamonds or Netherite Ingots"
                : "Diamanten oder Netheritebarren");
      }
      claim.setRaidProtection(true);
      claim.setMainCaptured(false);
      messages.send(player, "protection-enabled");
    }
    save();
    messages.success(player);
    return true;
  }

  /** Unclaims only the player's current chunk and refunds its configured diamond cost. */
  public boolean delete(Player player) {
    Claim claim = getAt(player.getLocation());
    ClaimChunk chunk = getChunkAt(player.getWorld(), player.getLocation().getBlockX() >> 4,
        player.getLocation().getBlockZ() >> 4);
    return unclaimChunk(player, claim, chunk);
  }

  /** Unclaims the selected chunk and refunds its configured diamond cost. */
  public boolean unclaimChunk(Player player, Claim claim, ClaimChunk chunk) {
    if (!isOwner(player, claim)) {
      return fail(player, claim == null ? "no-claim" : "not-owner");
    }
    if (!claim.getChunks().contains(chunk)) {
      return fail(player, "no-claim");
    }
    if (!worldGuard.removeChunk(claim, chunk)) {
      return fail(player, "unclaim-failed");
    }
    finishChunkRemoval(player, claim, chunk);
    save();
    messages.send(player, "unclaimed", chunk.getWorldName(), chunk.getX(), chunk.getZ(),
        chunkCost());
    messages.success(player);
    return true;
  }

  private void finishChunkRemoval(Player player, Claim claim, ClaimChunk chunk) {
    claim.getChunks().remove(chunk);
    chunks.remove(key(chunk.getWorldId(), chunk.getX(), chunk.getZ()));
    for (ClaimArea area : new ArrayList<>(claim.getAreas().values())) {
      area.getChunkKeys().remove(chunk.getKey());
      if (area.getChunkKeys().isEmpty()) {
        claim.getAreas().remove(areaKey(area.getName()));
      }
    }
    refundDiamonds(player, chunkCost());
    if (claim.getChunks().isEmpty()) {
      store.getClaims().remove(claim.getId());
      returnVaultTo(player, claim);
    } else {
      if (chunk.getKey().equals(claim.getMainChunkKey())) {
        claim.setMainChunkKey(claim.getChunks().getFirst().getKey());
        claim.setMainCaptured(false);
      }
      int minimumChunks = plugin.getConfig().getInt("raid.protection.minimum-chunks", 24);
      if (claim.hasRaidProtection() && claim.getChunks().size() < minimumChunks) {
        claim.setRaidProtection(false);
        claim.setMainCaptured(false);
      }
    }
  }

  /** Deletes every chunk in the claim at the player's position. */
  public boolean deleteAll(Player player) {
    Claim claim = getAt(player.getLocation());
    if (!isOwner(player, claim)) {
      return fail(player, claim == null ? "no-claim" : "not-owner");
    }
    final int chunkCount = claim.getChunks().size();
    worldGuard.removeClaim(claim);
    for (ClaimChunk chunk : claim.getChunks()) {
      chunks.remove(key(chunk.getWorldId(), chunk.getX(), chunk.getZ()));
    }
    store.getClaims().remove(claim.getId());
    refundDiamonds(player, chunkCost() * chunkCount);
    returnVaultTo(player, claim);
    save();
    messages.send(player, "deleted-all", chunkCount, chunkCost() * chunkCount);
    messages.success(player);
    return true;
  }

  private void returnVaultTo(Player player, Claim claim) {
    for (ItemStack item : claim.getVault()) {
      if (item != null) {
        player.getInventory().addItem(item.clone()).values().forEach(leftover ->
            player.getWorld().dropItemNaturally(player.getLocation(), leftover));
      }
    }
  }

  /** Returns whether the player owns the supplied claim. */
  public boolean isOwner(Player player, Claim claim) {
    return claim != null && claim.getOwnerId().equals(player.getUniqueId());
  }

  /** Requests transfer of the entire claim currently containing the player. */
  public boolean transferOwnership(Player player, String targetName) {
    return transferOwnership(player, getAt(player.getLocation()), targetName);
  }

  /** Requests transfer of all chunks in one claim to an online player. */
  public boolean transferOwnership(Player player, Claim claim, String targetName) {
    if (!isOwner(player, claim)) {
      return fail(player, claim == null ? "no-claim" : "not-owner");
    }
    if (claimBeingRaided.test(claim)) {
      return fail(player, "transfer-raid");
    }
    OfflinePlayer newOwner = findKnownPlayer(targetName);
    if (newOwner == null) {
      return fail(player, "player-unknown");
    }
    UUID newOwnerId = newOwner.getUniqueId();
    if (newOwnerId.equals(player.getUniqueId())) {
      return fail(player, "transfer-self");
    }
    Player recipient = Bukkit.getPlayer(newOwnerId);
    if (recipient == null) {
      return fail(player, "transfer-online");
    }
    if (!hasTransferCapacity(newOwnerId, claim)) {
      return fail(player, "transfer-limit");
    }

    PendingTransfer request = new PendingTransfer(claim.getId(), player.getUniqueId(),
        System.currentTimeMillis() + Duration.ofSeconds(60).toMillis());
    pendingTransfers.put(newOwnerId, request);
    messages.send(player, "transfer-request-sent", claim.getName(), recipient.getName());
    messages.send(recipient, "transfer-request-received", player.getName(), claim.getName());
    messages.success(player);
    messages.success(recipient);
    return true;
  }

  /** Accepts the current player's pending claim transfer request. */
  public boolean acceptTransfer(Player recipient) {
    PendingTransfer request = pendingTransfers.remove(recipient.getUniqueId());
    if (request == null) {
      return fail(recipient, "transfer-no-request");
    }
    if (request.expiresAtMillis() < System.currentTimeMillis()) {
      notifyTransferRequester(request, "transfer-expired");
      return fail(recipient, "transfer-expired");
    }
    Claim claim = getById(request.claimId());
    Player requester = Bukkit.getPlayer(request.ownerId());
    if (claim == null || requester == null || !claim.getOwnerId().equals(request.ownerId())) {
      return fail(recipient, "transfer-expired");
    }
    if (claimBeingRaided.test(claim)) {
      return fail(recipient, "transfer-raid");
    }
    if (!hasTransferCapacity(recipient.getUniqueId(), claim)) {
      return fail(recipient, "transfer-limit");
    }
    return completeTransfer(requester, recipient, claim);
  }

  /** Declines the current player's pending claim transfer request. */
  public boolean denyTransfer(Player recipient) {
    PendingTransfer request = pendingTransfers.remove(recipient.getUniqueId());
    if (request == null) {
      return fail(recipient, "transfer-no-request");
    }
    notifyTransferRequester(request, "transfer-denied");
    messages.send(recipient, "transfer-denied-self");
    messages.success(recipient);
    return true;
  }

  private boolean completeTransfer(Player requester, Player recipient, Claim claim) {
    UUID newOwnerId = recipient.getUniqueId();

    final UUID oldOwnerId = claim.getOwnerId();
    final String oldOwnerName = claim.getOwnerName();
    final long oldLastOnline = claim.getLastOwnerOnline();
    final MemberRole newOwnerRole = claim.getMemberRole(newOwnerId);
    final MemberRole previousOwnerRole = claim.getMemberRole(oldOwnerId);
    final boolean wasFullyTrusted = claim.removeMember(newOwnerId);
    final boolean oldOwnerWasTrusted = claim.removeMember(oldOwnerId);
    List<ClaimChunk> workstationTrustedChunks = new ArrayList<>();
    for (ClaimChunk chunk : claim.getChunks()) {
      if (chunk.getWorkstationTrusted().remove(newOwnerId)) {
        workstationTrustedChunks.add(chunk);
      }
    }
    List<ClaimChunk> oldOwnerWorkstationChunks = new ArrayList<>();
    for (ClaimChunk chunk : claim.getChunks()) {
      if (chunk.getWorkstationTrusted().remove(oldOwnerId)) {
        oldOwnerWorkstationChunks.add(chunk);
      }
    }
    String newOwnerName = recipient.getName();
    claim.setOwner(newOwnerId, newOwnerName);
    claim.setLastOwnerOnline(System.currentTimeMillis());
    if (!worldGuard.updateClaim(claim)) {
      claim.setOwner(oldOwnerId, oldOwnerName);
      claim.setLastOwnerOnline(oldLastOnline);
      if (wasFullyTrusted) {
        claim.setMemberRole(newOwnerId, newOwnerRole);
      }
      if (oldOwnerWasTrusted) {
        claim.setMemberRole(oldOwnerId, previousOwnerRole);
      }
      for (ClaimChunk chunk : workstationTrustedChunks) {
        chunk.getWorkstationTrusted().add(newOwnerId);
      }
      for (ClaimChunk chunk : oldOwnerWorkstationChunks) {
        chunk.getWorkstationTrusted().add(oldOwnerId);
      }
      worldGuard.updateClaim(claim);
      return fail(requester, "transfer-failed");
    }

    save();
    messages.send(requester, "transfer-success", claim.getName(), newOwnerName);
    messages.success(requester);
    messages.send(recipient, "transfer-received", claim.getName(), oldOwnerName);
    messages.success(recipient);
    return true;
  }

  private boolean hasTransferCapacity(UUID ownerId, Claim claim) {
    Map<UUID, Integer> chunksByWorld = new HashMap<>();
    for (ClaimChunk chunk : claim.getChunks()) {
      chunksByWorld.merge(chunk.getWorldId(), 1, Integer::sum);
    }
    int chunkLimit = getMaximumChunksPerWorld();
    int regionLimit = getMaximumRegionsPerWorld();
    for (Map.Entry<UUID, Integer> entry : chunksByWorld.entrySet()) {
      World world = Bukkit.getWorld(entry.getKey());
      if (world == null) {
        return false;
      }
      if (chunkLimit > 0 && countOwnedChunks(ownerId, world) + entry.getValue() > chunkLimit) {
        return false;
      }
      if (regionLimit > 0 && countOwnedRegions(ownerId, world) >= regionLimit) {
        return false;
      }
    }
    return true;
  }

  private void notifyTransferRequester(PendingTransfer request, String messageKey) {
    Player requester = Bukkit.getPlayer(request.ownerId());
    if (requester != null) {
      messages.send(requester, messageKey);
      messages.failure(requester);
    }
  }

  private OfflinePlayer findKnownPlayer(String rawName) {
    if (rawName == null || rawName.isBlank()) {
      return null;
    }
    String name = rawName.trim();
    Player online = Bukkit.getPlayerExact(name);
    if (online != null) {
      return online;
    }
    OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
    if (cached != null && cached.hasPlayedBefore()) {
      return cached;
    }
    for (OfflinePlayer known : Bukkit.getOfflinePlayers()) {
      String knownName = known.getName();
      if (knownName != null && knownName.equalsIgnoreCase(name)) {
        return known;
      }
    }
    return null;
  }

  /** Finds a claim by its persistent identifier. */
  public Claim getById(UUID id) {
    return store.getClaims().get(id);
  }

  /** Refreshes inactivity timers for claims where a member of the claim group is online. */
  public void updateOwnerOnline(UUID playerId, long timestamp) {
    boolean changed = false;
    for (Claim claim : store.getClaims().values()) {
      if (claim.getOwnerId().equals(playerId) || claim.getTrusted().contains(playerId)) {
        claim.setLastOwnerOnline(timestamp);
        changed = true;
      }
    }
    if (changed) {
      save();
    }
  }

  /** Removes claims whose owners have been offline longer than the configured decay period. */
  public void purgeDecayedClaims() {
    if (!plugin.getConfig().getBoolean("claim.decay-enabled", true)) {
      return;
    }
    long decayDays = plugin.getConfig().getLong("claim.decay-days", 22);
    long decayMillis = Duration.ofDays(decayDays).toMillis();
    long now = System.currentTimeMillis();
    Set<UUID> onlinePlayers = new HashSet<>();
    for (Player player : Bukkit.getOnlinePlayers()) {
      onlinePlayers.add(player.getUniqueId());
    }
    List<Claim> expired = new ArrayList<>();
    boolean activityUpdated = false;
    for (Claim claim : store.getClaims().values()) {
      boolean groupOnline = onlinePlayers.contains(claim.getOwnerId());
      if (!groupOnline) {
        for (UUID trustedPlayer : claim.getTrusted()) {
          if (onlinePlayers.contains(trustedPlayer)) {
            groupOnline = true;
            break;
          }
        }
      }
      if (groupOnline) {
        if (claim.getLastOwnerOnline() != now) {
          claim.setLastOwnerOnline(now);
          activityUpdated = true;
        }
      } else if (now - claim.getLastOwnerOnline() >= decayMillis) {
        expired.add(claim);
      }
    }
    worldGuard.removeClaims(expired);
    for (Claim claim : expired) {
      for (ClaimChunk chunk : claim.getChunks()) {
        chunks.remove(key(chunk.getWorldId(), chunk.getX(), chunk.getZ()));
      }
      store.getClaims().remove(claim.getId());
      Player owner = Bukkit.getPlayer(claim.getOwnerId());
      if (owner != null) {
        messages.send(owner, "decayed", claim.getName());
      }
    }
    if (!expired.isEmpty() || activityUpdated) {
      save();
    }
  }

  /** Transfers and clears a claim's Region Vault contents. */
  public void awardVaultTo(Player player, Claim claim) {
    transferVaultContents(player, claim);
    save();
  }

  /** Splits a captured vault between online raiders in proportion to their raid contributions. */
  public void awardVaultByContribution(Claim claim, Map<UUID, Long> contributions,
      Player fallbackAttacker) {
    Map<UUID, Long> eligible = new LinkedHashMap<>();
    for (Map.Entry<UUID, Long> entry : contributions.entrySet()) {
      if (entry.getValue() != null && entry.getValue() > 0
          && Bukkit.getPlayer(entry.getKey()) != null) {
        eligible.put(entry.getKey(), entry.getValue());
      }
    }
    if (eligible.isEmpty()) {
      eligible.put(fallbackAttacker.getUniqueId(), 1L);
    }
    long totalWeight = eligible.values().stream().mapToLong(Long::longValue).sum();
    for (int slot = 0; slot < claim.getVault().length; slot++) {
      ItemStack stored = claim.getVault()[slot];
      if (stored == null) {
        continue;
      }
      Map<UUID, Integer> amounts = new LinkedHashMap<>();
      List<ShareRemainder> remainders = new ArrayList<>();
      int allocated = 0;
      for (Map.Entry<UUID, Long> entry : eligible.entrySet()) {
        double exact = stored.getAmount() * (double) entry.getValue() / totalWeight;
        int whole = (int) Math.floor(exact);
        amounts.put(entry.getKey(), whole);
        allocated += whole;
        remainders.add(new ShareRemainder(entry.getKey(), exact - whole));
      }
      remainders.sort(Comparator.comparingDouble(ShareRemainder::fraction).reversed());
      for (int index = 0; index < stored.getAmount() - allocated; index++) {
        UUID recipient = remainders.get(index).playerId();
        amounts.computeIfPresent(recipient, (id, amount) -> amount + 1);
      }
      for (Map.Entry<UUID, Integer> share : amounts.entrySet()) {
        if (share.getValue() <= 0) {
          continue;
        }
        Player recipient = Bukkit.getPlayer(share.getKey());
        if (recipient == null) {
          continue;
        }
        ItemStack reward = stored.clone();
        reward.setAmount(share.getValue());
        recipient.getInventory().addItem(reward).values().forEach(leftover ->
            recipient.getWorld().dropItemNaturally(recipient.getLocation(), leftover));
      }
      claim.getVault()[slot] = null;
    }
    store.saveWithRetry();
  }

  private void transferVaultContents(Player player, Claim claim) {
    for (int index = 0; index < claim.getVault().length; index++) {
      ItemStack item = claim.getVault()[index];
      if (item != null) {
        player.getInventory().addItem(item.clone()).values().forEach(leftover ->
            player.getWorld().dropItemNaturally(player.getLocation(), leftover));
        claim.getVault()[index] = null;
      }
    }
  }

  /** Returns the claim or trusted-only chunk name visible to a player. */
  public String displayName(Player player, Claim claim, ClaimChunk chunk) {
    if (claim == null) {
      return "";
    }
    if (isOwnerOrTrusted(claim, player.getUniqueId())
        || hasChunkOnlyAccess(claim, chunk, player.getUniqueId())
        || (chunk != null && chunk.getWorkstationTrusted().contains(player.getUniqueId()))) {
      return chunk == null ? claim.getName() : claim.getChunkDisplayName(chunk);
    }
    return claim.getName();
  }

  /** Persists all claim and player data. */
  public void save() {
    store.save();
  }

  /** Stores a player's preference for noisy-claim raid warnings. */
  public void setClaimWarningsEnabled(UUID playerId, boolean enabled) {
    store.setClaimWarningsEnabled(playerId, enabled);
  }

  /** Returns whether a player opted in to private claim-border particles. */
  public boolean isClaimBorderEnabled(UUID playerId) {
    return store.isClaimBorderEnabled(playerId);
  }

  /** Saves a player's private claim-border particle preference. */
  public void setClaimBorderEnabled(UUID playerId, boolean enabled) {
    store.setClaimBorderEnabled(playerId, enabled);
    save();
  }

  /** Saves a player's German or English interface preference. */
  public void setLanguage(UUID playerId, String language) {
    store.setLanguage(playerId, language);
    save();
  }

  /** Resets the player's language to the language sent by their Minecraft client. */
  public void useClientLanguage(UUID playerId) {
    store.clearLanguage(playerId);
    save();
  }

  private List<Claim> adjacentOwnedClaims(UUID playerId, World world, int x, int z) {
    List<Claim> adjacent = new ArrayList<>();
    for (Claim claim : store.getClaims().values()) {
      if (!claim.getOwnerId().equals(playerId)
          && claim.getMemberRole(playerId) != MemberRole.CO_OWNER) {
        continue;
      }
      if (claim.getChunks().stream().anyMatch(chunk -> chunk.getWorldId().equals(world.getUID())
          && touches(chunk, x, z))) {
        adjacent.add(claim);
      }
    }
    adjacent.sort(Comparator.comparing(claim -> !claim.getOwnerId().equals(playerId)));
    return adjacent;
  }

  private List<Claim> connectedRegionRecords(Claim root, World world, int newX, int newZ) {
    UUID worldId = world.getUID();
    List<Claim> candidates = store.getClaims().values().stream()
        .filter(claim -> claim.getOwnerId().equals(root.getOwnerId()))
        .filter(claim -> !claim.getChunks().isEmpty())
        .filter(claim -> claim.getChunks().stream()
            .allMatch(chunk -> chunk.getWorldId().equals(worldId)))
        .toList();
    Set<Claim> connected = new LinkedHashSet<>();
    connected.add(root);
    boolean changed;
    do {
      changed = false;
      for (Claim candidate : candidates) {
        if (connected.contains(candidate)
            || !touchesConnected(candidate, connected, worldId, newX, newZ)) {
          continue;
        }
        connected.add(candidate);
        changed = true;
      }
    } while (changed);
    connected.remove(root);
    return List.copyOf(connected);
  }

  private boolean touchesConnected(Claim candidate, Set<Claim> connected, UUID worldId,
      int newX, int newZ) {
    for (ClaimChunk candidateChunk : candidate.getChunks()) {
      if (touches(candidateChunk, newX, newZ)) {
        return true;
      }
      for (Claim existing : connected) {
        for (ClaimChunk existingChunk : existing.getChunks()) {
          if (existingChunk.getWorldId().equals(worldId)
              && touches(candidateChunk, existingChunk.getX(), existingChunk.getZ())) {
            return true;
          }
        }
      }
    }
    return false;
  }

  private boolean touches(ClaimChunk chunk, int x, int z) {
    return Math.abs(chunk.getX() - x) + Math.abs(chunk.getZ() - z) == 1;
  }

  private ItemStack[] mergeVaultContents(Claim target, List<Claim> sources) {
    ItemStack[] merged = new ItemStack[target.getVault().length];
    for (ItemStack item : target.getVault()) {
      if (item != null && !addVaultItem(merged, item)) {
        return null;
      }
    }
    for (Claim source : sources) {
      for (ItemStack item : source.getVault()) {
        if (item != null && !addVaultItem(merged, item)) {
          return null;
        }
      }
    }
    return merged;
  }

  private boolean addVaultItem(ItemStack[] inventory, ItemStack item) {
    ItemStack remaining = item.clone();
    for (ItemStack slot : inventory) {
      if (slot == null || !slot.isSimilar(remaining)) {
        continue;
      }
      int moved = Math.min(remaining.getAmount(), slot.getMaxStackSize() - slot.getAmount());
      slot.setAmount(slot.getAmount() + moved);
      remaining.setAmount(remaining.getAmount() - moved);
      if (remaining.getAmount() == 0) {
        return true;
      }
    }
    for (int slotIndex = 0; slotIndex < inventory.length && remaining.getAmount() > 0;
        slotIndex++) {
      if (inventory[slotIndex] != null) {
        continue;
      }
      int moved = Math.min(remaining.getAmount(), remaining.getMaxStackSize());
      inventory[slotIndex] = remaining.clone();
      inventory[slotIndex].setAmount(moved);
      remaining.setAmount(remaining.getAmount() - moved);
    }
    return remaining.getAmount() == 0;
  }

  private void mergeClaimData(Claim target, Claim source, ItemStack[] mergedVault) {
    boolean useSourceMain = (target.getMainChunkKey() == null || target.getMainChunkKey().isBlank())
        || (!target.hasRaidProtection() && source.hasRaidProtection());
    if (useSourceMain && source.getMainChunkKey() != null
        && !source.getMainChunkKey().isBlank()) {
      target.setMainChunkKey(source.getMainChunkKey());
    }
    target.setRaidProtection(target.hasRaidProtection() || source.hasRaidProtection());
    target.setMainCaptured(false);
    target.setLastOwnerOnline(Math.max(target.getLastOwnerOnline(), source.getLastOwnerOnline()));
    if (!source.getName().equalsIgnoreCase(target.getName())) {
      target.getAliases().add(source.getName());
    }
    target.getAliases().addAll(source.getAliases());
    target.getAliases().removeIf(alias -> alias.equalsIgnoreCase(target.getName()));

    for (UUID member : source.getTrusted()) {
      MemberRole existingRole = target.getMemberRole(member);
      MemberRole sourceRole = source.getMemberRole(member);
      target.setMemberRole(member, higherRole(existingRole, sourceRole));
    }
    for (ClaimArea sourceArea : source.getAreas().values()) {
      String name = sourceArea.getName();
      int suffix = 2;
      while (target.getArea(name) != null) {
        name = sourceArea.getName() + " (" + suffix++ + ")";
      }
      ClaimArea mergedArea = new ClaimArea(name);
      mergedArea.getChunkKeys().addAll(sourceArea.getChunkKeys());
      mergedArea.getTrusted().addAll(sourceArea.getTrusted());
      target.getAreas().put(areaKey(name), mergedArea);
    }
    target.getChunks().addAll(source.getChunks());
    System.arraycopy(mergedVault, 0, target.getVault(), 0, mergedVault.length);
  }

  private MemberRole higherRole(MemberRole first, MemberRole second) {
    if (first == null) {
      return second == null ? MemberRole.TRUSTED : second;
    }
    if (second == null) {
      return first;
    }
    return first.ordinal() >= second.ordinal() ? first : second;
  }

  private boolean isFarEnoughFromOtherOwners(UUID owner, World world, int x, int z) {
    int gap = plugin.getConfig().getInt("claim.minimum-gap-chunks", 3);
    if (gap < 0) {
      return true;
    }
    UUID worldId = world.getUID();
    long side = 2L * gap + 1;
    if (side > chunks.size() / side) {
      for (LocatedChunk located : chunks.values()) {
        Claim claim = located.claim();
        ClaimChunk chunk = located.chunk();
        if (!claim.getOwnerId().equals(owner) && chunk.getWorldId().equals(worldId)
            && Math.max(Math.abs(chunk.getX() - x), Math.abs(chunk.getZ() - z)) <= gap) {
          return false;
        }
      }
      return true;
    }
    for (int offsetX = -gap; offsetX <= gap; offsetX++) {
      for (int offsetZ = -gap; offsetZ <= gap; offsetZ++) {
        LocatedChunk nearby = chunks.get(key(worldId, x + offsetX, z + offsetZ));
        if (nearby != null && !nearby.claim().getOwnerId().equals(owner)) {
          return false;
        }
      }
    }
    return true;
  }

  private int[] findNearestAvailable(UUID owner, World world, int startX, int startZ) {
    return ClaimSearch.nearest(startX, startZ, (x, z) -> getAt(world, x, z) == null
        && isFarEnoughFromOtherOwners(owner, world, x, z)
        && worldGuard.isChunkAvailable(world, x, z));
  }

  private boolean chargeDiamonds(Player player, int amount) {
    if (player.getInventory().all(Material.DIAMOND).values().stream()
        .mapToInt(ItemStack::getAmount).sum() < amount) {
      return false;
    }
    int remaining = amount;
    for (int slot = 0; slot < player.getInventory().getSize() && remaining > 0; slot++) {
      ItemStack item = player.getInventory().getItem(slot);
      if (item == null || item.getType() != Material.DIAMOND) {
        continue;
      }
      int taken = Math.min(remaining, item.getAmount());
      item.setAmount(item.getAmount() - taken);
      if (item.getAmount() <= 0) {
        player.getInventory().setItem(slot, null);
      }
      remaining -= taken;
    }
    return true;
  }

  private boolean removeFromVault(Claim claim, Material material, int amount) {
    int available = 0;
    for (ItemStack item : claim.getVault()) {
      if (item != null && item.getType() == material) {
        available += item.getAmount();
      }
    }
    if (available < amount) {
      return false;
    }
    int remaining = amount;
    for (int slot = 0; slot < claim.getVault().length && remaining > 0; slot++) {
      ItemStack item = claim.getVault()[slot];
      if (item == null || item.getType() != material) {
        continue;
      }
      int taken = Math.min(remaining, item.getAmount());
      item.setAmount(item.getAmount() - taken);
      if (item.getAmount() <= 0) {
        claim.getVault()[slot] = null;
      }
      remaining -= taken;
    }
    return true;
  }

  private boolean removeVaultRaidResources(Claim claim, int amount) {
    int diamonds = countInVault(claim, Material.DIAMOND);
    int netherite = countInVault(claim, Material.NETHERITE_INGOT);
    if ((long) diamonds + netherite < amount) {
      return false;
    }
    int diamondsToUse = Math.min(diamonds, amount);
    int netheriteToUse = amount - diamondsToUse;
    return removeFromVault(claim, Material.DIAMOND, diamondsToUse)
        && removeFromVault(claim, Material.NETHERITE_INGOT, netheriteToUse);
  }

  private int countInVault(Claim claim, Material material) {
    int count = 0;
    for (ItemStack item : claim.getVault()) {
      if (item != null && item.getType() == material) {
        count += item.getAmount();
      }
    }
    return count;
  }

  private int countOwnedChunks(UUID ownerId, World world) {
    int count = 0;
    UUID worldId = world.getUID();
    for (Claim claim : store.getClaims().values()) {
      if (!claim.getOwnerId().equals(ownerId)) {
        continue;
      }
      for (ClaimChunk chunk : claim.getChunks()) {
        if (chunk.getWorldId().equals(worldId)) {
          count++;
        }
      }
    }
    return count;
  }

  private int countOwnedRegions(UUID ownerId, World world) {
    int count = 0;
    UUID worldId = world.getUID();
    for (Claim claim : store.getClaims().values()) {
      if (claim.getOwnerId().equals(ownerId)
          && claim.getChunks().stream().anyMatch(chunk -> chunk.getWorldId().equals(worldId))) {
        count++;
      }
    }
    return count;
  }

  private String nextRegionName(UUID ownerId, World world) {
    Set<String> usedNames = new HashSet<>();
    UUID worldId = world.getUID();
    for (Claim claim : store.getClaims().values()) {
      if (claim.getOwnerId().equals(ownerId)
          && claim.getChunks().stream().anyMatch(chunk -> chunk.getWorldId().equals(worldId))) {
        usedNames.add(claim.getName().toLowerCase(java.util.Locale.ROOT));
      }
    }
    int number = 1;
    while (usedNames.contains(("Region" + number).toLowerCase(java.util.Locale.ROOT))) {
      number++;
    }
    return "Region" + number;
  }

  private int chunkCost() {
    return Math.max(0, plugin.getConfig().getInt("claim.cost-diamonds", 4));
  }

  private void refundDiamonds(Player player, int amount) {
    int remaining = Math.max(0, amount);
    while (remaining > 0) {
      int stackSize = Math.min(remaining, Material.DIAMOND.getMaxStackSize());
      player.getInventory().addItem(new ItemStack(Material.DIAMOND, stackSize)).values()
          .forEach(leftover -> player.getWorld().dropItemNaturally(player.getLocation(), leftover));
      remaining -= stackSize;
    }
  }

  private String cleanName(String name) {
    String safe = name.replaceAll("[<>]", "").trim();
    if (safe.isEmpty()) {
      return "Claim";
    }
    return safe.substring(0, Math.min(32, safe.length()));
  }

  private boolean isClaimWorld(World world) {
    return world.getEnvironment() == World.Environment.NORMAL
        || world.getEnvironment() == World.Environment.NETHER;
  }

  private boolean fail(Player player, String key, Object... values) {
    messages.send(player, key, values);
    messages.failure(player);
    return false;
  }

  private ChunkKey key(UUID worldId, int x, int z) {
    return new ChunkKey(worldId, x, z);
  }

  private record ChunkKey(UUID worldId, int x, int z) {}

  private record LocatedChunk(Claim claim, ClaimChunk chunk) {}

  private record PendingTransfer(UUID claimId, UUID ownerId, long expiresAtMillis) {}

  private record PendingUnclaim(String scope, List<UUID> claimIds, UUID worldId, int chunkX,
      int chunkZ, long expiresAtMillis) {}

  private record ShareRemainder(UUID playerId, double fraction) {}
}
