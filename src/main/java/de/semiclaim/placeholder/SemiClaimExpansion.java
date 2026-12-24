package de.semiclaim.placeholder;

import de.semiclaim.SemiClaim;
import de.semiclaim.service.RaidService;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.Locale;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

/** Optional placeholders for TAB and other PlaceholderAPI integrations. */
@SuppressFBWarnings(value = {"EI_EXPOSE_REP2", "HE_INHERITS_EQUALS_USE_HASHCODE"},
    justification = "The expansion retains services; equality belongs to its superclass.")
public final class SemiClaimExpansion extends PlaceholderExpansion {

  private final SemiClaim plugin;
  private final RaidService raids;
  private volatile Countdown lastCountdown;

  private record Countdown(long seconds, String text) {}

  /** Creates the optional PlaceholderAPI expansion. */
  public SemiClaimExpansion(SemiClaim plugin, RaidService raids) {
    this.plugin = plugin;
    this.raids = raids;
  }

  @Override
  public String getIdentifier() {
    return "semiclaim";
  }

  @Override
  public String getAuthor() {
    return String.join(", ", plugin.getDescription().getAuthors());
  }

  @Override
  public String getVersion() {
    return plugin.getDescription().getVersion();
  }

  @Override
  public boolean persist() {
    return true;
  }

  @Override
  public boolean canRegister() {
    return true;
  }

  @Override
  public String onRequest(OfflinePlayer player, String params) {
    return switch (params.toLowerCase(Locale.ROOT)) {
      case "status" -> raids.isRaidActive() ? "§cACTIVE" : "§aTRUCE";
      case "phase" -> raids.isRaidActive() ? "ACTIVE" : "TRUCE";
      case "countdown", "truce_time" -> format(raids.isRaidActive()
          ? raidEndSeconds() : raids.secondsUntilNextRaid());
      case "raid_time" -> format(raidEndSeconds());
      default -> null;
    };
  }

  private long raidEndSeconds() {
    return raids.secondsUntilRaidEnd();
  }

  private String format(long seconds) {
    if (seconds == 0) {
      return "00:00:00";
    }
    Countdown cached = lastCountdown;
    if (cached != null && cached.seconds() == seconds) {
      return cached.text();
    }
    String text = String.format("%02d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60,
        seconds % 60);
    lastCountdown = new Countdown(seconds, text);
    return text;
  }
}
