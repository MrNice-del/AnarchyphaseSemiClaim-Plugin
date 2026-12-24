package de.semiclaim.model;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** One protected Minecraft chunk inside a claim. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP",
    justification = "The trust set is mutable plugin-owned model state.")
public final class ClaimChunk {

  private final UUID worldId;
  private final String worldName;
  private final int chunkX;
  private final int chunkZ;
  private final String key;
  private final Set<UUID> trusted = new LinkedHashSet<>();
  private final Set<UUID> workstationTrusted = new LinkedHashSet<>();
  private String customName = "";

  /** Creates a claim entry for a dimension and chunk coordinate. */
  public ClaimChunk(UUID worldId, String worldName, int x, int z) {
    this.worldId = worldId;
    this.worldName = worldName;
    this.chunkX = x;
    this.chunkZ = z;
    this.key = worldId + ":" + x + ":" + z;
  }

  public UUID getWorldId() {
    return worldId;
  }

  public String getWorldName() {
    return worldName;
  }

  public int getX() {
    return chunkX;
  }

  public int getZ() {
    return chunkZ;
  }

  public String getKey() {
    return key;
  }

  /** Returns players trusted for all actions in this chunk only. */
  public Set<UUID> getTrusted() {
    return trusted;
  }

  public Set<UUID> getWorkstationTrusted() {
    return workstationTrusted;
  }

  public String getCustomName() {
    return customName;
  }

  public void setCustomName(String customName) {
    this.customName = customName;
  }
}
