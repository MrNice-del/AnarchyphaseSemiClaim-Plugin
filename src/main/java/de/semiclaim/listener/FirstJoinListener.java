package de.semiclaim.listener;

import de.semiclaim.ClaimMessages;
import de.semiclaim.PlatformText;
import de.semiclaim.SemiClaim;
import de.semiclaim.ServerTasks;
import de.semiclaim.data.FirstJoinStore;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/** Announces each player's first server join globally with their all-time join ordinal. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The listener intentionally retains its owning plugin and store.")
public final class FirstJoinListener implements Listener {

  private final SemiClaim plugin;
  private final FirstJoinStore store;
  private final ClaimMessages messages;

  /** Creates the listener for global first-join announcements. */
  public FirstJoinListener(SemiClaim plugin, FirstJoinStore store, ClaimMessages messages) {
    this.plugin = plugin;
    this.store = store;
    this.messages = messages;
  }

  /** Counts and announces a player's first join after the player join event completes. */
  @EventHandler(priority = EventPriority.MONITOR)
  public void onJoin(PlayerJoinEvent event) {
    Player joiningPlayer = event.getPlayer();
    long ordinal = store.recordFirstJoin(joiningPlayer.getUniqueId(),
        joiningPlayer.hasPlayedBefore());
    if (ordinal == 0L) {
      return;
    }
    String playerName = joiningPlayer.getName();
    ServerTasks.runGlobal(plugin, () -> {
      for (Player recipient : Bukkit.getOnlinePlayers()) {
        ServerTasks.runForEntity(plugin, recipient, () -> {
          if (recipient.isOnline()) {
            PlatformText.send(recipient,
                messages.firstJoinAnnouncement(recipient, playerName, ordinal));
          }
        }, () -> { });
      }
    });
  }
}
