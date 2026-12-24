package de.semiclaim.command;

import de.semiclaim.ClaimMessages;
import de.semiclaim.service.RaidService;
import dev.jorel.commandapi.CommandAPICommand;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Registers operator-only controls for testing raid phases. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The raid and message services are internal plugin components.")
public final class RaidPhaseCommand {

  private final RaidService raids;
  private final ClaimMessages messages;

  /** Creates the raid phase test command. */
  public RaidPhaseCommand(RaidService raids, ClaimMessages messages) {
    this.raids = raids;
    this.messages = messages;
  }

  /** Registers /raidphase and its test controls. */
  public void register() {
    new CommandAPICommand("raidphase")
        .executes((sender, args) -> {
          showStatus(sender);
        })
        .withSubcommand(new CommandAPICommand("start")
            .executes((sender, args) -> {
              setOverride(sender, true);
            }))
        .withSubcommand(new CommandAPICommand("stop")
            .executes((sender, args) -> {
              setOverride(sender, false);
            }))
        .withSubcommand(new CommandAPICommand("auto")
            .executes((sender, args) -> {
              setOverride(sender, null);
            }))
        .withSubcommand(new CommandAPICommand("status")
            .executes((sender, args) -> {
              showStatus(sender);
            }))
        .register();
  }

  private void setOverride(CommandSender sender, Boolean active) {
    if (!canUse(sender)) {
      send(sender, "<red>Nur Operatoren dürfen diesen Befehl verwenden.",
          "<red>Only operators can use this command.");
      return;
    }
    raids.setManualRaidOverride(active);
    if (active == null) {
      send(sender, "<green>Raidphase folgt wieder dem konfigurierten Zeitplan.",
          "<green>Raid phase now follows the configured schedule.");
    } else if (active) {
      send(sender, "<gold>Raidphase manuell gestartet.", "<gold>Raid phase started manually.");
    } else {
      send(sender, "<green>Raidphase manuell beendet.", "<green>Raid phase stopped manually.");
    }
  }

  private void showStatus(CommandSender sender) {
    if (!canUse(sender)) {
      send(sender, "<red>Nur Operatoren dürfen diesen Befehl verwenden.",
          "<red>Only operators can use this command.");
      return;
    }
    String state = raids.isRaidActive() ? "ACTIVE" : "TRUCE";
    String override = raids.hasManualRaidOverride() ? "manuell" : "Zeitplan";
    String englishOverride = raids.hasManualRaidOverride() ? "manual" : "schedule";
    send(sender, "<gray>Raidphase: <white>" + state + " <dark_gray>(" + override + ")",
        "<gray>Raid phase: <white>" + state + " <dark_gray>(" + englishOverride + ")");
  }

  private boolean canUse(CommandSender sender) {
    return !(sender instanceof Player player) || player.isOp();
  }

  private void send(CommandSender sender, String german, String english) {
    boolean useEnglish = !(sender instanceof Player player) || messages.isEnglish(player);
    de.semiclaim.PlatformText.sendRich(sender, useEnglish ? english : german);
  }
}
