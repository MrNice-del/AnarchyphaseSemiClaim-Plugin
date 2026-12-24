package de.semiclaim.data;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;

/** Persists the server-wide first-join count and prevents duplicate announcements. */
public final class FirstJoinStore {

  private final File file;
  private final File temporaryFile;
  private final Logger logger;
  private final Set<UUID> announcedPlayers = new HashSet<>();
  private long totalJoins;

  /** Creates a first-join store in the plugin data folder. */
  @SuppressFBWarnings(value = "EI_EXPOSE_REP2",
      justification = "The shared plugin logger is used only to report store errors.")
  public FirstJoinStore(File dataFolder, Logger logger) {
    file = new File(dataFolder, "first-joins.yml");
    temporaryFile = new File(dataFolder, "first-joins.yml.tmp");
    this.logger = logger;
  }

  /** Loads saved data, using the server's known returning players as a one-time baseline. */
  public synchronized void load() {
    YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
    if (yaml.contains("total-joins")) {
      totalJoins = Math.max(0L, yaml.getLong("total-joins", 0L));
    } else {
      totalJoins = countHistoricalPlayers();
    }
    for (String idText : yaml.getStringList("announced-players")) {
      try {
        announcedPlayers.add(UUID.fromString(idText));
      } catch (IllegalArgumentException exception) {
        logger.warning("Skipping invalid first-join player UUID: " + idText);
      }
    }
    if (!yaml.contains("total-joins")) {
      save();
    }
  }

  private long countHistoricalPlayers() {
    long count = 0L;
    for (OfflinePlayer player : Bukkit.getOfflinePlayers()) {
      if (player.hasPlayedBefore()) {
        count++;
      }
    }
    return count;
  }

  /** Adds a first-time player and returns their ordinal, or zero if they have joined before. */
  public synchronized long recordFirstJoin(UUID playerId, boolean hasPlayedBefore) {
    if (hasPlayedBefore || announcedPlayers.contains(playerId)) {
      return 0L;
    }
    announcedPlayers.add(playerId);
    totalJoins++;
    if (!save()) {
      announcedPlayers.remove(playerId);
      totalJoins--;
      return 0L;
    }
    return totalJoins;
  }

  private boolean save() {
    YamlConfiguration yaml = new YamlConfiguration();
    yaml.set("total-joins", totalJoins);
    yaml.set("announced-players", new ArrayList<>(announcedPlayers.stream()
        .map(UUID::toString).sorted().toList()));
    try {
      yaml.save(temporaryFile);
      try {
        Files.move(temporaryFile.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException exception) {
        Files.move(temporaryFile.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
      }
      return true;
    } catch (IOException exception) {
      logger.severe("Could not save first-join data: " + exception.getMessage());
      try {
        Files.deleteIfExists(temporaryFile.toPath());
      } catch (IOException cleanupException) {
        logger.warning("Could not remove temporary first-join data file: "
            + cleanupException.getMessage());
      }
      return false;
    }
  }
}
