package de.semiclaim.listener;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;

/** Redirects the conflicting server-switch command to SemiClaim's claim transfer command. */
public final class TransferCommandRedirectListener implements Listener {

  /** Adds /transfer to the command roots shown by the client to permitted players. */
  @EventHandler(priority = EventPriority.HIGHEST)
  public void onCommandSend(PlayerCommandSendEvent event) {
    if (event.getPlayer().hasPermission("semiclaim.use")) {
      event.getCommands().add("transfer");
    }
  }

  /** Routes player use of /transfer through SemiClaim's existing permission and validation. */
  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onCommand(PlayerCommandPreprocessEvent event) {
    String message = event.getMessage().trim();
    int firstSpace = message.indexOf(' ');
    String root = firstSpace < 0 ? message : message.substring(0, firstSpace);
    if (!root.equalsIgnoreCase("/transfer")) {
      return;
    }

    String arguments = firstSpace < 0 ? "" : message.substring(firstSpace).trim();
    event.setMessage(arguments.isEmpty()
        ? "/region transfer" : "/region transfer " + arguments);
  }
}
