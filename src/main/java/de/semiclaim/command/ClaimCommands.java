package de.semiclaim.command;

import de.semiclaim.ClaimMessages;
import de.semiclaim.menu.ClaimMenu;
import de.semiclaim.menu.ServerInfoMenu;
import de.semiclaim.model.Claim;
import de.semiclaim.model.ClaimChunk;
import de.semiclaim.service.ClaimBorderService;
import de.semiclaim.service.ClaimService;
import de.semiclaim.service.HomeService;
import de.semiclaim.service.RaidService;
import dev.jorel.commandapi.CommandAPICommand;
import dev.jorel.commandapi.arguments.GreedyStringArgument;
import dev.jorel.commandapi.arguments.StringArgument;
import dev.jorel.commandapi.executors.CommandExecutor;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Registers the /claim and /raid command trees. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "Command services are shared only inside the plugin.")
public final class ClaimCommands {

  private final ClaimService claims;
  private final ClaimBorderService borders;
  private final RaidService raids;
  private final ClaimMenu menu;
  private final ClaimMessages messages;
  private final HomeService homes;
  private final ServerInfoMenu serverInfo;
  private final ClaimDiagnostics diagnostics;

  /** Creates the command registration facade. */
  public ClaimCommands(ClaimService claims, ClaimBorderService borders, RaidService raids,
      ClaimMenu menu, ClaimMessages messages, HomeService homes, ServerInfoMenu serverInfo,
      ClaimDiagnostics diagnostics) {
    this.claims = claims;
    this.borders = borders;
    this.raids = raids;
    this.menu = menu;
    this.messages = messages;
    this.homes = homes;
    this.serverInfo = serverInfo;
    this.diagnostics = diagnostics;
  }

  /** Registers /claim and /raid through CommandAPI. */
  public void register() {
    new CommandAPICommand("claim")
        .withPermission("semiclaim.use")
        .executes((CommandExecutor) (sender, args) -> {
          runAsPlayer(sender, player -> createOrExpand(player, null));
        })
        .withSubcommand(new CommandAPICommand("diagnose")
            .executes((CommandExecutor) (sender, args) -> diagnostics.run(sender)))
        .withSubcommand(new CommandAPICommand("menu")
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender, menu::openHome);
            }))
        .withSubcommand(new CommandAPICommand("help")
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender, player -> {
                messages.send(player, "help");
                messages.send(player, "claim-rules", claims.getChunkCost(),
                    claims.getMinimumGapChunks(), claims.getMaximumChunksPerWorld(),
                    claims.getMaximumRegionsPerWorld());
              });
            }))
        .withSubcommand(new CommandAPICommand("warnings")
            .withArguments(new StringArgument("mode"))
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender, player -> {
                String mode = ((String) args.get("mode")).toLowerCase(java.util.Locale.ROOT);
                if (!mode.equals("on") && !mode.equals("off")) {
                  messages.send(player, "claim-warnings-help");
                  messages.failure(player);
                  return;
                }
                boolean enabled = mode.equals("on");
                claims.setClaimWarningsEnabled(player.getUniqueId(), enabled);
                claims.save();
                messages.send(player, enabled ? "claim-warnings-on" : "claim-warnings-off");
                messages.success(player);
              });
            }))
        .withSubcommand(new CommandAPICommand("input")
            .withArguments(new GreedyStringArgument("text"))
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender,
                  player -> menu.submitInput(player, (String) args.get("text")));
            }))
        .withSubcommand(new CommandAPICommand("create")
            .withArguments(new GreedyStringArgument("name"))
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender, player -> createOrExpand(player, (String) args.get("name")));
            }))
        .withSubcommand(new CommandAPICommand("expand")
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender, this::expand);
            }))
        .withSubcommand(new CommandAPICommand("auto")
            .executes((CommandExecutor) (sender, args) ->
                runAsPlayer(sender, claims::toggleAutoClaim)))
        .withSubcommand(new CommandAPICommand("border")
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender, borders::toggle);
            }))
        .withSubcommand(new CommandAPICommand("rename")
            .withArguments(new GreedyStringArgument("name"))
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender, player -> claims.rename(player, (String) args.get("name")));
            }))
        .withSubcommand(new CommandAPICommand("chunkname")
            .withArguments(new GreedyStringArgument("name"))
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender, player -> claims.renameChunk(player, (String) args.get("name")));
            }))
        .withSubcommand(new CommandAPICommand("transfer")
            .withArguments(new StringArgument("player"))
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender,
                  player -> claims.transferOwnership(player, (String) args.get("player")));
            }))
        .withSubcommand(new CommandAPICommand("trust")
            .withArguments(new StringArgument("player"))
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender,
                  player -> claims.trust(player, (String) args.get("player"), false));
            }))
        .withSubcommand(new CommandAPICommand("workstation")
            .withArguments(new StringArgument("player"))
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender,
                  player -> claims.trust(player, (String) args.get("player"), true));
            }))
        .withSubcommand(new CommandAPICommand("untrust")
            .withArguments(new StringArgument("player"))
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender,
                  player -> claims.untrust(player, (String) args.get("player"), false));
            }))
        .withSubcommand(new CommandAPICommand("unworkstation")
            .withArguments(new StringArgument("player"))
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender,
                  player -> claims.untrust(player, (String) args.get("player"), true));
            }))
        .withSubcommand(new CommandAPICommand("main")
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender, claims::setMainChunk);
            }))
        .withSubcommand(new CommandAPICommand("protection")
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender, claims::toggleRaidProtection);
            }))
        .withSubcommand(new CommandAPICommand("delete")
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender, claims::delete);
            }))
        .withSubcommand(new CommandAPICommand("deleteall")
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender, claims::deleteAll);
            }))
        .withSubcommand(new CommandAPICommand("language")
            .withArguments(new StringArgument("language"))
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender, player -> setLanguage(player, (String) args.get("language")));
            }))
        .register();
    new CommandAPICommand("region")
        .withPermission("semiclaim.use")
        .withSubcommand(new CommandAPICommand("transfer")
            .withArguments(new StringArgument("player"))
            .withOptionalArguments(new GreedyStringArgument("region"))
            .executes((CommandExecutor) (sender, args) -> {
              runAsPlayer(sender, player -> {
                String region = (String) args.get("region");
                Claim claim = region == null ? null : claims.findManagedRegion(player, region);
                if (region != null && claim == null) {
                  messages.send(player, "no-claim");
                  messages.failure(player);
                  return;
                }
                if (claim == null) {
                  claims.transferOwnership(player, (String) args.get("player"));
                } else {
                  claims.transferOwnership(player, claim, (String) args.get("player"));
                }
              });
            }))
        .withSubcommand(new CommandAPICommand("leave")
            .withOptionalArguments(new GreedyStringArgument("region"))
            .executes((CommandExecutor) (sender, args) -> runAsPlayer(sender, player -> {
              String region = (String) args.get("region");
              Claim claim = region == null ? null : claims.findMemberRegion(player, region);
              claims.leaveRegion(player, claim == null && region == null
                  ? claims.getAt(player.getLocation()) : claim);
            })))
        .register();
    new CommandAPICommand("accept")
        .withPermission("semiclaim.use")
        .executes((CommandExecutor) (sender, args) -> {
          runAsPlayer(sender, player -> claims.acceptTransfer(player));
        })
        .register();
    new CommandAPICommand("deny")
        .withPermission("semiclaim.use")
        .executes((CommandExecutor) (sender, args) -> {
          runAsPlayer(sender, player -> claims.denyTransfer(player));
        })
        .register();
    new CommandAPICommand("unclaim")
        .withPermission("semiclaim.use")
        .executes((CommandExecutor) (sender, args) -> runAsPlayer(sender,
            player -> claims.requestUnclaim(player, "chunk")))
        .withSubcommand(new CommandAPICommand("region")
            .executes((CommandExecutor) (sender, args) -> runAsPlayer(sender,
                player -> claims.requestUnclaim(player, "region"))))
        .withSubcommand(new CommandAPICommand("all")
            .executes((CommandExecutor) (sender, args) -> runAsPlayer(sender,
                player -> claims.requestUnclaim(player, "all"))))
        .withSubcommand(new CommandAPICommand("confirm")
            .executes((CommandExecutor) (sender, args) ->
                runAsPlayer(sender, claims::confirmUnclaim)))
        .withSubcommand(new CommandAPICommand("decline")
            .executes((CommandExecutor) (sender, args) ->
                runAsPlayer(sender, claims::declineUnclaim)))
        .register();
    new CommandAPICommand("trust")
        .withPermission("semiclaim.use")
        .withArguments(new StringArgument("player"))
        .withOptionalArguments(new GreedyStringArgument("region"))
        .executes((CommandExecutor) (sender, args) -> runAsPlayer(sender, player -> {
          String region = (String) args.get("region");
          Claim claim = claims.findManagedRegion(player, region);
          ClaimChunk chunk = claim == null || claim.getChunks().isEmpty()
              ? null : claim.getChunks().getFirst();
          if (claim == null) {
            messages.send(player, "no-claim");
            messages.failure(player);
          } else {
            claims.trustMember(player, claim, chunk, (String) args.get("player"), false);
          }
        }))
        .register();
    new CommandAPICommand("untrust")
        .withPermission("semiclaim.use")
        .withArguments(new StringArgument("player"))
        .withOptionalArguments(new GreedyStringArgument("region"))
        .executes((CommandExecutor) (sender, args) -> runAsPlayer(sender, player -> {
          String region = (String) args.get("region");
          Claim claim = claims.findManagedRegion(player, region);
          ClaimChunk chunk = claim == null || claim.getChunks().isEmpty()
              ? null : claim.getChunks().getFirst();
          if (claim == null) {
            messages.send(player, "no-claim");
            messages.failure(player);
          } else {
            claims.untrust(player, claim, chunk, (String) args.get("player"), false);
          }
        }))
        .register();
    registerRoleCommand("promote", true);
    registerRoleCommand("demote", false);
    new CommandAPICommand("enterleave")
        .withPermission("semiclaim.use")
        .withSubcommand(new CommandAPICommand("messages")
            .withArguments(new StringArgument("mode"))
            .executes((CommandExecutor) (sender, args) -> runAsPlayer(sender, player -> {
              String mode = ((String) args.get("mode")).toLowerCase(java.util.Locale.ROOT);
              if (!java.util.Set.of("all", "region", "none").contains(mode)) {
                de.semiclaim.PlatformText.sendRich(player, messages.isEnglish(player)
                    ? "<red>Use /enterleave messages all|region|none."
                    : "<red>Nutze /enterleave messages all|region|none.");
                messages.failure(player);
                return;
              }
              claims.setEnterLeaveMode(player, mode);
            })))
        .register();
    registerAreaCommands();
    new CommandAPICommand("borders")
        .withPermission("semiclaim.use")
        .withArguments(new StringArgument("mode"))
        .executes((CommandExecutor) (sender, args) -> {
          runAsPlayer(sender, player -> {
            String mode = ((String) args.get("mode")).toLowerCase(java.util.Locale.ROOT);
            if (mode.equals("show")) {
              borders.setEnabled(player, true);
            } else if (mode.equals("hide")) {
              borders.setEnabled(player, false);
            } else {
              messages.send(player, "borders-help");
              messages.failure(player);
            }
          });
        })
        .register();
    new CommandAPICommand("raid")
        .withPermission("semiclaim.use")
        .executes((CommandExecutor) (sender, args) -> {
          runAsPlayer(sender, raids::toggleRaidMode);
        })
        .register();
    new CommandAPICommand("home")
        .withPermission("semiclaim.use")
        .executes((CommandExecutor) (sender, args) -> {
          runAsPlayer(sender, homes::teleportHome);
        })
        .register();
    new CommandAPICommand("rules")
        .withPermission("semiclaim.use")
        .executes((CommandExecutor) (sender, args) -> {
          runAsPlayer(sender, serverInfo::openRules);
        })
        .register();
    new CommandAPICommand("serverinfo")
        .withPermission("semiclaim.use")
        .executes((CommandExecutor) (sender, args) -> {
          runAsPlayer(sender, player -> serverInfo.open(player, 0));
        })
        .register();
  }

  private void registerRoleCommand(String command, boolean promote) {
    new CommandAPICommand(command)
        .withPermission("semiclaim.use")
        .withArguments(new StringArgument("player"))
        .withOptionalArguments(new GreedyStringArgument("region"))
        .executes((CommandExecutor) (sender, args) -> runAsPlayer(sender, player -> {
          String region = (String) args.get("region");
          Claim claim = claims.findManagedRegion(player, region);
          if (claim == null) {
            messages.send(player, "no-claim");
            messages.failure(player);
            return;
          }
          if (promote) {
            claims.promote(player, claim, (String) args.get("player"));
          } else {
            claims.demote(player, claim, (String) args.get("player"));
          }
        }))
        .register();
  }

  private void registerAreaCommands() {
    CommandAPICommand area = new CommandAPICommand("area")
        .withPermission("semiclaim.use")
        .executes((CommandExecutor) (sender, args) -> runAsPlayer(sender, player -> {
          messages.send(player, "help");
          messages.success(player);
        }));
    area.withSubcommand(new CommandAPICommand("create")
        .withOptionalArguments(new GreedyStringArgument("name"))
        .executes((CommandExecutor) (sender, args) -> runAsPlayer(sender,
            player -> claims.createArea(player, (String) args.get("name")))));
    area.withSubcommand(new CommandAPICommand("extend")
        .withOptionalArguments(new GreedyStringArgument("area"))
        .executes((CommandExecutor) (sender, args) -> runAsPlayer(sender,
            player -> claims.extendArea(player, (String) args.get("area")))));
    area.withSubcommand(new CommandAPICommand("remove")
        .withOptionalArguments(new GreedyStringArgument("area"))
        .executes((CommandExecutor) (sender, args) -> runAsPlayer(sender,
            player -> claims.removeArea(player, (String) args.get("area")))));
    area.withSubcommand(new CommandAPICommand("rename")
        .withArguments(new StringArgument("newName"))
        .withOptionalArguments(new GreedyStringArgument("area"))
        .executes((CommandExecutor) (sender, args) -> runAsPlayer(sender, player ->
            claims.renameArea(player, (String) args.get("area"), (String) args.get("newName")))));
    area.withSubcommand(new CommandAPICommand("merge")
        .withArguments(new GreedyStringArgument("area"))
        .executes((CommandExecutor) (sender, args) -> runAsPlayer(sender,
            player -> claims.mergeAreas(player, (String) args.get("area")))));
    area.withSubcommand(areaTrustCommand("trust", true));
    area.withSubcommand(areaTrustCommand("untrust", false));
    area.register();
  }

  private CommandAPICommand areaTrustCommand(String name, boolean grant) {
    return new CommandAPICommand(name)
        .withArguments(new StringArgument("player"))
        .withOptionalArguments(new GreedyStringArgument("area"))
        .executes((CommandExecutor) (sender, args) -> runAsPlayer(sender, player ->
            claims.trustArea(player, (String) args.get("player"),
                (String) args.get("area"), grant)));
  }

  private void setLanguage(Player player, String language) {
    if (language.equalsIgnoreCase("auto")) {
      claims.useClientLanguage(player.getUniqueId());
      messages.send(player, "language-auto");
      messages.success(player);
      return;
    }
    if (!language.equalsIgnoreCase("de") && !language.equalsIgnoreCase("en")) {
      messages.send(player, "language-help");
      messages.failure(player);
      return;
    }
    boolean english = language.equalsIgnoreCase("en");
    claims.setLanguage(player.getUniqueId(), language);
    de.semiclaim.PlatformText.sendRich(player,
        english ? "<green>Language: English." : "<green>Sprache: Deutsch.");
    player.playSound(player.getLocation(), org.bukkit.Sound.ENTITY_EXPERIENCE_ORB_PICKUP,
        0.55f, 1.25f);
    de.semiclaim.PlatformText.actionBar(player, net.kyori.adventure.text.Component.text(
        english ? "English" : "Deutsch",
        net.kyori.adventure.text.format.NamedTextColor.GRAY));
  }

  private void createOrExpand(Player player, String name) {
    if (claims.createOrExpand(player, name)) {
      borders.showCurrentClaim(player);
    }
  }

  private void expand(Player player) {
    if (claims.expand(player)) {
      borders.showCurrentClaim(player);
    }
  }

  private void runAsPlayer(CommandSender sender, java.util.function.Consumer<Player> action) {
    if (sender instanceof Player player) {
      action.accept(player);
    } else {
      de.semiclaim.PlatformText.sendRich(sender, "<red>This command is only available in game.");
    }
  }
}
