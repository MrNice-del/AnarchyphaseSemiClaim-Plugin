package de.semiclaim.protection;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.domains.DefaultDomain;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.GlobalProtectedRegion;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import de.semiclaim.model.Claim;
import de.semiclaim.model.ClaimChunk;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.World;

/** Mirrors SemiClaim chunks to WorldGuard so its normal protection API recognizes them. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The logger is a shared service owned by the plugin.")
public final class WorldGuardService {

  private static final String PREFIX = "semiclaim_";

  private final Logger logger;

  private final Map<UUID, RaidRegionAccess> raidAccessByPlayer = new HashMap<>();

  private final Map<RaidRegionKey, StateFlag.State> raidBlockBreakOriginals = new HashMap<>();

  /** Creates the WorldGuard bridge. */
  public WorldGuardService(Logger logger) {
    this.logger = logger;
  }

  /** Returns whether a chunk overlaps a non-SemiClaim WorldGuard region. */
  public boolean isChunkAvailable(World world, int chunkX, int chunkZ) {
    RegionManager manager = getManager(world);
    if (manager == null) {
      return false;
    }
    int minX = chunkX << 4;
    int minZ = chunkZ << 4;
    ProtectedCuboidRegion candidate = new ProtectedCuboidRegion("semiclaim_probe",
        BlockVector3.at(minX, world.getMinHeight(), minZ),
        BlockVector3.at(minX + 15, world.getMaxHeight() - 1, minZ + 15));
    for (ProtectedRegion region : manager.getApplicableRegions(candidate)) {
      if (!(region instanceof GlobalProtectedRegion) && !isSemiClaimRegion(region)) {
        return false;
      }
    }
    return true;
  }

  /** Adds one owned cuboid to the world's WorldGuard region manager. */
  public boolean addChunk(Claim claim, ClaimChunk chunk, World world) {
    RegionManager manager = getManager(world);
    if (manager == null || !isChunkAvailable(world, chunk.getX(), chunk.getZ())) {
      return false;
    }
    final String id = regionId(claim, chunk);
    ProtectedCuboidRegion region = createRegion(claim, chunk, world);
    region.setOwners(ownerDomain(claim));
    region.setMembers(memberDomain(claim, chunk));
    manager.addRegion(region);
    if (save(manager, "region " + id)) {
      return true;
    }
    manager.removeRegion(id);
    save(manager, "region " + id + " rollback");
    return false;
  }

  /** Refreshes all owner and member domains for a claim. */
  public boolean updateClaim(Claim claim) {
    return updateClaims(List.of(claim));
  }

  /** Refreshes all claims and saves each affected world's regions once. */
  public boolean updateClaims(Iterable<Claim> claims) {
    boolean saved = true;
    Map<UUID, RegionManager> dirtyManagers = new LinkedHashMap<>();
    Map<UUID, String> dirtyContexts = new LinkedHashMap<>();
    Map<UUID, List<String>> addedRegions = new LinkedHashMap<>();
    for (Claim claim : claims) {
      for (ClaimChunk chunk : claim.getChunks()) {
        World world = org.bukkit.Bukkit.getWorld(chunk.getWorldId());
        RegionManager manager = world == null ? null : getManager(world);
        if (manager == null) {
          saved = false;
          continue;
        }
        String id = regionId(claim, chunk);
        UUID worldId = world.getUID();
        ProtectedRegion region = manager.getRegion(id);
        if (region == null) {
          if (!isChunkAvailable(world, chunk.getX(), chunk.getZ())) {
            saved = false;
            continue;
          }
          region = createRegion(claim, chunk, world);
          manager.addRegion(region);
          addedRegions.computeIfAbsent(worldId, ignored -> new ArrayList<>()).add(id);
        }
        applyManagedFlags(region);
        region.setOwners(ownerDomain(claim));
        region.setMembers(memberDomainWithRaiders(claim, chunk));
        dirtyManagers.putIfAbsent(worldId, manager);
        dirtyContexts.putIfAbsent(worldId, id);
      }
    }
    for (Map.Entry<UUID, RegionManager> entry : dirtyManagers.entrySet()) {
      UUID worldId = entry.getKey();
      RegionManager manager = entry.getValue();
      if (!save(manager, "claim regions (including " + dirtyContexts.get(worldId) + ")")) {
        saved = false;
        for (String id : addedRegions.getOrDefault(worldId, List.of())) {
          manager.removeRegion(id);
        }
        if (addedRegions.containsKey(worldId)) {
          save(manager, "rollback of claim regions (including " + dirtyContexts.get(worldId)
              + ")");
        }
      }
    }
    return saved;
  }

  /** Adds a chunk and rekeys connected same-owner regions as one WorldGuard save operation. */
  public boolean addAndMergeChunk(Claim target, ClaimChunk newChunk, World newWorld,
      List<Claim> sources) {
    RegionManager newManager = getManager(newWorld);
    if (newManager == null || !isChunkAvailable(newWorld, newChunk.getX(), newChunk.getZ())) {
      return false;
    }
    final List<RegionReplacement> replacements = new ArrayList<>();
    final Map<UUID, RegionManager> managers = new LinkedHashMap<>();
    String newChunkId = regionId(target, newChunk);
    if (newManager.getRegion(newChunkId) != null) {
      return false;
    }
    ProtectedCuboidRegion newChunkRegion = createRegion(target, newChunk, newWorld);
    newChunkRegion.setOwners(ownerDomain(target));
    newChunkRegion.setMembers(mergedMemberDomain(target, sources, newChunk));
    replacements.add(new RegionReplacement(newManager, newChunkId, newChunkRegion, null));
    managers.put(newWorld.getUID(), newManager);
    for (Claim source : sources) {
      if (!target.getOwnerId().equals(source.getOwnerId())) {
        return false;
      }
      for (ClaimChunk chunk : source.getChunks()) {
        World world = org.bukkit.Bukkit.getWorld(chunk.getWorldId());
        RegionManager manager = world == null ? null : getManager(world);
        if (manager == null) {
          return false;
        }
        String oldId = regionId(source, chunk);
        String newId = regionId(target, chunk);
        if (manager.getRegion(newId) != null) {
          return false;
        }
        ProtectedRegion oldRegion = manager.getRegion(oldId);
        ProtectedCuboidRegion newRegion = createRegion(target, chunk, world);
        if (oldRegion != null) {
          newRegion.copyFrom(oldRegion);
        }
        newRegion.setOwners(ownerDomain(target));
        newRegion.setMembers(mergedMemberDomain(target, sources, chunk));
        replacements.add(new RegionReplacement(manager, oldId, newRegion, oldRegion));
        managers.putIfAbsent(world.getUID(), manager);
      }
    }

    for (RegionReplacement replacement : replacements) {
      if (replacement.oldRegion() != null) {
        replacement.manager().removeRegion(replacement.oldId());
      }
      replacement.manager().addRegion(replacement.newRegion());
    }
    boolean saved = true;
    for (Map.Entry<UUID, RegionManager> entry : managers.entrySet()) {
      if (!save(entry.getValue(), "merged claim regions in " + entry.getKey())) {
        saved = false;
      }
    }
    if (saved) {
      return true;
    }

    for (RegionReplacement replacement : replacements) {
      replacement.manager().removeRegion(replacement.newRegion().getId());
      if (replacement.oldRegion() != null) {
        replacement.manager().addRegion(replacement.oldRegion());
      }
    }
    for (RegionManager manager : managers.values()) {
      save(manager, "merged claim rollback");
    }
    return false;
  }

  /** Gives one active raider WorldGuard member access to their current claim chunk. */
  public void setRaidModeAccess(UUID playerId, Claim claim, ClaimChunk chunk) {
    if (claim == null || chunk == null) {
      clearRaidModeAccess(playerId);
      return;
    }
    World world = org.bukkit.Bukkit.getWorld(chunk.getWorldId());
    RegionManager manager = world == null ? null : getManager(world);
    String id = regionId(claim, chunk);
    ProtectedRegion region = manager == null ? null : manager.getRegion(id);
    if (region == null) {
      clearRaidModeAccess(playerId);
      return;
    }
    RaidRegionAccess current = raidAccessByPlayer.get(playerId);
    RaidRegionKey regionKey = new RaidRegionKey(chunk.getWorldId(), id);
    if (current != null && sameRegion(current, claim, chunk)) {
      allowRaidBlockBreak(regionKey, region);
      return;
    }
    clearRaidModeAccess(playerId);
    raidAccessByPlayer.put(playerId, new RaidRegionAccess(chunk.getWorldId(), claim, chunk));
    region.setMembers(memberDomainWithRaiders(claim, chunk));
    allowRaidBlockBreak(regionKey, region);
  }

  /** Removes one player's temporary WorldGuard member access. */
  public void clearRaidModeAccess(UUID playerId) {
    RaidRegionAccess previous = raidAccessByPlayer.remove(playerId);
    if (previous != null) {
      applyRaidMembers(previous);
      restoreRaidBlockBreakIfUnused(previous);
    }
  }

  /** Removes all temporary WorldGuard member access before a raid ends or the plugin disables. */
  public void clearRaidModeAccess() {
    for (UUID playerId : Set.copyOf(raidAccessByPlayer.keySet())) {
      clearRaidModeAccess(playerId);
    }
    for (RaidRegionKey key : Set.copyOf(raidBlockBreakOriginals.keySet())) {
      restoreRaidBlockBreakOverride(key);
    }
  }

  /** Removes all WorldGuard cuboids belonging to a claim. */
  public void removeClaim(Claim claim) {
    removeClaims(List.of(claim));
  }

  /** Removes multiple claims and saves each affected world's regions once. */
  public void removeClaims(Iterable<Claim> claims) {
    Map<UUID, RegionManager> dirtyManagers = new LinkedHashMap<>();
    Map<UUID, String> dirtyContexts = new LinkedHashMap<>();
    Set<UUID> unavailableWorlds = new HashSet<>();
    for (Claim claim : claims) {
      for (ClaimChunk chunk : claim.getChunks()) {
        UUID worldId = chunk.getWorldId();
        if (!dirtyManagers.containsKey(worldId) && !unavailableWorlds.contains(worldId)) {
          World world = org.bukkit.Bukkit.getWorld(worldId);
          RegionManager manager = world == null ? null : getManager(world);
          if (manager == null) {
            unavailableWorlds.add(worldId);
          } else {
            dirtyManagers.put(worldId, manager);
          }
        }
        RegionManager manager = dirtyManagers.get(worldId);
        if (manager != null) {
          String id = regionId(claim, chunk);
          manager.removeRegion(id);
          dirtyContexts.putIfAbsent(worldId, id);
        }
      }
    }
    for (Map.Entry<UUID, RegionManager> entry : dirtyManagers.entrySet()) {
      save(entry.getValue(), "claim regions (including " + dirtyContexts.get(entry.getKey())
          + ")");
    }
  }

  /** Removes one WorldGuard cuboid and restores it if persistence fails. */
  public boolean removeChunk(Claim claim, ClaimChunk chunk) {
    return removeChunks(chunk.getWorldId(), Map.of(claim, List.of(chunk)));
  }

  /** Persists a confirmed unclaim once, before SemiClaim releases any items or ownership. */
  public boolean removeChunks(UUID worldId, Map<Claim, List<ClaimChunk>> batch) {
    World world = org.bukkit.Bukkit.getWorld(worldId);
    RegionManager manager = world == null ? null : getManager(world);
    if (manager == null) {
      return false;
    }
    List<String> ids = new ArrayList<>();
    for (var entry : batch.entrySet()) {
      for (ClaimChunk chunk : entry.getValue()) {
        if (!worldId.equals(chunk.getWorldId())) {
          return false;
        }
        ids.add(regionId(entry.getKey(), chunk));
      }
    }
    try {
      return RegionRemoval.commit(ids, manager::removeRegion, manager::addRegion,
          () -> save(manager, "unclaim in " + worldId));
    } catch (RuntimeException exception) {
      logger.log(java.util.logging.Level.SEVERE, "Could not unclaim in " + worldId, exception);
      return false;
    }
  }

  /** Returns the stable WorldGuard identifier for a claim chunk. */
  public String regionId(Claim claim, ClaimChunk chunk) {
    return PREFIX + claim.getId().toString().replace("-", "") + "_" + chunk.getX() + "_"
        + chunk.getZ();
  }

  /** Returns whether the managed region exists with the expected X/Z chunk bounds. */
  public boolean hasExpectedChunkBounds(Claim claim, ClaimChunk chunk, World world) {
    if (claim == null || chunk == null || world == null
        || !world.getUID().equals(chunk.getWorldId())) {
      return false;
    }
    RegionManager manager = getManager(world);
    ProtectedRegion region = manager == null ? null : manager.getRegion(regionId(claim, chunk));
    if (!(region instanceof ProtectedCuboidRegion)) {
      return false;
    }
    int minX = chunk.getX() << 4;
    int minZ = chunk.getZ() << 4;
    BlockVector3 minimum = region.getMinimumPoint();
    BlockVector3 maximum = region.getMaximumPoint();
    return minimum.x() == minX && minimum.z() == minZ
        && maximum.x() == minX + 15 && maximum.z() == minZ + 15;
  }

  private DefaultDomain ownerDomain(Claim claim) {
    DefaultDomain domain = new DefaultDomain();
    domain.addPlayer(claim.getOwnerId());
    return domain;
  }

  private DefaultDomain memberDomain(Claim claim, ClaimChunk chunk) {
    DefaultDomain domain = new DefaultDomain();
    for (java.util.UUID playerId : claim.getTrusted()) {
      domain.addPlayer(playerId);
    }
    if (chunk != null) {
      for (UUID playerId : chunk.getTrusted()) {
        domain.addPlayer(playerId);
      }
      de.semiclaim.model.ClaimArea area = claim.getAreaForChunk(chunk.getKey());
      if (area != null) {
        for (UUID playerId : area.getTrusted()) {
          domain.addPlayer(playerId);
        }
      }
    }
    return domain;
  }

  private DefaultDomain mergedMemberDomain(Claim target, List<Claim> sources,
      ClaimChunk chunk) {
    DefaultDomain domain = memberDomain(target, chunk);
    for (Claim source : sources) {
      for (UUID playerId : source.getTrusted()) {
        domain.addPlayer(playerId);
      }
      ClaimChunk sourceChunk = source.getChunks().stream()
          .filter(candidate -> candidate.getWorldId().equals(chunk.getWorldId())
              && candidate.getX() == chunk.getX() && candidate.getZ() == chunk.getZ())
          .findFirst().orElse(null);
      if (sourceChunk != null) {
        for (UUID playerId : sourceChunk.getTrusted()) {
          domain.addPlayer(playerId);
        }
        de.semiclaim.model.ClaimArea area = source.getAreaForChunk(sourceChunk.getKey());
        if (area != null) {
          for (UUID playerId : area.getTrusted()) {
            domain.addPlayer(playerId);
          }
        }
      }
    }
    return domain;
  }

  private DefaultDomain memberDomainWithRaiders(Claim claim, ClaimChunk chunk) {
    DefaultDomain domain = memberDomain(claim, chunk);
    for (Map.Entry<UUID, RaidRegionAccess> entry : raidAccessByPlayer.entrySet()) {
      if (sameRegion(entry.getValue(), claim, chunk)) {
        domain.addPlayer(entry.getKey());
      }
    }
    return domain;
  }

  private void applyRaidMembers(RaidRegionAccess access) {
    World world = org.bukkit.Bukkit.getWorld(access.worldId());
    RegionManager manager = world == null ? null : getManager(world);
    ProtectedRegion region = manager == null ? null
        : manager.getRegion(regionId(access.claim(), access.chunk()));
    if (region != null) {
      region.setMembers(memberDomainWithRaiders(access.claim(), access.chunk()));
    }
  }

  private void allowRaidBlockBreak(RaidRegionKey key, ProtectedRegion region) {
    if (!raidBlockBreakOriginals.containsKey(key)) {
      raidBlockBreakOriginals.put(key, region.getFlag(Flags.BLOCK_BREAK));
    }
    region.setFlag(Flags.BLOCK_BREAK, StateFlag.State.ALLOW);
  }

  private void restoreRaidBlockBreakIfUnused(RaidRegionAccess access) {
    boolean anotherRaiderHasAccess = raidAccessByPlayer.values().stream()
        .anyMatch(other -> sameRegion(other, access.claim(), access.chunk()));
    if (!anotherRaiderHasAccess) {
      restoreRaidBlockBreakOverride(
          new RaidRegionKey(access.worldId(), regionId(access.claim(), access.chunk())));
    }
  }

  private void restoreRaidBlockBreakOverride(RaidRegionKey key) {
    if (!raidBlockBreakOriginals.containsKey(key)) {
      return;
    }
    StateFlag.State original = raidBlockBreakOriginals.remove(key);
    World world = org.bukkit.Bukkit.getWorld(key.worldId());
    RegionManager manager = world == null ? null : getManager(world);
    ProtectedRegion region = manager == null ? null : manager.getRegion(key.regionId());
    if (region != null) {
      region.setFlag(Flags.BLOCK_BREAK, original);
    }
  }

  private boolean isManagedBy(RegionManager expected, RaidRegionKey key) {
    World world = org.bukkit.Bukkit.getWorld(key.worldId());
    return world != null && getManager(world) == expected;
  }

  private void clearTransientRaidBlockBreakFlags(RegionManager manager) {
    for (Map.Entry<RaidRegionKey, StateFlag.State> entry : raidBlockBreakOriginals.entrySet()) {
      if (!isManagedBy(manager, entry.getKey())) {
        continue;
      }
      ProtectedRegion region = manager.getRegion(entry.getKey().regionId());
      if (region != null) {
        region.setFlag(Flags.BLOCK_BREAK, entry.getValue());
      }
    }
  }

  private void restoreTransientRaidBlockBreakFlags(RegionManager manager) {
    for (RaidRegionKey key : raidBlockBreakOriginals.keySet()) {
      if (!isManagedBy(manager, key)) {
        continue;
      }
      ProtectedRegion region = manager.getRegion(key.regionId());
      if (region != null) {
        region.setFlag(Flags.BLOCK_BREAK, StateFlag.State.ALLOW);
      }
    }
  }

  private boolean sameRegion(RaidRegionAccess access, Claim claim, ClaimChunk chunk) {
    return access.worldId().equals(chunk.getWorldId())
        && access.claim().getId().equals(claim.getId())
        && access.chunk().getX() == chunk.getX()
        && access.chunk().getZ() == chunk.getZ();
  }

  private void clearTransientRaidMembers(RegionManager manager) {
    for (RaidRegionAccess access : raidAccessByPlayer.values()) {
      World world = org.bukkit.Bukkit.getWorld(access.worldId());
      if (world == null || getManager(world) != manager) {
        continue;
      }
      ProtectedRegion region = manager.getRegion(regionId(access.claim(), access.chunk()));
      if (region != null) {
        region.setMembers(memberDomain(access.claim(), access.chunk()));
      }
    }
  }

  private void restoreTransientRaidMembers(RegionManager manager) {
    for (RaidRegionAccess access : raidAccessByPlayer.values()) {
      World world = org.bukkit.Bukkit.getWorld(access.worldId());
      if (world == null || getManager(world) != manager) {
        continue;
      }
      ProtectedRegion region = manager.getRegion(regionId(access.claim(), access.chunk()));
      if (region != null) {
        region.setMembers(memberDomainWithRaiders(access.claim(), access.chunk()));
      }
    }
  }

  private boolean isSemiClaimRegion(ProtectedRegion region) {
    return region.getId().startsWith(PREFIX);
  }

  private ProtectedCuboidRegion createRegion(Claim claim, ClaimChunk chunk, World world) {
    ProtectedCuboidRegion region = new ProtectedCuboidRegion(regionId(claim, chunk),
        BlockVector3.at(chunk.getX() << 4, world.getMinHeight(), chunk.getZ() << 4),
        BlockVector3.at((chunk.getX() << 4) + 15, world.getMaxHeight() - 1,
            (chunk.getZ() << 4) + 15));
    region.setPriority(10);
    applyManagedFlags(region);
    return region;
  }

  private void applyManagedFlags(ProtectedRegion region) {
    region.setFlag(Flags.PVP, StateFlag.State.ALLOW);
    region.setFlag(Flags.USE, StateFlag.State.ALLOW);
    region.setFlag(Flags.BUILD, null);
    region.setFlag(Flags.BLOCK_BREAK, null);
  }

  private RegionManager getManager(World world) {
    return WorldGuard.getInstance().getPlatform().getRegionContainer()
        .get(BukkitAdapter.adapt(world));
  }

  private boolean save(RegionManager manager, String context) {
    clearTransientRaidMembers(manager);
    clearTransientRaidBlockBreakFlags(manager);
    try {
      manager.save();
      return true;
    } catch (Exception exception) {
      logger.severe("WorldGuard could not save " + context + ": " + exception.getMessage());
      return false;
    } finally {
      restoreTransientRaidMembers(manager);
      restoreTransientRaidBlockBreakFlags(manager);
    }
  }

  private record RegionReplacement(RegionManager manager, String oldId,
      ProtectedRegion newRegion, ProtectedRegion oldRegion) {
  }

  private record RaidRegionAccess(UUID worldId, Claim claim, ClaimChunk chunk) {
  }

  private record RaidRegionKey(UUID worldId, String regionId) {
  }
}
