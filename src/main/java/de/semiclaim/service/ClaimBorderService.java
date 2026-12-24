package de.semiclaim.service;

import de.semiclaim.ClaimMessages;
import de.semiclaim.model.Claim;
import de.semiclaim.model.ClaimChunk;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** Renders a claim's outer chunk boundary privately for owners and fully trusted players. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "Claim service references are shared only by internal plugin services.")
public final class ClaimBorderService {

  private static final int PARTICLE_INTERVAL_BLOCKS = 4;
  private static final Particle.DustOptions BORDER_DUST =
      new Particle.DustOptions(Color.fromRGB(90, 225, 255), 0.7f);

  private final ClaimService claims;
  private final ClaimMessages messages;
  private final Map<UUID, BorderView> activeViews = new HashMap<>();

  /** Creates the private claim-boundary renderer. */
  public ClaimBorderService(ClaimService claims, ClaimMessages messages) {
    this.claims = claims;
    this.messages = messages;
  }

  /** Toggles this player's private boundary view for their current owned or trusted claim. */
  public boolean toggle(Player player) {
    return setEnabled(player, !claims.isClaimBorderEnabled(player.getUniqueId()));
  }

  /** Sets this player's private boundary preference for their current claim. */
  public boolean setEnabled(Player player, boolean enabled) {
    UUID playerId = player.getUniqueId();
    if (!enabled) {
      activeViews.remove(playerId);
      claims.setClaimBorderEnabled(playerId, false);
      messages.send(player, "border-off");
      messages.success(player);
      return false;
    }
    Claim claim = claims.getAt(player.getLocation());
    if (claim == null) {
      messages.send(player, "no-claim");
      messages.failure(player);
      return false;
    }
    if (!claims.isOwnerOrTrusted(claim, player.getUniqueId())) {
      messages.send(player, "border-access");
      messages.failure(player);
      return false;
    }

    claims.setClaimBorderEnabled(playerId, true);
    BorderView view = createView(claim, player.getWorld().getUID());
    activeViews.put(playerId, view);
    render(player, player.getWorld(), view);
    messages.send(player, "border-on");
    messages.success(player);
    return true;
  }

  /** Returns whether this owner or fully trusted player enabled the boundary particles. */
  public boolean isEnabled(Player player, Claim claim) {
    return claim != null && claims.isOwnerOrTrusted(claim, player.getUniqueId())
        && claims.isClaimBorderEnabled(player.getUniqueId());
  }

  /** Tracks the boundary while an opted-in owner or fully trusted player is inside the claim. */
  public void track(Player player, Claim claim) {
    track(player, claim, player.getWorld());
  }

  /** Tracks a region transition using the destination world from a move event. */
  public void track(Player player, Claim claim, World world) {
    UUID playerId = player.getUniqueId();
    if (claim == null || !claims.isOwnerOrTrusted(claim, playerId)) {
      activeViews.remove(playerId);
      return;
    }
    if (!claims.isClaimBorderEnabled(playerId)) {
      activeViews.remove(playerId);
      return;
    }
    UUID worldId = world.getUID();
    BorderView current = activeViews.get(playerId);
    if (current != null && current.claimId.equals(claim.getId())
        && current.worldId.equals(worldId)
        && current.chunkCount == claim.getChunks().size()) {
      return;
    }
    BorderView view = createView(claim, worldId);
    activeViews.put(playerId, view);
    if (player.getWorld().getUID().equals(worldId)) {
      render(player, world, view);
    }
  }

  /** Shows the boundary immediately after the player creates or expands a claim. */
  public void showCurrentClaim(Player player) {
    track(player, claims.getAt(player.getLocation()));
  }

  /** Sends outline particles only to players who enabled a boundary they can access. */
  public void tick() {
    if (activeViews.isEmpty()) {
      return;
    }
    Iterator<Map.Entry<UUID, BorderView>> iterator = activeViews.entrySet().iterator();
    while (iterator.hasNext()) {
      Map.Entry<UUID, BorderView> entry = iterator.next();
      Player player = Bukkit.getPlayer(entry.getKey());
      BorderView view = entry.getValue();
      Claim claim = claims.getById(view.claimId);
      if (player == null || claim == null
          || !claims.isOwnerOrTrusted(claim, player.getUniqueId())) {
        iterator.remove();
        continue;
      }
      if (claim.getChunks().size() != view.chunkCount) {
        view = createView(claim, view.worldId);
        entry.setValue(view);
      }
      if (!player.getWorld().getUID().equals(view.worldId)) {
        continue;
      }
      render(player, player.getWorld(), view);
    }
  }

  private BorderView createView(Claim claim, UUID worldId) {
    Set<ChunkPosition> claimed = new HashSet<>();
    for (ClaimChunk chunk : claim.getChunks()) {
      if (chunk.getWorldId().equals(worldId)) {
        claimed.add(new ChunkPosition(chunk.getX(), chunk.getZ()));
      }
    }

    Map<BoundaryPosition, BoundaryPoint> points = new LinkedHashMap<>();
    for (ChunkPosition chunk : claimed) {
      int minX = chunk.x << 4;
      int minZ = chunk.z << 4;
      if (!claimed.contains(new ChunkPosition(chunk.x, chunk.z - 1))) {
        for (int offset = 0; offset <= 16; offset += PARTICLE_INTERVAL_BLOCKS) {
          int x = minX + offset;
          addPoint(points, x, minZ, Math.min(x, minX + 15), minZ);
        }
      }
      if (!claimed.contains(new ChunkPosition(chunk.x, chunk.z + 1))) {
        for (int offset = 0; offset <= 16; offset += PARTICLE_INTERVAL_BLOCKS) {
          int x = minX + offset;
          addPoint(points, x, minZ + 16, Math.min(x, minX + 15), minZ + 15);
        }
      }
      if (!claimed.contains(new ChunkPosition(chunk.x - 1, chunk.z))) {
        for (int offset = 0; offset <= 16; offset += PARTICLE_INTERVAL_BLOCKS) {
          int z = minZ + offset;
          addPoint(points, minX, z, minX, Math.min(z, minZ + 15));
        }
      }
      if (!claimed.contains(new ChunkPosition(chunk.x + 1, chunk.z))) {
        for (int offset = 0; offset <= 16; offset += PARTICLE_INTERVAL_BLOCKS) {
          int z = minZ + offset;
          addPoint(points, minX + 16, z, minX + 15, Math.min(z, minZ + 15));
        }
      }
    }
    return new BorderView(claim.getId(), worldId, claim.getChunks().size(),
        new ArrayList<>(points.values()));
  }

  private void addPoint(Map<BoundaryPosition, BoundaryPoint> points, int x, int z,
      int sampleX, int sampleZ) {
    points.putIfAbsent(new BoundaryPosition(x, z), new BoundaryPoint(x, z, sampleX, sampleZ));
  }

  private void render(Player player, World world, BorderView view) {
    double playerY = player.getLocation().getY();
    boolean overworld = world.getEnvironment() == World.Environment.NORMAL;
    // createView appends each chunk's points together, even after corner deduplication.
    int lastChunkX = Integer.MIN_VALUE;
    int lastChunkZ = Integer.MIN_VALUE;
    boolean loaded = false;
    for (BoundaryPoint point : view.points) {
      int chunkX = point.sampleX >> 4;
      int chunkZ = point.sampleZ >> 4;
      if (chunkX != lastChunkX || chunkZ != lastChunkZ) {
        loaded = world.isChunkLoaded(chunkX, chunkZ);
        lastChunkX = chunkX;
        lastChunkZ = chunkZ;
      }
      if (!loaded) {
        continue;
      }
      double y;
      if (overworld) {
        y = view.surfaceHeights.computeIfAbsent(point,
            ignored -> world.getHighestBlockYAt(point.sampleX, point.sampleZ) + 1.2);
        if (Math.abs(y - playerY) > 8) {
          y = playerY + 0.5;
        }
      } else {
        y = playerY + 0.5;
      }
      player.spawnParticle(Particle.DUST, point.x, y + 1.0, point.z,
          2, 0, 0.35, 0, 0, BORDER_DUST);
    }
  }

  private record ChunkPosition(int x, int z) {}

  private record BoundaryPosition(int x, int z) {}

  private record BoundaryPoint(int x, int z, int sampleX, int sampleZ) {}

  private static final class BorderView {

    private final UUID claimId;
    private final UUID worldId;
    private final int chunkCount;
    private final List<BoundaryPoint> points;
    private final Map<BoundaryPoint, Double> surfaceHeights = new HashMap<>();

    private BorderView(UUID claimId, UUID worldId, int chunkCount, List<BoundaryPoint> points) {
      this.claimId = claimId;
      this.worldId = worldId;
      this.chunkCount = chunkCount;
      this.points = points;
    }
  }
}
