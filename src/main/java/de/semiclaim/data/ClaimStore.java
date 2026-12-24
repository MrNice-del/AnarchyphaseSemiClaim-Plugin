package de.semiclaim.data;

import de.semiclaim.model.Claim;
import de.semiclaim.model.ClaimArea;
import de.semiclaim.model.ClaimChunk;
import de.semiclaim.model.MemberRole;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

/** Loads and saves claims, player languages, and region vault contents. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP",
    justification = "Mutable claim records and the logger are shared only with internal services.")
public final class ClaimStore {

  private final File file;
  private final Logger logger;
  private final Map<UUID, Claim> claims = new LinkedHashMap<>();
  private final Map<UUID, String> languages = new LinkedHashMap<>();
  private final Map<UUID, SavedHome> homes = new LinkedHashMap<>();
  private final Map<UUID, PendingLogout> pendingLogouts = new LinkedHashMap<>();
  private final Set<UUID> claimBorderEnabled = new HashSet<>();
  private final Set<UUID> claimWarningsDisabled = new HashSet<>();
  private final Map<UUID, String> enterLeaveModes = new LinkedHashMap<>();

  /** Creates a YAML-backed store in the plugin's data folder. */
  public ClaimStore(File dataFolder, Logger logger) {
    this.file = new File(dataFolder, "claims.yml");
    this.logger = logger;
  }

  /** Loads claims and player language settings from disk. */
  public void load() {
    YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
    ConfigurationSection section = yaml.getConfigurationSection("claims");
    if (section != null) {
      for (String idText : section.getKeys(false)) {
        ConfigurationSection data = section.getConfigurationSection(idText);
        if (data == null) {
          continue;
        }
        try {
          UUID id = UUID.fromString(idText);
          String ownerText = data.getString("owner");
          if (ownerText == null || ownerText.isBlank()) {
            logger.warning("Skipping claim without an owner: " + idText);
            continue;
          }
          UUID owner = UUID.fromString(ownerText);
          String ownerName = data.getString("owner-name", "Unknown");
          String claimName = data.getString("name", "Claim");
          Claim claim = new Claim(id, owner, ownerName == null ? "Unknown" : ownerName,
              claimName == null ? "Claim" : claimName, data.getLong("last-owner-online", 0L));
          claim.getAliases().addAll(data.getStringList("name-aliases"));
          String mainChunk = data.getString("main-chunk", "");
          claim.setMainChunkKey(mainChunk == null ? "" : mainChunk);
          claim.setRaidProtection(data.getBoolean("raid-protection", false));
          claim.setMainCaptured(data.getBoolean("main-captured", false));
          for (String trusted : data.getStringList("trusted")) {
            if (trusted != null && !trusted.isBlank()) {
              claim.getTrusted().add(UUID.fromString(trusted));
            }
          }
          loadMemberRoles(data, claim, "managers", MemberRole.MANAGER);
          loadMemberRoles(data, claim, "co-owners", MemberRole.CO_OWNER);
          loadChunks(data, claim);
          if (claim.getMainChunkKey().isBlank()
              || claim.getChunk(claim.getMainChunkKey()) == null) {
            ClaimChunk firstChunk = claim.getChunks().isEmpty() ? null
                : claim.getChunks().getFirst();
            claim.setMainChunkKey(firstChunk == null ? "" : firstChunk.getKey());
          }
          loadAreas(data, claim);
          loadVault(data, claim);
          claims.put(id, claim);
        } catch (IllegalArgumentException exception) {
          logger.warning("Skipping invalid claim entry " + idText + ": " + exception.getMessage());
        }
      }
    }
    ConfigurationSection playerSection = yaml.getConfigurationSection("players");
    if (playerSection != null) {
      for (String playerId : playerSection.getKeys(false)) {
        try {
          UUID id = UUID.fromString(playerId);
          String languageMode = playerSection.getString(playerId + ".language-mode", "auto");
          if ("fixed".equalsIgnoreCase(languageMode)) {
            String language = playerSection.getString(playerId + ".language", "de");
            languages.put(id, "en".equalsIgnoreCase(language) ? "en" : "de");
          }
          String enterLeave = playerSection.getString(playerId + ".enterleave", "all");
          if (enterLeave != null && Set.of("all", "region", "none")
              .contains(enterLeave.toLowerCase(java.util.Locale.ROOT))) {
            enterLeaveModes.put(id, enterLeave.toLowerCase(java.util.Locale.ROOT));
          }
          String worldText = playerSection.getString(playerId + ".home.world-id");
          if (worldText != null) {
            UUID worldId = UUID.fromString(worldText);
            homes.put(id, new SavedHome(worldId,
                playerSection.getDouble(playerId + ".home.x"),
                playerSection.getDouble(playerId + ".home.y"),
                playerSection.getDouble(playerId + ".home.z"),
                (float) playerSection.getDouble(playerId + ".home.yaw"),
                (float) playerSection.getDouble(playerId + ".home.pitch")));
          }
        } catch (IllegalArgumentException exception) {
          logger.warning("Skipping invalid player language entry " + playerId);
        }
      }
    }
    ConfigurationSection logoutSection = yaml.getConfigurationSection("pending-logouts");
    if (logoutSection != null) {
      for (String playerId : logoutSection.getKeys(false)) {
        ConfigurationSection data = logoutSection.getConfigurationSection(playerId);
        if (data == null) {
          continue;
        }
        try {
          String claimId = data.getString("claim-id");
          String worldId = data.getString("world-id");
          if (claimId == null || worldId == null) {
            throw new IllegalArgumentException("Missing claim or world identifier");
          }
          pendingLogouts.put(UUID.fromString(playerId), new PendingLogout(
              UUID.fromString(claimId), UUID.fromString(worldId), data.getInt("block-x"),
              data.getInt("block-z"), data.getLong("logged-out-at")));
        } catch (IllegalArgumentException exception) {
          logger.warning("Skipping invalid pending logout " + playerId + ": "
              + exception.getMessage());
        }
      }
    }
    ConfigurationSection borderSection = yaml.getConfigurationSection("claim-border-enabled");
    if (borderSection != null) {
      for (String playerId : borderSection.getKeys(false)) {
        try {
          if (borderSection.getBoolean(playerId)) {
            claimBorderEnabled.add(UUID.fromString(playerId));
          }
        } catch (IllegalArgumentException exception) {
          logger.warning("Skipping invalid claim border preference " + playerId);
        }
      }
    }
    ConfigurationSection warningSection = yaml.getConfigurationSection("claim-warnings-disabled");
    if (warningSection != null) {
      for (String playerId : warningSection.getKeys(false)) {
        try {
          if (warningSection.getBoolean(playerId)) {
            claimWarningsDisabled.add(UUID.fromString(playerId));
          }
        } catch (IllegalArgumentException exception) {
          logger.warning("Skipping invalid claim warning preference " + playerId);
        }
      }
    }
  }

  private void loadMemberRoles(ConfigurationSection data, Claim claim, String path,
      MemberRole role) {
    for (String playerId : data.getStringList(path)) {
      try {
        claim.setMemberRole(UUID.fromString(playerId), role);
      } catch (IllegalArgumentException exception) {
        logger.warning("Skipping invalid " + path + " player in claim " + claim.getId());
      }
    }
  }

  private void loadAreas(ConfigurationSection data, Claim claim) {
    for (Map<?, ?> map : data.getMapList("areas")) {
      Object rawName = map.get("name");
      if (rawName == null || String.valueOf(rawName).isBlank()) {
        continue;
      }
      String name = String.valueOf(rawName).trim();
      ClaimArea area = new ClaimArea(name);
      Object rawChunks = map.get("chunks");
      if (rawChunks instanceof List<?> values) {
        for (Object value : values) {
          String chunkKey = String.valueOf(value);
          if (claim.getChunk(chunkKey) != null) {
            area.getChunkKeys().add(chunkKey);
          }
        }
      }
      Object rawTrusted = map.get("trusted");
      if (rawTrusted instanceof List<?> values) {
        for (Object value : values) {
          try {
            area.getTrusted().add(UUID.fromString(String.valueOf(value)));
          } catch (IllegalArgumentException exception) {
            logger.warning("Skipping invalid area member in claim " + claim.getId());
          }
        }
      }
      if (!area.getChunkKeys().isEmpty()) {
        claim.getAreas().put(name.toLowerCase(java.util.Locale.ROOT), area);
      }
    }
  }

  private void loadChunks(ConfigurationSection data, Claim claim) {
    for (Map<?, ?> map : data.getMapList("chunks")) {
      try {
        UUID worldId = UUID.fromString(String.valueOf(map.get("world-id")));
        ClaimChunk chunk = new ClaimChunk(worldId, String.valueOf(map.get("world-name")),
            Integer.parseInt(String.valueOf(map.get("x"))),
            Integer.parseInt(String.valueOf(map.get("z"))));
        Object customName = map.get("name");
        chunk.setCustomName(customName == null ? "" : String.valueOf(customName));
        Object chunkTrusted = map.get("trusted");
        if (chunkTrusted instanceof List<?> ids) {
          for (Object value : ids) {
            chunk.getTrusted().add(UUID.fromString(String.valueOf(value)));
          }
        }
        Object trusted = map.get("workstation-trusted");
        if (trusted instanceof List<?> ids) {
          for (Object value : ids) {
            chunk.getWorkstationTrusted().add(UUID.fromString(String.valueOf(value)));
          }
        }
        claim.getChunks().add(chunk);
      } catch (IllegalArgumentException exception) {
        logger.warning("Skipping invalid chunk in claim " + claim.getId());
      }
    }
  }

  private void loadVault(ConfigurationSection data, Claim claim) {
    List<?> stored = data.getList("vault", List.of());
    if (stored == null) {
      return;
    }
    for (int slot = 0; slot < Math.min(stored.size(), claim.getVault().length); slot++) {
      if (stored.get(slot) instanceof ItemStack item) {
        claim.getVault()[slot] = item;
      }
    }
  }

  /** Writes all current claim and player settings to disk. */
  public void save() {
    persist(false);
  }

  /** Retains a second write attempt on vault payout if the initial save fails. */
  public void saveWithRetry() {
    persist(true);
  }

  private void persist(boolean retry) {
    YamlConfiguration yaml = new YamlConfiguration();
    for (Claim claim : claims.values()) {
      String path = "claims." + claim.getId();
      yaml.set(path + ".owner", claim.getOwnerId().toString());
      yaml.set(path + ".owner-name", claim.getOwnerName());
      yaml.set(path + ".name", claim.getName());
      yaml.set(path + ".name-aliases", new ArrayList<>(claim.getAliases()));
      yaml.set(path + ".last-owner-online", claim.getLastOwnerOnline());
      yaml.set(path + ".main-chunk", claim.getMainChunkKey());
      yaml.set(path + ".raid-protection", claim.hasRaidProtection());
      yaml.set(path + ".main-captured", claim.isMainCaptured());
      yaml.set(path + ".trusted", claim.getTrusted().stream().map(UUID::toString).toList());
      yaml.set(path + ".managers", claim.getMemberRoles().entrySet().stream()
          .filter(entry -> entry.getValue() == MemberRole.MANAGER)
          .map(entry -> entry.getKey().toString()).toList());
      yaml.set(path + ".co-owners", claim.getMemberRoles().entrySet().stream()
          .filter(entry -> entry.getValue() == MemberRole.CO_OWNER)
          .map(entry -> entry.getKey().toString()).toList());
      List<Map<String, Object>> chunks = new ArrayList<>();
      for (ClaimChunk chunk : claim.getChunks()) {
        Map<String, Object> chunkData = new LinkedHashMap<>();
        chunkData.put("world-id", chunk.getWorldId().toString());
        chunkData.put("world-name", chunk.getWorldName());
        chunkData.put("x", chunk.getX());
        chunkData.put("z", chunk.getZ());
        chunkData.put("name", chunk.getCustomName());
        chunkData.put("trusted", chunk.getTrusted().stream().map(UUID::toString).toList());
        chunkData.put("workstation-trusted",
            chunk.getWorkstationTrusted().stream().map(UUID::toString).toList());
        chunks.add(chunkData);
      }
      yaml.set(path + ".chunks", chunks);
      List<Map<String, Object>> areas = new ArrayList<>();
      for (ClaimArea area : claim.getAreas().values()) {
        Map<String, Object> areaData = new LinkedHashMap<>();
        areaData.put("name", area.getName());
        areaData.put("chunks", new ArrayList<>(area.getChunkKeys()));
        areaData.put("trusted", area.getTrusted().stream().map(UUID::toString).toList());
        areas.add(areaData);
      }
      yaml.set(path + ".areas", areas);
      yaml.set(path + ".vault", java.util.Arrays.asList(claim.getVault()));
    }
    for (Map.Entry<UUID, String> entry : languages.entrySet()) {
      String path = "players." + entry.getKey();
      yaml.set(path + ".language-mode", "fixed");
      yaml.set(path + ".language", entry.getValue());
    }
    for (Map.Entry<UUID, SavedHome> entry : homes.entrySet()) {
      SavedHome location = entry.getValue();
      String path = "players." + entry.getKey() + ".home";
      yaml.set(path + ".world-id", location.worldId().toString());
      yaml.set(path + ".x", location.x());
      yaml.set(path + ".y", location.y());
      yaml.set(path + ".z", location.z());
      yaml.set(path + ".yaw", location.yaw());
      yaml.set(path + ".pitch", location.pitch());
    }
    for (Map.Entry<UUID, String> entry : enterLeaveModes.entrySet()) {
      yaml.set("players." + entry.getKey() + ".enterleave", entry.getValue());
    }
    for (Map.Entry<UUID, PendingLogout> entry : pendingLogouts.entrySet()) {
      String path = "pending-logouts." + entry.getKey();
      PendingLogout logout = entry.getValue();
      yaml.set(path + ".claim-id", logout.claimId().toString());
      yaml.set(path + ".world-id", logout.worldId().toString());
      yaml.set(path + ".block-x", logout.blockX());
      yaml.set(path + ".block-z", logout.blockZ());
      yaml.set(path + ".logged-out-at", logout.loggedOutAtMillis());
    }
    for (UUID playerId : claimBorderEnabled) {
      yaml.set("claim-border-enabled." + playerId, true);
    }
    for (UUID playerId : claimWarningsDisabled) {
      yaml.set("claim-warnings-disabled." + playerId, true);
    }
    try {
      yaml.save(file);
    } catch (IOException exception) {
      logger.severe("Could not save claims.yml: " + exception.getMessage());
      if (retry) {
        try {
          yaml.save(file);
        } catch (IOException retryFailure) {
          logger.severe("Retry failed for claims.yml: " + retryFailure.getMessage());
        }
      }
    }
  }

  public Map<UUID, Claim> getClaims() {
    return claims;
  }

  /** Returns the player's saved language, defaulting to German. */
  public String getLanguage(UUID playerId) {
    return languages.getOrDefault(playerId, "de");
  }

  /** Returns whether the player has chosen a fixed interface language. */
  public boolean hasLanguage(UUID playerId) {
    return languages.containsKey(playerId);
  }

  /** Returns whether the player has enabled private claim-border particles. */
  public boolean isClaimBorderEnabled(UUID playerId) {
    return claimBorderEnabled.contains(playerId);
  }

  /** Stores the player's private claim-border particle preference. */
  public void setClaimBorderEnabled(UUID playerId, boolean enabled) {
    if (enabled) {
      claimBorderEnabled.add(playerId);
    } else {
      claimBorderEnabled.remove(playerId);
    }
  }

  /** Returns whether the player receives noisy-claim raid warnings; enabled by default. */
  public boolean areClaimWarningsEnabled(UUID playerId) {
    return !claimWarningsDisabled.contains(playerId);
  }

  /** Returns the stored region enter and leave message mode, enabled for all regions by default. */
  public String getEnterLeaveMode(UUID playerId) {
    return enterLeaveModes.getOrDefault(playerId, "all");
  }

  /** Saves the player's region enter and leave message mode. */
  public void setEnterLeaveMode(UUID playerId, String mode) {
    String normalized = mode == null ? "none" : mode.toLowerCase(java.util.Locale.ROOT);
    if (Set.of("all", "region", "none").contains(normalized)) {
      enterLeaveModes.put(playerId, normalized);
    }
  }

  /** Stores the player's noisy-claim raid warning preference. */
  public void setClaimWarningsEnabled(UUID playerId, boolean enabled) {
    if (enabled) {
      claimWarningsDisabled.remove(playerId);
    } else {
      claimWarningsDisabled.add(playerId);
    }
  }

  /** Returns the player's saved home, if one exists in a currently loaded world. */
  public Location getHome(UUID playerId) {
    SavedHome home = homes.get(playerId);
    World world = home == null ? null : Bukkit.getWorld(home.worldId());
    return world == null ? null : new Location(world, home.x(), home.y(), home.z(),
        home.yaw(), home.pitch());
  }

  /** Saves the player's single home location. */
  public void setHome(UUID playerId, Location location) {
    homes.put(playerId, new SavedHome(location.getWorld().getUID(), location.getX(),
        location.getY(), location.getZ(), location.getYaw(), location.getPitch()));
  }

  /** Removes the player's saved home. */
  public void clearHome(UUID playerId) {
    homes.remove(playerId);
  }

  /** Returns a saved foreign-claim logout location, if one is pending. */
  public PendingLogout getPendingLogout(UUID playerId) {
    return pendingLogouts.get(playerId);
  }

  /** Records a logout that may require a surface relocation on the next join. */
  public void setPendingLogout(UUID playerId, PendingLogout logout) {
    pendingLogouts.put(playerId, logout);
  }

  /** Clears any pending foreign-claim logout relocation. */
  public void clearPendingLogout(UUID playerId) {
    pendingLogouts.remove(playerId);
  }

  /** Saves a player's language preference. */
  public void setLanguage(UUID playerId, String language) {
    languages.put(playerId, language.equalsIgnoreCase("en") ? "en" : "de");
  }

  /** Removes a fixed language choice so the client locale is used again. */
  public void clearLanguage(UUID playerId) {
    languages.remove(playerId);
  }

  /** Stored position and time for a player who logged out in a foreign claim. */
  public record PendingLogout(UUID claimId, UUID worldId, int blockX, int blockZ,
                              long loggedOutAtMillis) {}

  private record SavedHome(UUID worldId, double x, double y, double z, float yaw, float pitch) {}
}
