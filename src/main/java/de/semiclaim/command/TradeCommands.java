package de.semiclaim.command;

import de.semiclaim.menu.TradeMenu;
import de.semiclaim.model.TradeListing;
import de.semiclaim.service.TradeService;
import dev.jorel.commandapi.CommandAPICommand;
import dev.jorel.commandapi.arguments.ArgumentSuggestions;
import dev.jorel.commandapi.arguments.GreedyStringArgument;
import dev.jorel.commandapi.arguments.StringArgument;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Registers commands for personal listings and the read-only trade overview. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "Trade menu and service are internal plugin dependencies.")
public final class TradeCommands {

  private final TradeService trades;
  private final TradeMenu menu;

  /** Creates the trade command registration facade. */
  public TradeCommands(TradeService trades, TradeMenu menu) {
    this.trades = trades;
    this.menu = menu;
  }

  /** Registers /trade (alias /t), /sell, /order, and /service. */
  public void register() {
    new CommandAPICommand("trade")
        .withAliases("t")
        .withPermission("semiclaim.use")
        .executes((sender, args) -> {
          runAsPlayer(sender, menu::open);
        })
        .withSubcommand(new CommandAPICommand("help")
            .executes((sender, args) -> {
              runAsPlayer(sender, trades::showHelp);
            }))
        .withSubcommand(new CommandAPICommand("selling")
            .executes((sender, args) -> {
              runAsPlayer(sender, player -> menu.openMarket(player, TradeListing.Type.SELLING,
                  0, "", false, true, "Any"));
            }))
        .withSubcommand(new CommandAPICommand("services")
            .executes((sender, args) -> {
              runAsPlayer(sender, player -> menu.openMarket(player, TradeListing.Type.SERVICE,
                  0, "", false, true, "Any"));
            }))
        .withSubcommand(new CommandAPICommand("orders")
            .executes((sender, args) -> {
              runAsPlayer(sender, player -> menu.openMarket(player, TradeListing.Type.ORDER,
                  0, "", false, true, "Any"));
            }))
        .withSubcommand(new CommandAPICommand("menu")
            .executes((sender, args) -> {
              runAsPlayer(sender, menu::open);
            }))
        .withSubcommand(new CommandAPICommand("profile")
            .executes((sender, args) -> {
              runAsPlayer(sender, player -> menu.openProfile(player, 0));
            }))
        .withSubcommand(new CommandAPICommand("search")
            .withOptionalArguments(new GreedyStringArgument("query"))
            .executes((sender, args) -> {
              runAsPlayer(sender, player -> {
                String query = (String) args.get("query");
                menu.search(player, query);
              });
            }))
        .withSubcommand(new CommandAPICommand("remove")
            .withArguments(new StringArgument("id"))
            .executes((sender, args) -> {
              runAsPlayer(sender, player -> remove(player, (String) args.get("id")));
            }))
        .withSubcommand(new CommandAPICommand("setmarket")
            .executes((sender, args) -> {
              runAsPlayer(sender, player -> {
                trades.setMarketLocation(player);
                trades.send(player, "Dein aktueller Standort ist jetzt dein Trade-Treffpunkt.",
                    "Your current location is now your trade meeting point.");
              });
            }))
        .withSubcommand(new CommandAPICommand("clearmarket")
            .executes((sender, args) -> {
              runAsPlayer(sender, player -> {
                trades.clearMarketLocation(player.getUniqueId());
                trades.send(player, "Dein Trade-Treffpunkt wurde gelöscht.",
                    "Your trade meeting point has been cleared.");
              });
            }))
        .register();

    registerListingCommand("sell", TradeListing.Type.SELLING);
    registerListingCommand("order", TradeListing.Type.ORDER);
    registerListingCommand("service", TradeListing.Type.SERVICE);
  }

  private void registerListingCommand(String command, TradeListing.Type type) {
    var listing = new GreedyStringArgument("listing")
        .includeSuggestions(ArgumentSuggestions.strings(
            info -> listingSuggestions(info.currentArg(), type)));
    CommandAPICommand listingCommand = new CommandAPICommand(command)
        .withPermission("semiclaim.use");
    if (type == TradeListing.Type.SELLING) {
      listingCommand.withOptionalArguments(listing);
    } else {
      listingCommand.withArguments(listing);
    }
    listingCommand.executes((sender, args) -> {
      runAsPlayer(sender,
          player -> trades.createListing(player, type, (String) args.get("listing")));
    })
        .register();
  }

  private String[] listingSuggestions(String rawInput, TradeListing.Type type) {
    String input = rawInput == null ? "" : rawInput;
    if (type == TradeListing.Type.SERVICE) {
      int comma = input.lastIndexOf(',');
      String prefix = comma < 0 ? "" : input.substring(0, comma + 1);
      String fragment = (comma < 0 ? input : input.substring(comma + 1)).trim()
          .toLowerCase(java.util.Locale.ROOT);
      return trades.serviceNames().stream()
          .filter(service -> service.toLowerCase(java.util.Locale.ROOT).startsWith(fragment))
          .map(service -> prefix + service)
          .toArray(String[]::new);
    }

    if (input.isBlank()) {
      return java.util.stream.Stream.concat(
          java.util.stream.Stream.of("hand"),
          java.util.Arrays.stream(Material.values())
              .filter(trades::isSellableMaterial)
              .map(material -> material.name().toLowerCase(java.util.Locale.ROOT)))
          .toArray(String[]::new);
    }
    boolean trailingSpace = Character.isWhitespace(input.charAt(input.length() - 1));
    String[] parts = input.trim().split("\\s+");
    int completedWords = trailingSpace ? parts.length : parts.length - 1;
    String partial = trailingSpace ? "" : parts[parts.length - 1];
    List<String> choices;
    if (completedWords == 0) {
      choices = new java.util.ArrayList<>();
      choices.add("hand");
      java.util.Arrays.stream(Material.values())
          .filter(trades::isSellableMaterial)
          .map(material -> material.name().toLowerCase(java.util.Locale.ROOT))
          .forEach(choices::add);
    } else if (completedWords == 1) {
      choices = List.of("1", "16", "27", "32", "64", "shulker");
    } else if (completedWords == 2) {
      choices = List.of("1", "4", "10", "16", "32", "64");
    } else {
      choices = trades.currencies();
    }
    String fragment = partial.toLowerCase(java.util.Locale.ROOT);
    return choices.stream()
        .filter(choice -> choice.toLowerCase(java.util.Locale.ROOT).startsWith(fragment))
        .toArray(String[]::new);
  }

  private void remove(Player player, String rawId) {
    long id;
    try {
      id = Long.parseLong(rawId);
    } catch (NumberFormatException exception) {
      trades.send(player, "Die Listing-ID muss eine Zahl sein.", "Listing ID must be a number.");
      return;
    }
    if (trades.removeListing(player, id)) {
      trades.send(player, "Anzeige #" + id + " entfernt.", "Removed listing #" + id + ".");
    } else {
      trades.send(player, "Anzeige nicht gefunden oder sie gehört dir nicht.",
          "Listing not found or you do not own it.");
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
