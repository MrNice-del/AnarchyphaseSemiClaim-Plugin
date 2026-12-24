package de.semiclaim.model;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.inventory.ItemStack;

/** Persistent claim data shared by its chunks. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP",
    justification = "Claim collections and vault slots are mutable plugin-owned model state.")
public final class Claim {

  private final UUID id;
  private UUID ownerId;
  private String ownerName;
  private final List<ClaimChunk> chunks = new ArrayList<>();
  private final Set<UUID> trusted = new LinkedHashSet<>();
  private final Set<String> aliases = new LinkedHashSet<>();
  private final Map<UUID, MemberRole> memberRoles = new LinkedHashMap<>();
  private final Map<String, ClaimArea> areas = new LinkedHashMap<>();
  private final ItemStack[] vault = new ItemStack[54];
  private String name;
  private String mainChunkKey;
  private long lastOwnerOnline;
  private boolean raidProtection;
  private boolean mainCaptured;

  /** Creates a region record for its owner and display name. */
  public Claim(UUID id, UUID ownerId, String ownerName, String name, long lastOwnerOnline) {
    this.id = id;
    this.ownerId = ownerId;
    this.ownerName = ownerName;
    this.name = name;
    this.lastOwnerOnline = lastOwnerOnline;
  }

  public UUID getId() {
    return id;
  }

  public UUID getOwnerId() {
    return ownerId;
  }

  public String getOwnerName() {
    return ownerName;
  }

  /** Changes the owner identity while keeping the claim and its chunks intact. */
  public void setOwner(UUID ownerId, String ownerName) {
    this.ownerId = ownerId;
    this.ownerName = ownerName;
  }

  public List<ClaimChunk> getChunks() {
    return chunks;
  }

  /** Returns a chunk's custom name or its unique generated name within this region. */
  public String getChunkDisplayName(ClaimChunk target) {
    if (target == null) {
      return "";
    }
    if (!target.getCustomName().isBlank()) {
      return target.getCustomName();
    }

    Set<String> customNames = new HashSet<>();
    for (ClaimChunk chunk : chunks) {
      if (!chunk.getCustomName().isBlank()) {
        customNames.add(chunk.getCustomName().toLowerCase(Locale.ROOT));
      }
    }

    int number = 1;
    for (ClaimChunk chunk : chunks) {
      if (!chunk.getCustomName().isBlank()) {
        continue;
      }
      String generatedName;
      do {
        generatedName = "Chunk" + number++;
      } while (customNames.contains(generatedName.toLowerCase(Locale.ROOT)));
      if (chunk == target || chunk.getKey().equals(target.getKey())) {
        return generatedName;
      }
    }
    return "Chunk";
  }

  public Set<UUID> getTrusted() {
    return trusted;
  }

  /** Returns previous region names retained when connected region records are merged. */
  public Set<String> getAliases() {
    return aliases;
  }

  /** Returns the member role, or {@code null} if the player has no full-claim access. */
  public MemberRole getMemberRole(UUID playerId) {
    if (!trusted.contains(playerId)) {
      return null;
    }
    return memberRoles.getOrDefault(playerId, MemberRole.TRUSTED);
  }

  /** Sets a role and keeps the player in the full-claim membership set. */
  public void setMemberRole(UUID playerId, MemberRole role) {
    trusted.add(playerId);
    if (role == MemberRole.TRUSTED) {
      memberRoles.remove(playerId);
    } else {
      memberRoles.put(playerId, role);
    }
  }

  /** Removes a full-claim member and any elevated role metadata. */
  public boolean removeMember(UUID playerId) {
    memberRoles.remove(playerId);
    return trusted.remove(playerId);
  }

  /** Returns elevated roles for persistence. */
  public Map<UUID, MemberRole> getMemberRoles() {
    return memberRoles;
  }

  /** Returns the named private areas belonging to this region. */
  public Map<String, ClaimArea> getAreas() {
    return areas;
  }

  /** Finds an area by a case-insensitive name. */
  public ClaimArea getArea(String name) {
    if (name == null) {
      return null;
    }
    return areas.get(name.trim().toLowerCase(Locale.ROOT));
  }

  /** Finds the area containing the given chunk key, if any. */
  public ClaimArea getAreaForChunk(String chunkKey) {
    for (ClaimArea area : areas.values()) {
      if (area.getChunkKeys().contains(chunkKey)) {
        return area;
      }
    }
    return null;
  }

  public ItemStack[] getVault() {
    return vault;
  }

  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public String getMainChunkKey() {
    return mainChunkKey;
  }

  public void setMainChunkKey(String mainChunkKey) {
    this.mainChunkKey = mainChunkKey;
  }

  public long getLastOwnerOnline() {
    return lastOwnerOnline;
  }

  public void setLastOwnerOnline(long lastOwnerOnline) {
    this.lastOwnerOnline = lastOwnerOnline;
  }

  /** Returns whether extra chunk occupation protection is enabled. */
  public boolean hasRaidProtection() {
    return raidProtection;
  }

  public void setRaidProtection(boolean raidProtection) {
    this.raidProtection = raidProtection;
  }

  public boolean isMainCaptured() {
    return mainCaptured;
  }

  public void setMainCaptured(boolean mainCaptured) {
    this.mainCaptured = mainCaptured;
  }

  /** Finds a chunk in this claim by its stable dimension and coordinate key. */
  public ClaimChunk getChunk(String key) {
    for (ClaimChunk chunk : chunks) {
      if (chunk.getKey().equals(key)) {
        return chunk;
      }
    }
    return null;
  }
}
