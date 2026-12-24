package de.semiclaim.command;

import de.semiclaim.menu.AdminMenu;
import dev.jorel.commandapi.CommandAPICommand;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Registers the OP-only /admin command. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The menu is an internal plugin component.")
public final class AdminCommand {

  private final AdminMenu menu;

  /** Creates the admin command registration facade. */
  public AdminCommand(AdminMenu menu) {
    this.menu = menu;
  }

  /** Registers /admin through CommandAPI. */
  public void register() {
    new CommandAPICommand("admin")
        .executes((sender, args) -> {
          if (sender instanceof Player player) {
            menu.open(player);
          } else {
            sendConsoleMessage(sender);
          }
        })
        .register();
  }

  private void sendConsoleMessage(CommandSender sender) {
    de.semiclaim.PlatformText.sendRich(sender,
        "<red>This command can only be used by an operator in game.");
  }
}
