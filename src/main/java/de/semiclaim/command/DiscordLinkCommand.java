package de.semiclaim.command;

import de.semiclaim.ClaimMessages;
import de.semiclaim.SemiClaim;
import de.semiclaim.ServerTasks;
import de.semiclaim.service.DiscordBridgeService;
import dev.jorel.commandapi.CommandAPICommand;
import dev.jorel.commandapi.arguments.StringArgument;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.bukkit.entity.Player;

/** Registers the in-game half of Discord account linking. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin and bridge are internal components.")
public final class DiscordLinkCommand {
  private final SemiClaim plugin;
  private final DiscordBridgeService bridge;
  private final ClaimMessages messages;

  /** Creates the link command handler. */
  public DiscordLinkCommand(SemiClaim plugin, DiscordBridgeService bridge, ClaimMessages messages) {
    this.plugin = plugin;
    this.bridge = bridge;
    this.messages = messages;
  }

  /** Registers the in-game /link command. */
  public void register() {
    new CommandAPICommand("link")
        .withPermission("semiclaim.use")
        .withArguments(new StringArgument("code"))
        .executes((sender, args) -> {
          if (sender instanceof Player player) {
            link(player, (String) args.get("code"));
          } else {
            sender.sendMessage("This command can only be used in game.");
          }
        })
        .register();
  }

  private void link(Player player, String code) {
    if (!bridge.isConfigured()) {
      send(player, "<red>Discord-Verknüpfung ist derzeit nicht aktiviert.",
          "<red>Discord has not been connected to this server yet.");
      return;
    }
    if (!code.matches("[A-Za-z0-9]{6}")) {
      send(player, "<red>Code ungültig. Nutze den sechsstelligen Code aus deiner Discord-DM.",
          "<red>Invalid code. Use the six-character code from your Discord DM.");
      return;
    }
    bridge.consumeLink(player.getUniqueId(), code).whenComplete((linked, error) ->
        ServerTasks.runForEntity(plugin, player, () -> {
          if (error != null) {
            send(player, "<red>Discord ist gerade nicht erreichbar. Versuche es später erneut.",
                "<red>Discord is currently unreachable. Please try again later.");
          } else if (Boolean.TRUE.equals(linked)) {
            send(player, "<green>Dein Minecraft-Konto ist jetzt mit Discord verknüpft.",
                "<green>Your Minecraft account is now linked to Discord.");
          } else {
            send(player, "<red>Der Code ist ungültig, abgelaufen oder bereits verknüpft.",
                "<red>The code is invalid, expired, or an account is already linked.");
          }
        }, () -> {}));
  }

  private void send(Player player, String german, String english) {
    de.semiclaim.PlatformText.sendRich(player, messages.isEnglish(player) ? english : german);
  }
}
