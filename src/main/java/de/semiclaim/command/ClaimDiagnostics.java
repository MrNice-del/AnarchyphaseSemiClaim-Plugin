package de.semiclaim.command;

import de.semiclaim.ClaimMessages;
import de.semiclaim.RaidSchedule;
import de.semiclaim.SemiClaim;
import de.semiclaim.model.Claim;
import de.semiclaim.model.ClaimArea;
import de.semiclaim.model.ClaimChunk;
import de.semiclaim.protection.WorldGuardService;
import de.semiclaim.service.ClaimService;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.net.URI;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** Read-only checks for SemiClaim's runtime setup and persisted claim data. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The handler intentionally retains injected plugin service collaborators.")
public final class ClaimDiagnostics {

  private final SemiClaim plugin;

  private final ClaimService claims;

  private final WorldGuardService worldGuard;

  private final ClaimMessages messages;

  /** Creates the diagnostics command handler. */
  public ClaimDiagnostics(SemiClaim plugin, ClaimService claims, WorldGuardService worldGuard,
      ClaimMessages messages) {
    this.plugin = plugin;
    this.claims = claims;
    this.worldGuard = worldGuard;
    this.messages = messages;
  }

  /** Prints a read-only health report; only operators and the console may run it. */
  public void run(CommandSender sender) {
    if (sender instanceof Player player && !player.isOp()) {
      sender.sendMessage(ChatColor.RED + "This command is only available to operators.");
      return;
    }
    boolean english = !(sender instanceof Player player) || messages.isEnglish(player);
    int[] totals = new int[2];
    sender.sendMessage(ChatColor.DARK_GRAY + "---- " + ChatColor.AQUA
        + (english ? "SemiClaim diagnostics" : "SemiClaim Diagnose")
        + ChatColor.DARK_GRAY + " ----");
    String server = "Server: " + Bukkit.getName() + " " + Bukkit.getBukkitVersion()
        + " | Java " + Runtime.version().feature();
    line(sender, english, totals, Level.INFO, server, server);

    final boolean wgEnabled = pluginEnabled(sender, english, totals, "WorldGuard");
    pluginEnabled(sender, english, totals, "WorldEdit");
    if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
      line(sender, english, totals, Level.OK, "Optional PlaceholderAPI integration is available.",
          "Optionale PlaceholderAPI Integration ist verfügbar.");
    } else {
      line(sender, english, totals, Level.INFO, "PlaceholderAPI is optional and not installed.",
          "PlaceholderAPI ist optional und nicht installiert.");
    }

    checkConfig(sender, english, totals);
    checkClaimData(sender, english, totals, wgEnabled);
    line(sender, english, totals, Level.INFO,
        "This checks configuration and stored data; it cannot simulate gameplay or test Discord "
            + "network reachability.",
        "Geprüft werden Einstellungen und gespeicherte Daten. Spielabläufe und die Discord "
            + "Erreichbarkeit werden nicht live getestet.");
    sender.sendMessage(ChatColor.DARK_GRAY + "---- "
        + ChatColor.WHITE + (english ? "Result: " : "Ergebnis: ")
        + ChatColor.RED + totals[0] + (english ? " errors, " : " Fehler, ")
        + ChatColor.YELLOW + totals[1] + (english ? " warnings" : " Warnungen")
        + ChatColor.DARK_GRAY + " ----");
  }

  private boolean pluginEnabled(CommandSender sender, boolean english, int[] totals, String name) {
    Plugin dependency = Bukkit.getPluginManager().getPlugin(name);
    if (dependency != null && dependency.isEnabled()) {
      String version = name + " " + dependency.getDescription().getVersion();
      line(sender, english, totals, Level.OK, version + " is enabled.",
          version + " ist aktiviert.");
      return true;
    }
    line(sender, english, totals, Level.ERROR,
        "Required plugin " + name + " is missing or disabled.",
        "Benotigtes Plugin " + name + " fehlt oder ist deaktiviert.");
    return false;
  }

  private void checkConfig(CommandSender sender, boolean english, int[] totals) {
    checkInt(sender, english, totals, "claim.cost-diamonds", 4, 1);
    checkInt(sender, english, totals, "claim.minimum-gap-chunks", 3, 0);
    checkInt(sender, english, totals, "claim.max-chunks-per-world", 350, 0);
    checkInt(sender, english, totals, "claim.max-regions-per-world", 4, 0);
    checkInt(sender, english, totals, "claim.decay-days", 22, 1);
    checkInt(sender, english, totals, "chat.local-radius-blocks", 128, 0);
    checkInt(sender, english, totals, "home.warmup-seconds", 30, 0);
    checkInt(sender, english, totals, "raid.occupation.chunk-seconds", 45, 1);
    checkInt(sender, english, totals, "raid.occupation.main-chunk-seconds", 120, 1);
    checkInt(sender, english, totals, "raid.protection.minimum-chunks", 24, 1);
    checkBool(sender, english, totals, "claim.creation-enabled", true);
    checkBool(sender, english, totals, "raid.enabled", true);
    checkBool(sender, english, totals, "home.enabled", true);
    try {
      new RaidSchedule(
          plugin.getConfig().getString("raid.time-zone", "Europe/Berlin"),
          plugin.getConfig().getString("raid.windows.weekday.start", "20:00"),
          plugin.getConfig().getString("raid.windows.weekday.end", "20:30"),
          plugin.getConfig().getString("raid.windows.weekend.start", "19:00"),
          plugin.getConfig().getString("raid.windows.weekend.end", "21:00"));
      line(sender, english, totals, Level.OK, "Raid time zone and times are valid.",
          "Raid Zeitzone und Uhrzeiten sind gültig.");
    } catch (RuntimeException exception) {
      line(sender, english, totals, Level.ERROR,
          "Raid schedule is invalid: " + exception.getMessage(),
          "Raid Zeitplan ist ungültig: " + exception.getMessage());
    }
    checkChance(sender, english, totals, "raid.alert-chance", 0.25);
    checkChance(sender, english, totals, "raid.break.base-chance", 0.40);
    checkChance(sender, english, totals, "raid.break.maximum-chance", 1.0);
    checkDiscord(sender, english, totals);
  }

  private void checkInt(CommandSender sender, boolean english, int[] totals,
      String path, int fallback, int minimum) {
    int value = plugin.getConfig().getInt(path, fallback);
    String message = path + " = " + value;
    if (value < minimum) {
      message += english ? " (minimum " + minimum + ")" : " (Minimum " + minimum + ")";
    }
    line(sender, english, totals, value < minimum ? Level.ERROR : Level.OK, message, message);
  }

  private void checkBool(CommandSender sender, boolean english, int[] totals,
      String path, boolean fallback) {
    Object value = plugin.getConfig().get(path);
    if (!(value instanceof Boolean)) {
      line(sender, english, totals, Level.WARN,
          path + " is missing or invalid; runtime fallback is " + fallback + ".",
          path + " fehlt oder ist ungültig; Laufzeit Ersatzwert ist " + fallback + ".");
    } else {
      line(sender, english, totals, Level.OK, path + " = " + value, path + " = " + value);
    }
  }

  private void checkChance(CommandSender sender, boolean english, int[] totals,
      String path, double fallback) {
    double value = plugin.getConfig().getDouble(path, fallback);
    boolean valid = Double.isFinite(value) && value >= 0.0 && value <= 1.0;
    String message = path + " = " + value;
    if (!valid) {
      message += english ? " (expected 0.0 to 1.0)" : " (erwartet: 0.0 bis 1.0)";
    }
    line(sender, english, totals, valid ? Level.OK : Level.ERROR, message, message);
  }

  private void checkDiscord(CommandSender sender, boolean english, int[] totals) {
    if (!plugin.getConfig().getBoolean("discord.enabled", true)) {
      line(sender, english, totals, Level.INFO, "Discord alerts are disabled.",
          "Discord Warnungen sind deaktiviert.");
      return;
    }
    String url = System.getenv().getOrDefault("SEMICLAIM_DISCORD_API_URL",
        plugin.getConfig().getString("discord.api-url", ""));
    String secret = System.getenv().getOrDefault("SEMICLAIM_DISCORD_API_SECRET",
        plugin.getConfig().getString("discord.api-secret", ""));
    boolean validUrl = false;
    try {
      URI uri = URI.create(url == null ? "" : url.trim());
      validUrl = uri.getHost() != null
          && ("https".equalsIgnoreCase(uri.getScheme())
              || "http".equalsIgnoreCase(uri.getScheme()));
    } catch (IllegalArgumentException ignored) {
      // Report malformed settings without exposing secrets.
    }
    boolean configured = validUrl && secret != null && !secret.isBlank();
    line(sender, english, totals, configured ? Level.OK : Level.WARN,
        configured ? "Discord bridge settings are present; endpoint reachability was not tested."
            : "Discord is enabled, but its API URL or secret is missing or malformed.",
        configured ? "Discord Bridge Einstellungen sind gesetzt; die Verbindung wurde nicht "
            + "getestet." : "Discord aktiv: URL oder Schlussel fehlen/ungueltig.");
  }

  private void checkClaimData(CommandSender sender, boolean english, int[] totals,
      boolean wgEnabled) {
    List<Claim> records = claims.getClaims();
    Set<String> allChunks = new HashSet<>();
    Map<String, Integer> ownerWorldChunks = new HashMap<>();
    Map<String, Integer> ownerWorldRegions = new HashMap<>();
    int empty = 0;
    int badOwner = 0;
    int badMain = 0;
    int duplicate = 0;
    int badArea = 0;
    int badRole = 0;
    int unloadedWorld = 0;
    int badWgRegion = 0;
    for (Claim claim : records) {
      if (claim == null) {
        badOwner++;
        continue;
      }
      if (claim.getOwnerId() == null || claim.getOwnerName() == null
          || claim.getOwnerName().isBlank()) {
        badOwner++;
      }
      if (claim.getChunks().isEmpty()) {
        empty++;
      }
      if (claim.getMainChunkKey() == null || claim.getMainChunkKey().isBlank()
          || claim.getChunk(claim.getMainChunkKey()) == null) {
        badMain++;
      }
      if (claim.getMemberRoles().keySet().stream()
          .anyMatch(id -> !claim.getTrusted().contains(id))) {
        badRole++;
      }
      Set<String> localChunks = new HashSet<>();
      Set<UUID> dimensions = new HashSet<>();
      for (ClaimChunk chunk : claim.getChunks()) {
        if (chunk == null) {
          duplicate++;
          continue;
        }
        localChunks.add(chunk.getKey());
        if (!allChunks.add(chunk.getKey())) {
          duplicate++;
        }
        UUID worldId = chunk.getWorldId();
        if (worldId == null) {
          unloadedWorld++;
          continue;
        }
        dimensions.add(worldId);
        ownerWorldChunks.merge(claim.getOwnerId() + ":" + worldId, 1, Integer::sum);
        World world = Bukkit.getWorld(worldId);
        if (world == null) {
          unloadedWorld++;
        } else if (wgEnabled && !worldGuard.hasExpectedChunkBounds(claim, chunk, world)) {
          badWgRegion++;
        }
      }
      if (claim.getOwnerId() != null) {
        for (UUID worldId : dimensions) {
          ownerWorldRegions.merge(claim.getOwnerId() + ":" + worldId, 1, Integer::sum);
        }
      }
      for (ClaimArea area : claim.getAreas().values()) {
        if (area.getChunkKeys().stream().anyMatch(key -> !localChunks.contains(key))) {
          badArea++;
        }
      }
    }

    line(sender, english, totals, Level.INFO,
        "Stored regions: " + records.size() + "; unique chunks: " + allChunks.size() + ".",
        "Gespeicherte Regionen: " + records.size() + "; eindeutige Chunks: "
            + allChunks.size() + ".");
    count(sender, english, totals, badOwner, "claims have no valid owner",
        "Regionen haben keinen gültigen Besitzer");
    count(sender, english, totals, badMain, "claims have no valid main chunk",
        "Regionen haben keinen gültigen Hauptchunk");
    count(sender, english, totals, duplicate, "duplicate or invalid chunk records",
        "doppelte oder ungültige Chunk Datensätze");
    count(sender, english, totals, badArea, "areas reference chunks outside their region",
        "Bereiche verweisen auf Chunks außerhalb ihrer Region");
    count(sender, english, totals, badRole, "member roles lack trusted membership records",
        "Mitgliedsrollen haben keinen passenden Vertrauens Datensatz");
    count(sender, english, totals, unloadedWorld, "chunks belong to unloaded worlds",
        "Chunks gehören zu nicht geladenen Welten");
    if (wgEnabled) {
      count(sender, english, totals, badWgRegion,
          "WorldGuard regions are missing or have incorrect chunk bounds",
          "WorldGuard Regionen fehlen oder haben falsche Chunk Grenzen");
    }

    int chunkLimit = plugin.getConfig().getInt("claim.max-chunks-per-world", 350);
    int regionLimit = plugin.getConfig().getInt("claim.max-regions-per-world", 4);
    long overChunks = chunkLimit <= 0 ? 0
        : ownerWorldChunks.values().stream().filter(n -> n > chunkLimit).count();
    long overRegions = regionLimit <= 0 ? 0
        : ownerWorldRegions.values().stream().filter(n -> n > regionLimit).count();
    count(sender, english, totals, (int) overChunks, "owner/world pairs exceed the chunk limit",
        "Besitzer/Welt Kombinationen überschreiten das Chunk Limit");
    count(sender, english, totals, (int) overRegions, "owner/world pairs exceed the region limit",
        "Besitzer/Welt Kombinationen überschreiten das Regionen Limit");
  }

  private void count(CommandSender sender, boolean english, int[] totals, int amount,
      String englishText, String germanText) {
    line(sender, english, totals, amount == 0 ? Level.OK : Level.WARN,
        amount + " " + englishText + ".", amount + " " + germanText + ".");
  }

  private void line(CommandSender sender, boolean english, int[] totals, Level level,
      String englishText, String germanText) {
    if (level == Level.ERROR) {
      totals[0]++;
    } else if (level == Level.WARN) {
      totals[1]++;
    }
    String label = english ? level.english : level.german;
    sender.sendMessage(ChatColor.GRAY + "[" + level.color + label + ChatColor.GRAY + "] "
        + ChatColor.WHITE + (english ? englishText : germanText));
  }

  private enum Level {
    OK(ChatColor.GREEN, "OK", "OK"),
    WARN(ChatColor.YELLOW, "WARN", "WARNUNG"),
    ERROR(ChatColor.RED, "ERROR", "FEHLER"),
    INFO(ChatColor.AQUA, "INFO", "INFO");

    private final ChatColor color;
    private final String english;
    private final String german;

    Level(ChatColor color, String english, String german) {
      this.color = color;
      this.english = english;
      this.german = german;
    }
  }
}
