package de.semiclaim.listener;

import de.semiclaim.ClaimMessages;
import de.semiclaim.SemiClaim;
import de.semiclaim.ServerTasks;
import de.semiclaim.service.RaidService;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/** Sends joining players the current Vigil/Truce status and its next transition time. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin services are internal dependencies shared only by SemiClaim.")
public final class JoinPhaseListener implements Listener {

  private static final DateTimeFormatter SERVER_TIME_FORMAT =
      DateTimeFormatter.ofPattern("HH:mm z", Locale.ENGLISH);
  private static final String SEPARATOR = "────────────────────────";

  private final SemiClaim plugin;
  private final RaidService raids;
  private final ClaimMessages messages;

  /** Creates the listener that shows the raid schedule on player join. */
  public JoinPhaseListener(SemiClaim plugin, RaidService raids, ClaimMessages messages) {
    this.plugin = plugin;
    this.raids = raids;
    this.messages = messages;
  }

  /** Sends the status two seconds after joining so the client finishes loading. */
  @EventHandler
  public void onJoin(PlayerJoinEvent event) {
    Player player = event.getPlayer();
    ServerTasks.runForEntityLater(plugin, player, () -> {
      if (player.isOnline()) {
        sendStatus(player);
      }
    }, () -> {}, 40L);
  }

  private void sendStatus(Player player) {
    boolean english = messages.isEnglish(player);
    boolean active = raids.isRaidActive();
    ZonedDateTime transition = raids.nextScheduledTransition();
    long seconds = Math.max(0, transition.toEpochSecond() - Instant.now().getEpochSecond());
    String countdown = active ? formatEndCountdown(seconds, english)
        : formatCountdown(seconds, english);
    String phase = active ? "Vigil" : "Truce";
    String transitionText;
    if (english) {
      transitionText = active ? "Ends in: " + countdown
          : "Vigil starts in: " + countdown;
    } else {
      transitionText = active ? "Endet in: " + countdown
          : "Vigil beginnt in: " + countdown;
    }
    sendPlain(player, Component.text(SEPARATOR, NamedTextColor.DARK_GRAY));
    Component heading = active
        ? Component.text("⚔ ", NamedTextColor.RED)
            .append(Component.text(phase, NamedTextColor.WHITE))
        : Component.text("⚔ " + phase, NamedTextColor.GREEN);
    sendPlain(player, heading);
    if (active) {
      sendValue(player, "Status: ", english ? "ACTIVE" : "AKTIV", NamedTextColor.RED);
    }
    sendTransition(player, transitionText);
    sendValue(player, english ? "Server time: " : "Serverzeit: ",
        transition.format(SERVER_TIME_FORMAT), NamedTextColor.YELLOW);
    sendPlain(player, Component.text(SEPARATOR, NamedTextColor.DARK_GRAY));
  }

  private void sendValue(Player player, String label, String value, NamedTextColor valueColor) {
    sendPlain(player, Component.text(label, NamedTextColor.GRAY)
        .append(Component.text(value, valueColor)));
  }

  private void sendTransition(Player player, String value) {
    int separator = value.indexOf(": ");
    sendValue(player, value.substring(0, separator + 2), value.substring(separator + 2),
        NamedTextColor.YELLOW);
  }

  private void sendPlain(Player player, Component component) {
    de.semiclaim.PlatformText.send(player, component.decoration(TextDecoration.BOLD, false));
  }

  private String formatEndCountdown(long seconds, boolean english) {
    long days = seconds / 86_400;
    long hours = seconds / 3_600 % 24;
    long minutes = seconds / 60 % 60;
    if (english) {
      if (days > 0) {
        return days + "d " + hours + "h " + minutes + "m";
      }
      return hours > 0 ? hours + "h " + minutes + "m" : minutes + "m";
    }
    if (days > 0) {
      return days + " T. " + hours + " Std. " + minutes + " Min.";
    }
    return hours > 0 ? hours + " Std. " + minutes + " Min." : minutes + " Min.";
  }

  private String formatCountdown(long seconds, boolean english) {
    long days = seconds / 86_400;
    long hours = seconds / 3_600 % 24;
    long minutes = seconds / 60 % 60;
    long remaining = seconds % 60;
    if (english) {
      if (days > 0) {
        return days + "d " + hours + "h " + String.format(Locale.ROOT, "%02dm %02ds",
            minutes, remaining);
      }
      if (hours > 0) {
        return hours + "h " + String.format(Locale.ROOT, "%02dm %02ds", minutes, remaining);
      }
      return minutes + "m " + String.format(Locale.ROOT, "%02ds", remaining);
    }
    if (days > 0) {
      return days + " T. " + hours + " Std. " + String.format(Locale.ROOT, "%02d Min. %02d Sek.",
          minutes, remaining);
    }
    if (hours > 0) {
      return hours + " Std. " + String.format(Locale.ROOT, "%02d Min. %02d Sek.",
          minutes, remaining);
    }
    return minutes + " Min. " + String.format(Locale.ROOT, "%02d Sek.", remaining);
  }
}
