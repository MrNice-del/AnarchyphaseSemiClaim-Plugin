package de.semiclaim.service;

import de.semiclaim.ClaimMessages;
import de.semiclaim.data.TradeStore;
import de.semiclaim.model.MarketLocation;
import de.semiclaim.model.TradeListing;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Creates and searches player-run trade advertisements without moving items or currency. */
@SuppressFBWarnings(value = "EI_EXPOSE_REP2",
    justification = "The plugin, message facade, and trade store are internal services.")
public final class TradeService {

  private static final BigDecimal MAX_PRICE = new BigDecimal("1000000000000");
  private static final List<String> CURRENCIES = List.of("diamond", "netherite");
  private static final Set<Material> NON_SURVIVAL_ITEMS = EnumSet.of(
      Material.BEDROCK, Material.END_PORTAL_FRAME, Material.BARRIER, Material.COMMAND_BLOCK,
      Material.CHAIN_COMMAND_BLOCK, Material.REPEATING_COMMAND_BLOCK,
      Material.COMMAND_BLOCK_MINECART, Material.STRUCTURE_BLOCK, Material.STRUCTURE_VOID,
      Material.JIGSAW, Material.LIGHT, Material.DEBUG_STICK, Material.KNOWLEDGE_BOOK,
      Material.SPAWNER, Material.TRIAL_SPAWNER, Material.VAULT, Material.REINFORCED_DEEPSLATE,
      Material.BUDDING_AMETHYST, Material.PETRIFIED_OAK_SLAB, Material.END_PORTAL,
      Material.END_GATEWAY, Material.NETHER_PORTAL, Material.MOVING_PISTON,
      Material.PISTON_HEAD, Material.FROSTED_ICE, Material.BUBBLE_COLUMN);
  private static final List<String> SERVICES = List.of("Miner", "Excavator", "Lumberjack",
      "Farmer", "Fisherman", "Blacksmith", "Enchanter", "Brewer", "Librarian", "Builder",
      "Architect", "Interior Designer", "Terraformer", "Landscaper", "Redstone Engineer",
      "Engineer", "Demolitionist", "Road Builder", "Bridge Builder", "Merchant", "Transporter",
      "Cartographer", "Guide", "Explorer", "Scout", "Spy", "Detective", "Guard", "Security",
      "Bodyguard", "Defender", "PvPer", "Mercenary", "Raider", "Assassin", "Bounty Hunter",
      "Strategist", "Diplomat", "Recruiter", "Event Host", "Entertainer", "Musician",
      "Comedian");
  private static final long MILLIS_PER_DAY = 24L * 60L * 60L * 1000L;
  private static final int SHULKER_SLOTS = 27;

  private final org.bukkit.plugin.java.JavaPlugin plugin;
  private final ClaimMessages messages;
  private final TradeStore store;

  /** Creates and loads the persistent trade advertisement service. */
  public TradeService(org.bukkit.plugin.java.JavaPlugin plugin, ClaimMessages messages) {
    this.plugin = plugin;
    this.messages = messages;
    int lifetimeDays = Math.clamp(plugin.getConfig().getInt("trade.listing-lifetime-days", 14),
        1, 365);
    store = new TradeStore(plugin.getDataFolder(), plugin.getLogger(), lifetimeDays);
    store.load();
  }

  /** Adds a sell, order, or service advertisement from the command's remaining arguments. */
  public boolean createListing(Player player, TradeListing.Type type, String rawArguments) {
    String[] tokens = rawArguments == null || rawArguments.isBlank()
        ? new String[0] : rawArguments.trim().split("\\s+");
    if (type == TradeListing.Type.SERVICE) {
      return createService(player, tokens);
    }
    if (tokens.length == 0 && type == TradeListing.Type.SELLING) {
      ItemStack hand = player.getInventory().getItemInMainHand();
      if (hand.getType().isAir()) {
        send(player, "Halte zuerst den Gegenstand in der Hand, den du verkaufen möchtest.",
            "Hold the item you want to sell in your main hand first.");
        return false;
      }
      return createItemListing(player, type,
          new String[] {"hand", Integer.toString(hand.getAmount())});
    }
    return createItemListing(player, type, tokens);
  }

  private boolean createItemListing(Player player, TradeListing.Type type, String[] tokens) {
    if (tokens.length == 1 && !tokens[0].equalsIgnoreCase("hand")) {
      tokens = new String[] {tokens[0], "1"};
    }
    if (tokens.length < 2 || tokens.length > 4) {
      sendUsage(player, type);
      return false;
    }
    ItemStack exampleItem = null;
    Material material;
    if (tokens[0].equalsIgnoreCase("hand")) {
      exampleItem = player.getInventory().getItemInMainHand().clone();
      material = exampleItem.getType();
      if (material.isAir()) {
        send(player, "Halte zuerst einen Gegenstand in der Haupthand.",
            "Hold an item in your main hand first.");
        return false;
      }
    } else {
      material = Material.matchMaterial(tokens[0].toUpperCase(Locale.ROOT));
    }
    if (material == null || material.isAir() || !material.isItem()) {
      send(player, "Bitte nutze einen gültigen Materialnamen oder 'hand'.",
          "Use a valid material name or 'hand'.");
      return false;
    }
    if (!isSellableMaterial(material)) {
      send(player, "Dieses Item ist im Survival nicht erhältlich und kann nicht angeboten werden.",
          "This item is not obtainable in Survival and cannot be listed.");
      return false;
    }
    int stackLimit = exampleItem == null ? material.getMaxStackSize()
        : exampleItem.getMaxStackSize();
    int maximumAmount = Math.max(1, stackLimit) * SHULKER_SLOTS;
    int amount = parseListingAmount(player, tokens[1], maximumAmount, material);
    if (amount < 1) {
      return false;
    }
    Price price = parsePrice(player, tokens, 2);
    if (price == null) {
      return false;
    }
    if (exampleItem != null) {
      exampleItem.setAmount(1);
    }
    if (!hasListingSpace(player)) {
      return false;
    }
    long id = add(player, type, material.name(), material.name(), amount, price, exampleItem);
    String itemName = exampleItem == null ? formatMaterial(material) : itemDisplayName(exampleItem);
    String priceText = formatPrice(player, price);
    send(player,
        "<green>Handelsanzeige erstellt. <gray>(#" + id + ")<newline>Gegenstand: "
            + itemName + "<newline>Anzahl: " + amount + "<newline>Preis: " + priceText,
        "<green>Trade listing created. <gray>(#" + id + ")<newline>Item: " + itemName
            + "<newline>Amount: " + amount + "<newline>Price: " + priceText);
    return true;
  }

  private boolean createService(Player player, String[] tokens) {
    if (tokens.length == 0) {
      sendUsage(player, TradeListing.Type.SERVICE);
      return false;
    }
    int subjectEnd = tokens.length;
    BigDecimal amount = null;
    String currency = "";
    boolean teamRequest = tokens[tokens.length - 1].equalsIgnoreCase("team");
    if (teamRequest) {
      subjectEnd--;
      currency = "team";
    } else if (tokens.length >= 2
        && parsePriceValue(tokens[tokens.length - 2]) != null) {
      amount = parsePriceValue(tokens[tokens.length - 2]);
      currency = tokens[tokens.length - 1];
      subjectEnd -= 2;
    } else if (parsePriceValue(tokens[tokens.length - 1]) != null) {
      amount = parsePriceValue(tokens[tokens.length - 1]);
      currency = "diamond";
      subjectEnd--;
    }
    if (subjectEnd < 1) {
      sendUsage(player, TradeListing.Type.SERVICE);
      return false;
    }
    String rawServices = String.join(" ", Arrays.copyOf(tokens, subjectEnd));
    List<String> services = new ArrayList<>();
    for (String requested : rawServices.split(",")) {
      String service = canonicalService(requested.trim().replace('_', ' '));
      if (service == null) {
        send(player, "Unbekannter Dienst. Verfügbar: " + String.join(", ", SERVICES),
            "Unknown service. Available: " + String.join(", ", SERVICES));
        return false;
      }
      services.add(service);
    }
    String subject = String.join(", ", services);
    if (subject.length() > 160) {
      send(player, "Die Dienstleistungsliste ist zu lang.",
          "The service list is too long.");
      return false;
    }
    Price price = new Price(amount, currency);
    if (amount != null && !validCurrency(player, currency)) {
      return false;
    }
    if (!hasListingSpace(player)) {
      return false;
    }
    long id = add(player, TradeListing.Type.SERVICE, subject, "", 1, price, null);
    String priceText = formatPrice(player, price);
    send(player, "<green>Dienstleistungsanzeige erstellt. <gray>(#" + id + ")<newline>Dienst: "
        + subject + "<newline>Preis: " + priceText,
        "<green>Service listing created. <gray>(#" + id + ")<newline>Service: " + subject
            + "<newline>Price: " + priceText);
    return true;
  }

  private Price parsePrice(Player player, String[] tokens, int start) {
    if (tokens.length == start) {
      return new Price(null, "");
    }
    BigDecimal amount = parsePriceValue(tokens[start]);
    if (amount == null) {
      send(player, "Der Preis muss eine Zahl sein, zum Beispiel 12.5.",
          "Price must be a number, for example 12.5.");
      return null;
    }
    String currency = tokens.length > start + 1 ? tokens[start + 1] : "diamond";
    String normalized = canonicalCurrency(currency);
    if (normalized == null) {
      send(player, "Unbekannte Währung. Verfügbar: diamond, netherite",
          "Unknown currency. Available: diamond, netherite");
      return null;
    }
    return new Price(amount, normalized);
  }

  private boolean validCurrency(Player player, String currency) {
    if (canonicalCurrency(currency) != null) {
      return true;
    }
    send(player, "Unbekannte Währung. Verfügbar: diamond, netherite",
        "Unknown currency. Available: diamond, netherite");
    return false;
  }

  private String canonicalCurrency(String currency) {
    if (currency == null) {
      return null;
    }
    return switch (currency.toLowerCase(Locale.ROOT)) {
      case "diamond", "diamonds" -> "diamond";
      case "netherite", "netherites" -> "netherite";
      default -> null;
    };
  }

  private BigDecimal parsePriceValue(String input) {
    try {
      BigDecimal price = new BigDecimal(input);
      if (price.signum() < 0 || price.compareTo(MAX_PRICE) > 0 || price.scale() > 2) {
        return null;
      }
      return price.stripTrailingZeros();
    } catch (NumberFormatException exception) {
      return null;
    }
  }

  private int parseListingAmount(Player player, String input, int maximum, Material material) {
    if (input.equalsIgnoreCase("shulker")) {
      return maximum;
    }
    int amount;
    try {
      amount = Integer.parseInt(input);
    } catch (NumberFormatException exception) {
      send(player, "Die Anzahl muss eine positive Zahl oder 'shulker' sein.",
          "Amount must be a positive number or 'shulker'.");
      return -1;
    }
    if (amount < 1) {
      send(player, "Die Anzahl muss mindestens 1 sein.", "Amount must be at least 1.");
      return -1;
    }
    if (amount > maximum) {
      String item = formatMaterial(material);
      send(player, "Die maximale Anzahl für " + item + " ist " + maximum
              + ". Das passt höchstens in einen Shulker.",
          "The maximum amount for " + item + " is " + maximum
              + ". That is the most that fits into one shulker.");
      return -1;
    }
    return amount;
  }

  private boolean hasListingSpace(Player player) {
    int maximum = Math.clamp(plugin.getConfig().getInt("trade.max-listings-per-player", 30),
        1, 100);
    int count = store.countListings(player.getUniqueId());
    if (count >= maximum) {
      send(player, "Du hast bereits die maximale Anzahl von " + maximum + " Anzeigen.",
          "You already have the maximum of " + maximum + " listings.");
      return false;
    }
    return true;
  }

  private long add(Player player, TradeListing.Type type, String subject, String material,
      int amount, Price price, ItemStack item) {
    long now = System.currentTimeMillis();
    String itemData = item == null ? ""
        : Base64.getEncoder().encodeToString(item.serializeAsBytes());
    TradeListing listing = new TradeListing(0, player.getUniqueId(), player.getName(), type,
        subject, material, amount, price.amount(), price.currency(), now, "", itemData, true,
        now + listingLifetimeMillis());
    return store.add(listing);
  }

  /** Shows the documented trade commands, currencies, and currently supported services. */
  public void showHelp(Player player) {
    String serviceNames = String.join(", ", SERVICES);
    String german = "<gold>Trade-Hilfe<newline><gray>Trade hilft dir, Käufer, Verkäufer und "
        + "Dienstleister zu finden.<newline>Items und Währung werden direkt zwischen Spielern "
        + "getauscht, nicht über das Trade-Menü.<newline><newline>"
        + "/trade oder /t - Trade-Menü öffnen.<newline>"
        + "/sell - Gegenstand aus der Hand mit aktueller Anzahl und verhandelbarem Preis anbieten."
        + "<newline>"
        + "/sell hand \\<Anzahl|shulker\\> [Preis] [Währung] - Exakten Gegenstand aus der Hand "
        + "anbieten; Verzauberungen und Eigenschaften bleiben sichtbar.<newline>"
        + "/sell \\<Item\\> [Anzahl|shulker] [Preis] [Währung] - Allgemeine Verkaufsanzeige; "
        + "ohne Anzahl gilt 1. Das Item muss nicht im Inventar liegen; nur im Survival "
        + "erhÃ¤ltliche Items sind erlaubt.<newline>"
        + "/order \\<Item\\> [Anzahl|shulker] [Preis] [Währung] - Suchauftrag; ohne Anzahl "
        + "gilt 1.<newline>"
        + "/order hand \\<Anzahl|shulker\\> [Preis] [Währung] - Gegenstand aus der Hand als "
        + "Beispiel nutzen.<newline>"
        + "/service \\<Dienst[,Dienst...]\\> [Preis|team] [Währung] - Dienste anbieten "
        + "oder mit `team` ein Team suchen.<newline>"
        + "Beispiel: /service builder,miner 10 diamond.<newline>"
        + "/t search \\<Text\\> - Verkaufsanzeigen, Gesuche und Dienste durchsuchen.<newline>"
        + "/trade selling|services|orders - Kategorie direkt öffnen.<newline>"
        + "/trade profile - Anzeigen verwalten; /trade help - diese Hilfe.<newline>"
        + "/trade remove \\<id\\> - Eigene Anzeige endgültig löschen.<newline>"
        + "/trade setmarket|clearmarket - Treffpunkt setzen oder löschen.<newline>"
        + "Ohne Preis ist die Anzeige verhandelbar. Währungen: diamond, netherite; Standard: "
        + "diamond.<newline>Mehr Dienste können per Feedback vorgeschlagen werden.<newline>"
        + "Verfügbare Dienste: " + serviceNames;
    String english = "<gold>Trade Help<newline><gray>The Trade view helps players find buyers, "
        + "sellers and services.<newline>Items and currency are exchanged directly between "
        + "players, not through the Trade view.<newline><newline>"
        + "/trade or /t - Open the Trade view.<newline>"
        + "/sell - List the exact item in your hand with its current amount and a negotiable price."
        + "<newline>"
        + "/sell hand \\<amount|shulker\\> [price] [currency] - List the exact item in hand, "
        + "including enchantments and other properties.<newline>"
        + "/sell \\<item\\> [amount|shulker] [price] [currency] - Create a generic sell "
        + "listing; amount defaults to 1 and the item need not be in your inventory. Only "
        + "items obtainable in Survival are allowed.<newline>"
        + "/order \\<item\\> [amount|shulker] [price] [currency] - Create a wanted-item "
        + "order; amount defaults to 1.<newline>"
        + "/order hand \\<amount|shulker\\> [price] [currency] - Use the held item as the "
        + "example item.<newline>"
        + "/service \\<service[,service...]\\> [price|team] [currency] - Offer services; "
        + "use `team` to say you are looking for a team.<newline>"
        + "Example: /service builder,miner 10 diamond.<newline>"
        + "/t search \\<text\\> - Search listings, orders and services.<newline>"
        + "/trade selling|services|orders - Open one category directly.<newline>"
        + "/trade profile - Manage listings; /trade help - show this help.<newline>"
        + "/trade remove \\<id\\> - Permanently remove one of your listings.<newline>"
        + "/trade setmarket|clearmarket - Set or clear your meeting point.<newline>"
        + "Leave out the price for a negotiable listing. Currencies: diamond, netherite; "
        + "diamond is the default.<newline>Suggest more services through feedback.<newline>"
        + "Available services: " + serviceNames;
    send(player, german, english);
  }

  /** Returns the catalog used by command completion and service validation. */
  public List<String> serviceNames() {
    return SERVICES;
  }

  /** Returns configured trade-currency suggestions. */
  public List<String> currencies() {
    return CURRENCIES;
  }

  /** Returns whether a material is an item obtainable through normal Survival gameplay. */
  public boolean isSellableMaterial(Material material) {
    return material != null && material.isItem() && !material.isAir()
        && !NON_SURVIVAL_ITEMS.contains(material) && !material.name().endsWith("_SPAWN_EGG");
  }

  /** Decodes the optional exact item snapshot attached to a listing. */
  public ItemStack itemFor(TradeListing listing) {
    if (listing.itemData().isBlank()) {
      return null;
    }
    try {
      return ItemStack.deserializeBytes(Base64.getDecoder().decode(listing.itemData()));
    } catch (IllegalArgumentException exception) {
      plugin.getLogger().warning("Skipping corrupt item data for trade listing " + listing.id());
      return null;
    }
  }

  /** Returns a player's localized listing status. */
  public String statusText(Player player, TradeListing listing) {
    long now = System.currentTimeMillis();
    if (listing.isExpiredAt(now)) {
      return text(player, "Abgelaufen", "Expired");
    }
    return listing.active()
        ? text(player, "Aktiv", "Active") : text(player, "Inaktiv", "Inactive");
  }

  /** Formats the time remaining until listing expiry. */
  public String remainingText(Player player, TradeListing listing) {
    long remaining = Math.max(0, listing.expiresAtMillis() - System.currentTimeMillis());
    long days = remaining / MILLIS_PER_DAY;
    long hours = (remaining % MILLIS_PER_DAY) / (60L * 60L * 1000L);
    return days + text(player, "T ", "d ") + hours + text(player, "Std", "h");
  }

  /** Removes an owned listing from public search without deleting it. */
  public boolean deactivateListing(Player player, long id) {
    TradeListing listing = findById(id);
    return listing != null && listing.ownerId().equals(player.getUniqueId())
        && store.setListingState(id, false, listing.expiresAtMillis());
  }

  /** Resets an owned listing's expiry to one configured lifetime from now and republishes it. */
  public boolean renewListing(Player player, long id) {
    TradeListing listing = findById(id);
    if (listing == null || !listing.ownerId().equals(player.getUniqueId())) {
      return false;
    }
    long now = System.currentTimeMillis();
    long newExpiry = now + listingLifetimeMillis();
    return store.setListingState(id, true, newExpiry);
  }

  private long listingLifetimeMillis() {
    return listingLifetimeDays() * MILLIS_PER_DAY;
  }

  /** Returns the configured lifetime of each trade advertisement. */
  public int listingLifetimeDays() {
    return Math.clamp(plugin.getConfig().getInt("trade.listing-lifetime-days", 14), 1, 365);
  }

  private String canonicalService(String input) {
    for (String service : SERVICES) {
      if (service.equalsIgnoreCase(input)) {
        return service;
      }
    }
    return null;
  }

  private String formatMaterial(Material material) {
    String[] words = material.name().toLowerCase(Locale.ROOT).split("_");
    StringBuilder result = new StringBuilder();
    for (String word : words) {
      if (!result.isEmpty()) {
        result.append(' ');
      }
      result.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
    }
    return result.toString();
  }

  private String itemDisplayName(ItemStack item) {
    if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
      return de.semiclaim.PlatformText.plain(item.getItemMeta().getDisplayName());
    }
    return formatMaterial(item.getType());
  }

  private String formatPrice(Player player, Price price) {
    if (price.amount() == null) {
      return "team".equalsIgnoreCase(price.currency())
          ? text(player, "Sucht Team", "Looking for team")
          : text(player, "Verhandelbar", "Negotiable");
    }
    String currency = canonicalCurrency(price.currency());
    boolean singular = price.amount().compareTo(BigDecimal.ONE) == 0;
    String label = switch (currency == null ? "" : currency) {
      case "diamond" -> text(player, singular ? "Diamant" : "Diamanten",
          singular ? "Diamond" : "Diamonds");
      case "netherite" -> text(player, "Netherit", "Netherite");
      default -> price.currency();
    };
    return price.amount().stripTrailingZeros().toPlainString() + " " + label;
  }

  private void sendUsage(Player player, TradeListing.Type type) {
    switch (type) {
      case SELLING -> send(player,
          "Nutze /sell, /sell hand \\<Anzahl|shulker\\> [Preis] [Währung] oder "
              + "/sell \\<Item\\> [Anzahl|shulker] [Preis] [Währung].",
          "Use /sell, /sell hand \\<amount|shulker\\> [price] [currency], or "
              + "/sell \\<item\\> [amount|shulker] [price] [currency].");
      case ORDER -> send(player,
          "Nutze /order \\<Item|hand\\> [Anzahl|shulker] [Preis] [Währung].",
          "Use /order \\<item|hand\\> [amount|shulker] [price] [currency].");
      case SERVICE -> send(player,
          "Nutze /service \\<Dienst[,Dienst...]\\> [Preis|team] [Währung] oder /trade help.",
          "Use /service \\<service[,service...]\\> [price|team] [currency] or /trade help.");
      default -> throw new IllegalStateException("Unknown trade listing type: " + type);
    }
  }

  /** Filters and orders advertisements for one category. */
  public List<TradeListing> find(TradeListing.Type type, String query, boolean onlineOnly,
      String currency, boolean newestFirst) {
    return find(type, query, onlineOnly, currency, newestFirst ? "NEWEST" : "OLDEST");
  }

  /** Filters and orders advertisements using a named market sort. */
  public List<TradeListing> find(TradeListing.Type type, String query, boolean onlineOnly,
      String currency, String sortMode) {
    String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    long now = System.currentTimeMillis();
    String mode = sortMode == null ? "NEWEST" : sortMode.toUpperCase(Locale.ROOT);
    boolean anyCurrency = currency == null || currency.isBlank()
        || currency.equalsIgnoreCase("any");
    String requestedCurrency = canonicalCurrency(currency);
    var matches = store.chronologicalListings(!mode.equals("OLDEST")).stream()
        .filter(listing -> listing.isActiveAt(now))
        .filter(listing -> type == null || listing.type() == type)
        .filter(listing -> anyCurrency
            || Objects.equals(canonicalCurrency(listing.currency()), requestedCurrency))
        .filter(listing -> !onlineOnly || Bukkit.getPlayer(listing.ownerId()) != null)
        .filter(listing -> matches(listing, needle));
    // Stable secondary sorts preserve newest-first order for ties.
    return switch (mode) {
      case "PRICE" -> matches.sorted(Comparator.comparing(TradeListing::price,
          Comparator.nullsLast(Comparator.naturalOrder()))).toList();
      case "HIGHEST_AMOUNT" -> matches.sorted(
          Comparator.comparingInt(TradeListing::amount).reversed()).toList();
      default -> matches.toList();
    };
  }

  private boolean matches(TradeListing listing, String needle) {
    if (needle.isBlank()) {
      return true;
    }
    return listing.subject().toLowerCase(Locale.ROOT).contains(needle)
        || listing.material().toLowerCase(Locale.ROOT).contains(needle)
        || listing.ownerName().toLowerCase(Locale.ROOT).contains(needle)
        || listing.currency().toLowerCase(Locale.ROOT).contains(needle)
        || listing.customName().toLowerCase(Locale.ROOT).contains(needle);
  }

  /** Returns the player's own advertisements. */
  public List<TradeListing> ownListings(UUID ownerId) {
    return store.getListings().stream().filter(listing -> listing.ownerId().equals(ownerId))
        .sorted(Comparator.comparingLong(TradeListing::createdAtMillis).reversed()).toList();
  }

  /** Returns one current listing by its stable public ID. */
  public TradeListing getListing(long id) {
    return findById(id);
  }

  /** Returns the supported currencies, with Any first. */
  public List<String> currencyChoices() {
    List<String> result = new ArrayList<>();
    result.add("Any");
    result.addAll(CURRENCIES);
    return result;
  }

  /** Removes an advertisement only when the requesting player owns it. */
  public boolean removeListing(Player player, long id) {
    TradeListing listing = findById(id);
    return listing != null && listing.ownerId().equals(player.getUniqueId()) && store.remove(id);
  }

  /** Renames an advertisement only when the requesting player owns it. */
  public boolean renameListing(Player player, long id, String rawName) {
    String name = rawName == null ? "" : rawName.trim();
    if (name.isBlank() || name.length() > 48 || name.indexOf('<') >= 0 || name.indexOf('>') >= 0) {
      send(player, "Der Anzeigename muss 1–48 Zeichen lang sein.",
          "Listing names must contain 1–48 characters.");
      return false;
    }
    TradeListing listing = findById(id);
    return listing != null && listing.ownerId().equals(player.getUniqueId())
        && store.rename(id, name);
  }

  private TradeListing findById(long id) {
    return store.getListing(id);
  }

  /** Stores the current location as the player's public in-person meeting point. */
  public void setMarketLocation(Player player) {
    World world = player.getWorld();
    store.setMarketLocation(player.getUniqueId(), new MarketLocation(world.getUID(),
        world.getName(), player.getLocation().getBlockX(), player.getLocation().getBlockY(),
        player.getLocation().getBlockZ()));
  }

  /** Removes the player's public in-person meeting point. */
  public void clearMarketLocation(UUID playerId) {
    store.clearMarketLocation(playerId);
  }

  /** Returns a player's advertised meeting location. */
  public MarketLocation getMarketLocation(UUID playerId) {
    return store.getMarketLocation(playerId);
  }

  /** Saves all trade data during plugin shutdown. */
  public void save() {
    store.save();
  }

  /** Checks whether the player's selected language is English. */
  public boolean isEnglish(Player player) {
    return messages.isEnglish(player);
  }

  /** Selects one of two localized messages. */
  public String text(Player player, String german, String english) {
    return isEnglish(player) ? english : german;
  }

  /** Sends a localized message to a player. */
  public void send(Player player, String german, String english) {
    de.semiclaim.PlatformText.sendRich(player, text(player, german, english));
  }

  /** Formats an advertised price, or its localized negotiable label. */
  public String priceText(Player player, TradeListing listing) {
    return formatPrice(player, new Price(listing.price(), listing.currency()));
  }

  private record Price(BigDecimal amount, String currency) {}
}
